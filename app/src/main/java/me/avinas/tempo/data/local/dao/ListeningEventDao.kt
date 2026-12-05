package me.avinas.tempo.data.local.dao

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import me.avinas.tempo.data.local.EventFingerprint
import me.avinas.tempo.data.local.SourceAuthority
import me.avinas.tempo.data.local.entities.ListeningEvent

@Dao
interface ListeningEventDao {
    companion object {
        // SQLite variable limit is 999, ListeningEvent has ~12 columns
        const val BATCH_SIZE = 80

        // Timestamp tolerance for deduplication (5 seconds)
        // Two events within 5 seconds for the same track are considered duplicates
        const val DUPLICATE_TOLERANCE_MS = 5000L

        // Layer 2: minimum window for cross-source temporal reconciliation.
        // The same physical play recorded by two sources (e.g. Spotify endTime vs
        // Last.fm scrobble) can have normalized timestamps ~60s apart. Two events
        // for the same track from DIFFERENT sources within this window are treated
        // as the same play; the higher-authority one wins. Same-source events keep
        // using the tight [DUPLICATE_TOLERANCE_MS] so legitimate back-to-back plays
        // are never merged.
        const val RECONCILIATION_WINDOW_MS = 60_000L

        // Legacy YouTube Music imports stored timestamp = startTime - playDuration and
        // endTimestamp = startTime. Recognizing that legacy fingerprint on re-import lets
        // fixed start-aligned YouTube Music imports deduplicate cleanly against older DB rows
        // without double-counting or risking false merges on back-to-back replays.
        private const val YOUTUBE_MUSIC_IMPORT_SOURCE = "com.google.android.apps.youtube.music.import.json"
    }

    @Query("SELECT * FROM listening_events WHERE id = :id")
    fun getById(id: Long): Flow<ListeningEvent?>

    @Query("SELECT * FROM listening_events WHERE track_id = :trackId ORDER BY timestamp DESC")
    fun eventsForTrack(trackId: Long): Flow<List<ListeningEvent>>

    @Query("SELECT * FROM listening_events WHERE track_id = :trackId ORDER BY timestamp DESC")
    suspend fun getEventsForTrack(trackId: Long): List<ListeningEvent>

    @Query("SELECT * FROM listening_events ORDER BY timestamp DESC")
    fun all(): Flow<List<ListeningEvent>>

    @Query("SELECT * FROM listening_events ORDER BY timestamp DESC LIMIT :limit")
    fun recentEvents(limit: Int): Flow<List<ListeningEvent>>

    /**
     * Newest event timestamp, or null when the table is empty.
     *
     * Used as a liveness probe: if this is recent, the tracking service was demonstrably alive
     * moments ago and there is nothing for a catch-up sync to recover.
     */
    @Query("SELECT MAX(timestamp) FROM listening_events")
    suspend fun getLatestEventTimestamp(): Long?

    @Query("SELECT * FROM listening_events WHERE timestamp >= :startTime AND timestamp <= :endTime ORDER BY timestamp DESC")
    fun eventsInRange(
        startTime: Long,
        endTime: Long,
    ): Flow<List<ListeningEvent>>

    @Query("SELECT * FROM listening_events WHERE timestamp >= :startTime AND timestamp <= :endTime ORDER BY timestamp DESC")
    suspend fun getEventsInRange(
        startTime: Long,
        endTime: Long,
    ): List<ListeningEvent>

    /**
     * Get only timestamps and durations for session calculation (memory efficient).
     */
    @Query(
        "SELECT timestamp, playDuration FROM listening_events WHERE timestamp >= :startTime AND timestamp <= :endTime ORDER BY timestamp ASC",
    )
    suspend fun getSessionPointsInRange(
        startTime: Long,
        endTime: Long,
    ): List<me.avinas.tempo.data.stats.SessionPoint>

