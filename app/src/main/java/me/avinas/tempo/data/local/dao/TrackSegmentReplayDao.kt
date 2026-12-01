package me.avinas.tempo.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import me.avinas.tempo.data.local.entities.TrackSegmentReplay
import me.avinas.tempo.service.ReplayedSegment
import me.avinas.tempo.service.SegmentReplayClusterer

@Dao
interface TrackSegmentReplayDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(segment: TrackSegmentReplay): Long

    @Update
    suspend fun update(segment: TrackSegmentReplay)

    @Query("DELETE FROM track_segment_replays WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT * FROM track_segment_replays WHERE track_id = :trackId ORDER BY start_ms ASC")
    fun getSegmentsForTrack(trackId: Long): Flow<List<TrackSegmentReplay>>

    @Query("SELECT * FROM track_segment_replays WHERE track_id = :trackId ORDER BY start_ms ASC")
    suspend fun getSegmentsForTrackSync(trackId: Long): List<TrackSegmentReplay>

    @Query(
        "SELECT * FROM track_segment_replays " +
            "WHERE track_id = :trackId " +
            "ORDER BY replay_count DESC, start_ms ASC " +
            "LIMIT :limit",
    )
    suspend fun getTopSegmentsForTrack(
        trackId: Long,
        limit: Int = 5,
    ): List<TrackSegmentReplay>

    @Query("DELETE FROM track_segment_replays WHERE track_id = :trackId")
    suspend fun deleteForTrack(trackId: Long)

    /**
     * Merges a session's dynamically detected [segments] into existing persisted clusters for
     * [trackId] using fuzzy IoU/containment matching and weighted-average boundary updates.
     * Guarantees [TrackSegmentReplay.sessionCount] increases at most once per persisted cluster per
     * session and caps rows per track at [SegmentReplayClusterer.MAX_SEGMENTS_PER_TRACK].
     */
    @Transaction
    suspend fun recordSessionReplays(
        trackId: Long,
        segments: List<ReplayedSegment>,
        replayedAt: Long = System.currentTimeMillis(),
    ) {
        if (segments.isEmpty()) return

        val existing = getSegmentsForTrackSync(trackId).toMutableList()
        val touchedExistingIds = mutableSetOf<Long>()

        for (segment in segments) {
            if (segment.replayCount <= 0 || segment.durationMs <= 0L) continue

            var bestIdx = -1
            var bestScore = 0f
            for (i in existing.indices) {
                val candidate = existing[i]
                val score =
                    SegmentReplayClusterer.mergeScore(
                        candidate.startMs,
                        candidate.endMs,
                        segment.startMs,
                        segment.endMs,
                    )
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = i
                }
            }

            if (bestIdx >= 0) {
                val match = existing[bestIdx]
                val (mergedStart, mergedEnd) =
                    SegmentReplayClusterer.weightedMerge(
                        existingStartMs = match.startMs,
                        existingEndMs = match.endMs,
                        existingWeight = match.replayCount,
                        incomingStartMs = segment.startMs,
                        incomingEndMs = segment.endMs,
                        incomingWeight = segment.replayCount,
                    )
                val incrementSession = if (match.id != 0L && touchedExistingIds.add(match.id)) 1 else 0
                val updated =
                    match.copy(
                        startMs = mergedStart,
                        endMs = mergedEnd,
                        replayCount = match.replayCount + segment.replayCount,
                        sessionCount = match.sessionCount + incrementSession,
                        lastReplayedAt = maxOf(match.lastReplayedAt, replayedAt),
                    )
                existing[bestIdx] = updated
                if (match.id != 0L) {
                    update(updated)
                }
            } else {
                val newRow =
                    TrackSegmentReplay(
                        trackId = trackId,
                        startMs = segment.startMs,
                        endMs = segment.endMs,
                        replayCount = segment.replayCount,
                        sessionCount = 1,
                        lastReplayedAt = replayedAt,
                    )
                val insertedId = insert(newRow)
                touchedExistingIds.add(insertedId)
                existing.add(newRow.copy(id = insertedId))
            }
        }

        if (existing.size > SegmentReplayClusterer.MAX_SEGMENTS_PER_TRACK) {
            val overflowIds =
                existing
                    .sortedWith(
                        compareByDescending<TrackSegmentReplay> { it.replayCount }
                            .thenByDescending { it.sessionCount }
                            .thenByDescending { it.lastReplayedAt },
                    )
                    .drop(SegmentReplayClusterer.MAX_SEGMENTS_PER_TRACK)
                    .mapNotNull { row -> row.id.takeIf { it != 0L } }
            if (overflowIds.isNotEmpty()) {
                deleteByIds(overflowIds)
            }
        }
    }
}