    @Query(
        """
        SELECT le.timestamp, le.playDuration
        FROM listening_events le
        INNER JOIN tracks t ON le.track_id = t.id
        WHERE le.timestamp >= :startTime AND le.timestamp <= :endTime
            AND (:filterPodcasts = 0 OR t.content_type IS NULL OR t.content_type != 'PODCAST')
            AND (:filterAudiobooks = 0 OR t.content_type IS NULL OR t.content_type != 'AUDIOBOOK')
        ORDER BY le.timestamp ASC
    """,
    )
    suspend fun getSessionPointsInRangeFiltered(
        startTime: Long,
        endTime: Long,
        filterPodcasts: Boolean,
        filterAudiobooks: Boolean,
    ): List<me.avinas.tempo.data.stats.SessionPoint>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: ListeningEvent): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<ListeningEvent>): List<Long>

    /**
     * Check if an event already exists for this track within the tolerance window.
     * Used for deduplication during imports.
     */
    @Query(
        """
        SELECT COUNT(*) FROM listening_events 
        WHERE track_id = :trackId 
        AND timestamp BETWEEN :timestampMin AND :timestampMax
    """,
    )
    suspend fun countEventsNearTimestamp(
        trackId: Long,
        timestampMin: Long,
        timestampMax: Long,
    ): Int

    /**
     * Get all existing timestamps for a set of tracks (for batch deduplication).
     * Returns pairs of (track_id, timestamp) for efficient lookup.
     */
    @Query(
        """
        SELECT track_id, timestamp FROM listening_events 
        WHERE track_id IN (:trackIds)
        ORDER BY track_id, timestamp
    """,
    )
    suspend fun getTimestampsForTracks(trackIds: List<Long>): List<TrackTimestamp>

    @Query(
        """
        SELECT DISTINCT track_id FROM listening_events
        WHERE track_id IN (:trackIds)
    """,
    )
    suspend fun getTrackIdsWithEvents(trackIds: List<Long>): List<Long>

    /**
     * Layer 1: return the set of content fingerprints already present for the
     * given fingerprints. Used to drop exact re-import duplicates in O(1) per hit.
     */
    @Query(
        """
        SELECT DISTINCT content_fingerprint FROM listening_events
        WHERE content_fingerprint IN (:fingerprints)
    """,
    )
    suspend fun getExistingFingerprints(fingerprints: List<String>): List<String>

    /**
     * Layer 2: fetch a lightweight view of existing events for one track within a
     * time range, for cross-source temporal reconciliation. Bounded by the
     * (track_id, timestamp) index so it stays cheap even for large libraries.
     */
    @Query(
        """
        SELECT id, track_id, timestamp, playDuration, source, content_fingerprint, end_timestamp
        FROM listening_events
        WHERE track_id = :trackId
        AND timestamp BETWEEN :tsMin AND :tsMax
    """,
    )
    suspend fun getEventsForReconciliation(
        trackId: Long,
        tsMin: Long,
        tsMax: Long,
    ): List<ExistingEventRef>

    /**
     * Delete a batch of events by id (used to remove lower-authority events that
     * a higher-authority incoming event replaces during reconciliation).
     */
    @Query("DELETE FROM listening_events WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int

    /**
     * Counts events for [trackId] from [source] inside the half-open window `[startMs, endMs)`.
     * Uses the `(track_id, timestamp)` index so reconstructed-period reconciliation stays O(log N).
     */
    @Query(
        """
        SELECT COUNT(*) FROM listening_events
        WHERE track_id = :trackId
        AND source = :source
        AND timestamp >= :startMs
        AND timestamp < :endMs
    """,
    )
    suspend fun countByTrackSourceInRange(
        trackId: Long,
        source: String,
        startMs: Long,
        endMs: Long,
    ): Int

    /**
     * Deletes events for [trackId] from [source] inside the half-open window `[startMs, endMs)`.
     * Used only when a newer reconstructed backup replaces an earlier count for the same period,
     * never touching events from live tracking or other sources.
     */
    @Query(
        """
        DELETE FROM listening_events
        WHERE track_id = :trackId
        AND source = :source
        AND timestamp >= :startMs
        AND timestamp < :endMs
    """,
    )
    suspend fun deleteByTrackSourceInRange(
        trackId: Long,
        source: String,
        startMs: Long,
        endMs: Long,
    ): Int

    /**
     * Batch insert with automatic, source-aware deduplication. This is the single
     * chokepoint every import path (Spotify JSON, Last.fm, YouTube Music, ZIP
     * restore) routes through, so the protection lives here.
     *
     * Layer 1 — content fingerprint (idempotency): a deterministic SHA-256 of
     *   (source|track_id|timestamp|playDuration|endTimestamp) is computed for
     *   every incoming event. Any event whose fingerprint already exists in the
     *   DB (or earlier in this same batch) is dropped. This makes re-importing
     *   the same file a complete no-op, immune to timestamp drift.
     *
     * Layer 2 — cross-source temporal reconciliation: the same physical play can
     *   arrive from two sources whose normalized timestamps drift by ~60s
     *   (Spotify endTime vs Last.fm scrobble). Survivors of Layer 1 are compared
     *   against existing events on the same track within a generous window; the
     *   higher-[SourceAuthority] representation wins. A more authoritative
     *   incoming event *replaces* a less authoritative existing one (the latter
     *   is deleted); an equal-or-lower-authority incoming event is skipped, so
     *   real listening data can never be overwritten by an import.
     *
     * Same-source comparisons keep using the tight [DUPLICATE_TOLERANCE_MS] so
     * legitimate back-to-back plays of a track are never merged.
     */
    @Transaction
    suspend fun insertAllBatchedWithDedup(events: List<ListeningEvent>): InsertResult =
        insertAllBatchedWithDedup(events, emptySet())

    /**
     * Bulk-import overload of [insertAllBatchedWithDedup].
     *
     * Any track ID in [knownEmptyTrackIds] was freshly inserted in the same transaction and is
     * guaranteed to have zero pre-existing rows in `listening_events`. Skipping the per-track
     * DB reconciliation SELECT and legacy-fingerprint lookup for those tracks eliminates tens
     * of thousands of redundant queries on multi-year imports while still deduplicating any
     * repeats that appear within the same batch.
     */
    @Transaction
    suspend fun insertAllBatchedWithDedup(
        events: List<ListeningEvent>,
        knownEmptyTrackIds: Set<Long>,
    ): InsertResult {
        if (events.isEmpty()) return InsertResult(0, 0)

        // ── Layer 1: fingerprint every incoming event ──────────────────────
        val withFp =
            events.map { e ->
                if (e.contentFingerprint != null) {
                    e
                } else {
                    e.copy(contentFingerprint = EventFingerprint.compute(e))
                }
            }

        val lookupSet = HashSet<String>(withFp.size)
        val legacyYtmFps = HashMap<Int, String>()
        for (i in withFp.indices) {
            val e = withFp[i]
            val trackIsBrandNew = e.track_id in knownEmptyTrackIds
            if (!trackIsBrandNew) {
                e.contentFingerprint?.let { lookupSet.add(it) }
                if (e.source == YOUTUBE_MUSIC_IMPORT_SOURCE) {
                    val legacyFp =
                        EventFingerprint.compute(
                            source = e.source,
                            trackId = e.track_id,
                            timestamp = e.timestamp - e.playDuration,
                            playDuration = e.playDuration,
                            endTimestamp = e.timestamp,
                        )
                    legacyYtmFps[i] = legacyFp
                    lookupSet.add(legacyFp)
                }
            }
        }

        val existingFps: Set<String> =
            if (lookupSet.isEmpty()) {
                emptySet()
            } else {
                val result = HashSet<String>()
                val chunk = ArrayList<String>(900)
                for (fp in lookupSet) {
                    chunk.add(fp)
                    if (chunk.size == 900) {
                        result.addAll(getExistingFingerprints(chunk))
                        chunk.clear()
                    }
                }
                if (chunk.isNotEmpty()) {
                    result.addAll(getExistingFingerprints(chunk))
                }
                result
            }

        // Drop exact-fingerprint duplicates (DB or earlier in this batch).
        val seenFp = HashSet<String>(withFp.size)
        val layer1Survivors = ArrayList<ListeningEvent>(withFp.size)
        var skipped = 0
        for (i in withFp.indices) {
            val e = withFp[i]
            val fp = e.contentFingerprint
            val legacyFp = legacyYtmFps[i]
            val matchesLegacy = legacyFp != null && legacyFp in existingFps
            if (matchesLegacy || (fp != null && (fp in existingFps || !seenFp.add(fp)))) {
                skipped++
            } else {
                layer1Survivors.add(e)
            }
        }

        // ── Layer 2: cross-source temporal reconciliation ──────────────────
        val toInsert = ArrayList<ListeningEvent>(layer1Survivors.size)
        val toDelete = mutableSetOf<Long>()

        // Group by track for bounded per-track queries (uses the (track_id,
        // timestamp) index). Process higher-authority events first within each
        // track so they claim the slot and lower-authority siblings are dropped.
        val byTrack = layer1Survivors.groupBy { it.track_id }
        for ((trackId, trackEvents) in byTrack) {
            val existing =
                if (trackId in knownEmptyTrackIds) {
                    emptyList()
                } else {
                    val maxIncomingHalf = trackEvents.maxOf { it.playDuration } / 2L
                    val queryPad = maxOf(RECONCILIATION_WINDOW_MS, maxIncomingHalf)
                    val minTs = trackEvents.minOf { it.timestamp } - queryPad
                    val maxTs = trackEvents.maxOf { it.timestamp } + queryPad
                    getEventsForReconciliation(trackId, minTs, maxTs)
                }

            // Existing refs not yet marked for deletion.
            val existingAlive =
                if (existing.isEmpty()) {
                    mutableListOf()
                } else if (toDelete.isEmpty()) {
                    existing.toMutableList()
                } else {
                    existing.filter { it.id !in toDelete }.toMutableList()
                }

            // Fast path: 1 incoming event and 0 existing rows in window → zero Slot/sort allocations.
            if (existingAlive.isEmpty() && trackEvents.size == 1) {
                toInsert.add(trackEvents[0])
                continue
            }

            // Incoming events for this track, most authoritative first (tie → earliest).
            val sortedIncoming =
                if (trackEvents.size <= 1) {
                    trackEvents
                } else {
                    trackEvents.sortedWith(
                        compareByDescending<ListeningEvent> { SourceAuthority.rank(it.source) }
                            .thenBy { it.timestamp },
                    )
                }

            // Timestamps already accepted (existing-kept + incoming-accepted), kept sorted by
            // timestamp so conflict checks binary-search a tight neighborhood instead of scanning
            // every historical play of a heavily-repeated track in O(K^2).
            val acceptedSlots = ArrayList<Slot>(existingAlive.size + sortedIncoming.size)
            var maxSlotDuration = 0L
            for (ex in existingAlive) {
                if (ex.playDuration > maxSlotDuration) maxSlotDuration = ex.playDuration
                acceptedSlots.add(Slot(ex.timestamp, ex.end_timestamp, ex.playDuration, ex.source, true, ex.id))
            }
            if (acceptedSlots.size > 1) {
                acceptedSlots.sortBy { it.timestamp }
            }

            for (incoming in sortedIncoming) {
                val incomingAuth = SourceAuthority.rank(incoming.source)
                val searchWindow =
                    maxOf(
                        RECONCILIATION_WINDOW_MS,
                        maxOf(maxSlotDuration, incoming.playDuration) / 2L,
                    )
                val conflictIdx = findConflictIndex(acceptedSlots, incoming, searchWindow)

                if (conflictIdx < 0) {
                    // No conflict → accept the incoming event.
                    toInsert.add(incoming)
                    if (incoming.playDuration > maxSlotDuration) maxSlotDuration = incoming.playDuration
                    insertSlotSorted(
                        acceptedSlots,
                        Slot(incoming.timestamp, incoming.endTimestamp, incoming.playDuration, incoming.source, false),
                    )
                    continue
                }

                val conflict = acceptedSlots[conflictIdx]
                if (conflict.isExisting && incomingAuth > SourceAuthority.rank(conflict.source)) {
                    // Incoming is more authoritative → it replaces the existing event.
                    // Match by primary key, not by (timestamp, endTimestamp, source): two
                    // legacy rows can share all three, and `first {}` would then delete the
                    // wrong one. Every isExisting slot carries the id it came from.
                    val ref = existingAlive.first { it.id == conflict.existingId }
                    toDelete.add(ref.id)
                    existingAlive.remove(ref)
                    // Replace the slot with the incoming event so later comparisons
                    // see the new (higher-authority) representation.
                    acceptedSlots.removeAt(conflictIdx)
                    if (incoming.playDuration > maxSlotDuration) maxSlotDuration = incoming.playDuration
                    insertSlotSorted(
                        acceptedSlots,
                        Slot(
                            incoming.timestamp,
                            incoming.endTimestamp,
                            incoming.playDuration,
                            incoming.source,
                            false,
                        ),
                    )
                    toInsert.add(incoming)
                } else {
                    // Existing/equal authority wins, or the slot was already taken
                    // by an equal-higher-authority incoming sibling → drop this one.
                    skipped++
                }
            }
        }

        // Delete the lower-authority events that were replaced.
        if (toDelete.isNotEmpty()) {
            toDelete.chunked(900).forEach { ids -> deleteByIds(ids) }
        }

        // Insert the survivors (fingerprint already set on each).
        val inserted =
            if (toInsert.isEmpty()) {
                0
            } else {
                toInsert.chunked(BATCH_SIZE).sumOf { batch -> insertAll(batch).size }
            }

        return InsertResult(inserted = inserted, skipped = skipped, replaced = toDelete.size)
    }

    /** A previously-decided play on a track, used for same-play conflict checks. */
    private data class Slot(
        val timestamp: Long,
        val endTimestamp: Long?,
        val playDuration: Long,
        val source: String,
        val isExisting: Boolean,
        /** listening_events.id when this slot came from the database; null for incoming events. */
        val existingId: Long? = null,
    )

    private fun findConflictIndex(
        sortedSlots: List<Slot>,
        incoming: ListeningEvent,
        searchWindow: Long,
    ): Int {
        if (sortedSlots.isEmpty()) return -1
        val lowerTs = incoming.timestamp - searchWindow
        val upperTs = incoming.timestamp + searchWindow
        var lo = 0
        var hi = sortedSlots.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sortedSlots[mid].timestamp < lowerTs) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        var i = lo
        while (i < sortedSlots.size && sortedSlots[i].timestamp <= upperTs) {
            if (isSamePlay(sortedSlots[i], incoming)) return i
            i++
        }
        return -1
    }

    private fun insertSlotSorted(
        sortedSlots: MutableList<Slot>,
        slot: Slot,
    ) {
        if (sortedSlots.isEmpty() || slot.timestamp >= sortedSlots.last().timestamp) {
            sortedSlots.add(slot)
            return
        }
        var lo = 0
        var hi = sortedSlots.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sortedSlots[mid].timestamp <= slot.timestamp) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        sortedSlots.add(lo, slot)
    }

    /**
     * Decide whether an already-decided [slot] and an [incoming] event represent
     * the same physical play. Same-source uses the tight tolerance (avoids merging
     * legitimate back-to-back plays); different sources use a generous window that
     * absorbs cross-source timestamp drift.
     */
    private fun isSamePlay(
        slot: Slot,
        incoming: ListeningEvent,
    ): Boolean {
        val sameSource = slot.source == incoming.source
        val window: Long =
            if (sameSource) {
                DUPLICATE_TOLERANCE_MS
            } else {
                val half = maxOf(slot.playDuration, incoming.playDuration) / 2L
                if (half < RECONCILIATION_WINDOW_MS) RECONCILIATION_WINDOW_MS else half
            }
        return kotlin.math.abs(slot.timestamp - incoming.timestamp) <= window
    }

    /**
     * Batch insert with chunking for large imports.
     */
    @Transaction
    suspend fun insertAllBatched(events: List<ListeningEvent>): List<Long> {
        val results = mutableListOf<Long>()
        events.chunked(BATCH_SIZE).forEach { batch ->
            results.addAll(insertAll(batch))
        }
        return results
    }

    /**
     * Result of a deduplicating insert operation.
     *
     * @param inserted  events newly written to the database
     * @param skipped   incoming events dropped because an equal/higher-authority
     *                  duplicate already existed (fingerprint or temporal match)
     * @param replaced  existing lower-authority events deleted because a more
     *                  trustworthy incoming event represented the same play
     *                   (cross-source reconciliation). Always 0 for same-source imports.
     */
    data class InsertResult(
        val inserted: Int,
        val skipped: Int,
        val replaced: Int = 0,
    ) {
        val total: Int get() = inserted + skipped
    }

    /**
     * Simple data class for timestamp lookup.
     */
    data class TrackTimestamp(
        val track_id: Long,
        val timestamp: Long,
    )

    /**
     * Lightweight view of an existing event used for cross-source reconciliation.
     * Field names match the underlying column names so Room can map them directly.
     */
    data class ExistingEventRef(
        val id: Long,
        val track_id: Long,
        val timestamp: Long,
        val playDuration: Long,
        val source: String,
        val content_fingerprint: String?,
        val end_timestamp: Long?,
    )

    /** Desktop source → count breakdown. */
    data class SourceCount(
        val source: String,
        val cnt: Int,
    )

    /** Artist name → count. */
    data class ArtistCount(
        val artist: String,
        val cnt: Int,
    )

    /** Track title + artist → count. */
    data class TrackCount(
        val title: String,
        val artist: String,
        val cnt: Int,
    )

    @Delete
    suspend fun delete(event: ListeningEvent)

    @Query("DELETE FROM listening_events WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM listening_events WHERE track_id = :trackId")
    suspend fun deleteByTrackId(trackId: Long)

    /**
     * Delete all listening events for one track.
     * Used by track merge after the events have been re-inserted against
     * the target track through the dedup pipeline.
     */
    @Query("DELETE FROM listening_events WHERE track_id = :trackId")
    suspend fun deleteEventsForTrack(trackId: Long): Int

    /**
     * Keyset page of events for backup export. Rows are fetched in id order,
     * page after page, so the full history is never materialized in memory at
     * once. Pass the last seen id as [afterId], starting at 0.
     *
     * [maxId] caps the scan at the snapshot boundary captured before the export
     * began. Live tracking keeps inserting rows during a backup; rows above the
     * boundary are excluded so the archive never contains events whose track row
     * is missing from the same snapshot (those would be silently dropped on
     * restore).
     */
    @Query("SELECT * FROM listening_events WHERE id > :afterId AND id <= :maxId ORDER BY id ASC LIMIT :limit")
    suspend fun getEventsPage(
        afterId: Long,
        maxId: Long,
        limit: Int,
    ): List<ListeningEvent>

    /** Highest event id at the moment of the call — export snapshot boundary. */
    @Query("SELECT COALESCE(MAX(id), 0) FROM listening_events")
    suspend fun getMaxEventId(): Long

    // Enhanced Engagement Queries

    /**
     * Get total skip count for a track.
     */
    @Query("SELECT COUNT(*) FROM listening_events WHERE track_id = :trackId AND was_skipped = 1")
    suspend fun getSkipCountForTrack(trackId: Long): Int

    /**
     * Get total replay count for a track.
     */
    @Query("SELECT COUNT(*) FROM listening_events WHERE track_id = :trackId AND is_replay = 1")
    suspend fun getReplayCountForTrack(trackId: Long): Int

    /**
     * Get average completion percentage for a track.
     */
    @Query("SELECT AVG(completionPercentage) FROM listening_events WHERE track_id = :trackId")
    suspend fun getAverageCompletionForTrack(trackId: Long): Float?

    /**
     * Get full play count for a track (completion >= 80%).
     */
    @Query("SELECT COUNT(*) FROM listening_events WHERE track_id = :trackId AND completionPercentage >= 80")
    suspend fun getFullPlayCountForTrack(trackId: Long): Int

    /**
     * Get last play timestamp for a track.
     */
    @Query("SELECT MAX(timestamp) FROM listening_events WHERE track_id = :trackId")
    suspend fun getLastPlayTimestampForTrack(trackId: Long): Long?

    /**
     * Get first play timestamp for a track.
     */
    @Query("SELECT MIN(timestamp) FROM listening_events WHERE track_id = :trackId")
    suspend fun getFirstPlayTimestampForTrack(trackId: Long): Long?

    /**
     * Get total play count for a specific track.
     */
    @Query("SELECT COUNT(*) FROM listening_events WHERE track_id = :trackId")
    suspend fun countByTrackId(trackId: Long): Int

    data class TrackPlaySummary(
        @ColumnInfo(name = "track_id") val trackId: Long,
        @ColumnInfo(name = "play_count") val playCount: Int,
        @ColumnInfo(name = "first_played") val firstPlayed: Long?,
        @ColumnInfo(name = "last_played") val lastPlayed: Long?,
    )

    /**
     * Batch play count + first/last play timestamps for up to 900 tracks in one query.
     * Replaces 3*N per-track queries in unified search and archive pruning.
     */
    @Query(
        """
        SELECT
            track_id,
            COUNT(*) AS play_count,
            MIN(timestamp) AS first_played,
            MAX(timestamp) AS last_played
        FROM listening_events
        WHERE track_id IN (:trackIds)
        GROUP BY track_id
    """,
    )
    suspend fun getTrackPlaySummaries(trackIds: List<Long>): List<TrackPlaySummary>

    /**
     * Check if a track was recently played (within specified milliseconds).
     * Used for replay detection.
     */
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM listening_events 
            WHERE track_id = :trackId 
            AND timestamp >= :sinceTimestamp
        )
    """,
    )
    suspend fun wasRecentlyPlayed(
        trackId: Long,
        sinceTimestamp: Long,
    ): Boolean

    /**
     * Get events by session ID.
     */
    @Query("SELECT * FROM listening_events WHERE session_id = :sessionId ORDER BY timestamp ASC")
    suspend fun getEventsBySessionId(sessionId: String): List<ListeningEvent>

    /**
     * Get total listening time in a time range.
     */
    @Query("SELECT COALESCE(SUM(playDuration), 0) FROM listening_events WHERE timestamp >= :startTime AND timestamp <= :endTime")
    suspend fun getTotalListeningTime(
        startTime: Long,
        endTime: Long,
    ): Long

    /**
     * Get skip rate for a time range.
     */
    @Query(
        """
        SELECT CAST(SUM(CASE WHEN was_skipped = 1 THEN 1 ELSE 0 END) AS FLOAT) / COUNT(*) 
        FROM listening_events 
        WHERE timestamp >= :startTime AND timestamp <= :endTime
    """,
    )
    suspend fun getSkipRate(
        startTime: Long,
        endTime: Long,
    ): Float?

    /**
     * Get average completion for a time range.
     */
    @Query("SELECT AVG(completionPercentage) FROM listening_events WHERE timestamp >= :startTime AND timestamp <= :endTime")
    suspend fun getAverageCompletion(
        startTime: Long,
        endTime: Long,
    ): Float?

    @Query("SELECT COUNT(*) FROM listening_events")
    suspend fun getCount(): Int

    /**
     * Delete all listening events for tracks belonging to a specific artist.
     * Returns the number of deleted rows.
     */
    @Query(
        """
        DELETE FROM listening_events 
        WHERE track_id IN (SELECT id FROM tracks WHERE LOWER(artist) = LOWER(:artistName))
    """,
    )
    suspend fun deleteByArtist(artistName: String): Int

    /**
     * Get the timestamp of the very first listening event (earliest data point).
     */
    @Query("SELECT MIN(timestamp) FROM listening_events")
    suspend fun getEarliestEventTimestamp(): Long?

    /**
     * Get total listening time excluding imported events.
     * Only counts events from actual app usage (real-time tracking).
     */
    @Query(
        """
        SELECT COALESCE(SUM(playDuration), 0) FROM listening_events 
        WHERE source NOT LIKE '%import%'
    """,
    )
    suspend fun getRealListeningTimeMs(): Long

    /**
     * Get total play count excluding imported events.
     * Only counts events from actual app usage (real-time tracking).
     */
    @Query(
        """
        SELECT COUNT(*) FROM listening_events 
        WHERE source NOT LIKE '%import%'
    """,
    )
    suspend fun getRealPlayCount(): Int

    /**
     * Counts for the anonymous daily listening-activity aggregate.
     *
     * Both return numbers only — never which track, artist or app — so the aggregate cannot
     * carry listening content even by accident. Imported history is excluded so the figure
     * reflects tracked listening rather than a one-off bulk import.
     *
     * The window is bounded rather than open-ended so one day's figure describes exactly one
     * calendar day. A rolling `>= since` window drifts with whenever the worker happened to
     * run — a 09:00 run covers 09:00-to-09:00, mixing two afternoons and double-counting
     * yesterday's tail — and it files the result under a day it does not describe.
     */
    @Query(
        """
        SELECT COUNT(*) FROM listening_events
        WHERE timestamp >= :fromMillis AND timestamp < :toMillis AND source NOT LIKE '%import%'
    """,
    )
    suspend fun getTrackedPlayCountBetween(fromMillis: Long, toMillis: Long): Int

    @Query(
        """
        SELECT COUNT(DISTINCT source) FROM listening_events
        WHERE timestamp >= :fromMillis AND timestamp < :toMillis AND source NOT LIKE '%import%'
    """,
    )
    suspend fun getDistinctTrackedSourcesBetween(fromMillis: Long, toMillis: Long): Int

    // ─── Desktop-specific stats queries ──────────────────────────────────────

    /**
     * Total number of plays received from the desktop satellite.
     */
    @Query("SELECT COUNT(*) FROM listening_events WHERE source LIKE 'desktop:%'")
    suspend fun getDesktopPlayCount(): Int

    /**
     * Total listening time (ms) from desktop sources.
     */
    @Query("SELECT COALESCE(SUM(playDuration), 0) FROM listening_events WHERE source LIKE 'desktop:%'")
    suspend fun getDesktopListeningTimeMs(): Long

    /**
     * Breakdown of desktop plays grouped by source app (e.g., "desktop:Spotify Desktop").
     * Returns source → count pairs, ordered by count descending.
     */
    @Query(
        """
        SELECT source, COUNT(*) as cnt 
        FROM listening_events 
        WHERE source LIKE 'desktop:%'
        GROUP BY source 
        ORDER BY cnt DESC
    """,
    )
    suspend fun getDesktopSourceBreakdown(): List<SourceCount>

    /**
     * Top artist played from desktop, by count.
     */
    @Query(
        """
        SELECT t.artist, COUNT(*) as cnt
        FROM listening_events le
        INNER JOIN tracks t ON le.track_id = t.id
        WHERE le.source LIKE 'desktop:%'
        GROUP BY t.artist
        ORDER BY cnt DESC
        LIMIT 1
    """,
    )
    suspend fun getDesktopTopArtist(): ArtistCount?

    /**
     * Top track played from desktop, by count.
     */
    @Query(
        """
        SELECT t.title, t.artist, COUNT(*) as cnt
        FROM listening_events le
        INNER JOIN tracks t ON le.track_id = t.id
        WHERE le.source LIKE 'desktop:%'
        GROUP BY t.title, t.artist
        ORDER BY cnt DESC
        LIMIT 1
    """,
    )
    suspend fun getDesktopTopTrack(): TrackCount?

    /**
     * Count of desktop plays in a given time range.
     */
    @Query(
        """
        SELECT COUNT(*) FROM listening_events 
        WHERE source LIKE 'desktop:%' 
        AND timestamp >= :startTime AND timestamp <= :endTime
    """,
    )
    suspend fun getDesktopPlayCountInRange(
        startTime: Long,
        endTime: Long,
    ): Int

    /**
     * Total desktop listening time (ms) in a given time range.
     */
    @Query(
        """
        SELECT COALESCE(SUM(playDuration), 0) FROM listening_events 
        WHERE source LIKE 'desktop:%' 
        AND timestamp >= :startTime AND timestamp <= :endTime
    """,
    )
    suspend fun getDesktopListeningTimeMsInRange(
        startTime: Long,
        endTime: Long,
    ): Long
}
