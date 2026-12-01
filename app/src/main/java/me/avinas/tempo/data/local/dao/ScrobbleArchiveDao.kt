package me.avinas.tempo.data.local.dao

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import me.avinas.tempo.data.local.entities.ScrobbleArchive

/**
 * DAO for scrobble archive operations.
 *
 * The archive stores compressed scrobble data for long-tail tracks
 * that don't affect leaderboard rankings but preserve complete history.
 */
@Dao
interface ScrobbleArchiveDao {
    companion object {
        // Batch size for bulk operations
        const val BATCH_SIZE = 100
    }

    // Basic CRUD Operations
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(archive: ScrobbleArchive): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(archives: List<ScrobbleArchive>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(archive: ScrobbleArchive): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(archives: List<ScrobbleArchive>): List<Long>

    @Update
    suspend fun update(archive: ScrobbleArchive)

    @Update
    suspend fun updateAll(archives: List<ScrobbleArchive>)

    @Delete
    suspend fun delete(archive: ScrobbleArchive)

    @Query("DELETE FROM scrobbles_archive WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM scrobbles_archive WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int

    @Query("DELETE FROM scrobbles_archive WHERE import_id = :importId")
    suspend fun deleteByImportId(importId: Long): Int

    // Query Operations
    @Query("SELECT * FROM scrobbles_archive WHERE id = :id")
    suspend fun getById(id: Long): ScrobbleArchive?

    @Query("SELECT * FROM scrobbles_archive WHERE track_hash = :trackHash LIMIT 1")
    suspend fun getByTrackHash(trackHash: String): ScrobbleArchive?

    @Query("SELECT * FROM scrobbles_archive WHERE track_hash IN (:trackHashes)")
    suspend fun getByTrackHashes(trackHashes: List<String>): List<ScrobbleArchive>

    @Query("SELECT * FROM scrobbles_archive ORDER BY play_count DESC")
    suspend fun getAll(): List<ScrobbleArchive>

    @Query("SELECT * FROM scrobbles_archive ORDER BY play_count DESC")
    fun observeAll(): Flow<List<ScrobbleArchive>>

    /**
     * Keyset page of archive rows for backup export.
     * Rows are fetched in id order, page after page, so the full archive
     * (200K+ rows for large Last.fm histories) is never materialized in
     * memory at once. Pass the last seen id as [afterId], starting at 0.
     *
     * [maxId] caps the scan at the snapshot boundary captured before the export
     * began, so rows inserted by a concurrent import/tracking during the backup
     * are excluded from the archive.
     */
    @Query("SELECT * FROM scrobbles_archive WHERE id > :afterId AND id <= :maxId ORDER BY id ASC LIMIT :limit")
    suspend fun getArchivePage(
        afterId: Long,
        maxId: Long,
        limit: Int,
    ): List<ScrobbleArchive>

    /** Highest archive row id at the moment of the call — export snapshot boundary. */
    @Query("SELECT COALESCE(MAX(id), 0) FROM scrobbles_archive")
    suspend fun getMaxArchiveId(): Long

    @Query("SELECT COUNT(*) FROM scrobbles_archive")
    suspend fun getTotalCount(): Int

    @Query("SELECT COALESCE(SUM(play_count), 0) FROM scrobbles_archive")
    suspend fun getTotalPlayCount(): Long

    // Search Operations
    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE track_title LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun searchByTitle(
        query: String,
        limit: Int = 50,
    ): List<ScrobbleArchive>

    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE artist_name LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun searchByArtist(
        query: String,
        limit: Int = 50,
    ): List<ScrobbleArchive>

    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE (track_title LIKE '%' || :query || '%' COLLATE NOCASE
               OR artist_name LIKE '%' || :query || '%' COLLATE NOCASE)
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun search(
        query: String,
        limit: Int = 50,
    ): List<ScrobbleArchive>

    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE LOWER(artist_name) = LOWER(:artist) 
        AND LOWER(track_title) = LOWER(:title)
        LIMIT 1
    """,
    )
    suspend fun findByArtistAndTitle(
        artist: String,
        title: String,
    ): ScrobbleArchive?

    /**
     * Rows for a normalized artist name, for artist merge rewriting archived scrobbles to the
     * canonical identity.
     */
    @Query("SELECT * FROM scrobbles_archive WHERE artist_name_normalized = :artistNormalized")
    suspend fun getByArtistNormalized(artistNormalized: String): List<ScrobbleArchive>

    /**
     * Archive rows whose artist credit contains the name anywhere. Boundary-aware
     * replacement happens in Kotlin; this query only narrows the candidate set.
     */
    @Query("SELECT * FROM scrobbles_archive WHERE INSTR(LOWER(artist_name), LOWER(:artistName)) > 0")
    suspend fun getByArtistNameContaining(artistName: String): List<ScrobbleArchive>

    // Date Range Queries
    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE first_scrobble <= :endTime AND last_scrobble >= :startTime
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun getInDateRange(
        startTime: Long,
        endTime: Long,
        limit: Int = 100,
    ): List<ScrobbleArchive>

    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE first_scrobble <= :endTime AND last_scrobble >= :startTime
        ORDER BY last_scrobble DESC
        LIMIT :limit
    """,
    )
    suspend fun getInDateRangeByRecency(
        startTime: Long,
        endTime: Long,
        limit: Int = 500,
    ): List<ScrobbleArchive>

    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE id > :afterId AND first_scrobble <= :endTime AND last_scrobble >= :startTime
        ORDER BY id ASC
        LIMIT :limit
    """,
    )
    suspend fun getInDateRangePage(
        startTime: Long,
        endTime: Long,
        afterId: Long,
        limit: Int = 1000,
    ): List<ScrobbleArchive>

    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE artist_name_normalized = :artistNormalized
        AND first_scrobble <= :endTime AND last_scrobble >= :startTime
        ORDER BY play_count DESC
    """,
    )
    suspend fun getByArtistInDateRange(
        artistNormalized: String,
        startTime: Long,
        endTime: Long,
    ): List<ScrobbleArchive>

    // Paginated Queries (for History Screen)
    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE 
            (:startTime IS NULL OR last_scrobble >= :startTime) AND
            (:endTime IS NULL OR first_scrobble <= :endTime) AND
            (:searchQuery IS NULL OR :searchQuery = '' OR 
                track_title LIKE '%' || :searchQuery || '%' OR 
                artist_name LIKE '%' || :searchQuery || '%' OR 
                album_name LIKE '%' || :searchQuery || '%')
        ORDER BY last_scrobble DESC
        LIMIT :limit OFFSET :offset
    """,
    )
    suspend fun getArchivePaginated(
        searchQuery: String? = null,
        startTime: Long? = null,
        endTime: Long? = null,
        limit: Int,
        offset: Int,
    ): List<ScrobbleArchive>

    // `countArchive` was removed here: it had no callers anywhere in the project, and it was an
    // unbounded SELECT COUNT(*) over three leading-wildcard LIKEs, so it could only ever have been
    // a full scan. Nothing needed it; leaving it would have invited a future caller to reach for
    // the most expensive query in this file.

    // Top Tracks Queries
    @Query(
        """
        SELECT * FROM scrobbles_archive 
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun getTopByPlayCount(limit: Int = 100): List<ScrobbleArchive>

    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE artist_name_normalized = :artistNormalized
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun getTopByArtist(
        artistNormalized: String,
        limit: Int = 50,
    ): List<ScrobbleArchive>

    // Statistics Queries
    @Query(
        """
        SELECT COALESCE(SUM(play_count), 0) FROM scrobbles_archive 
        WHERE first_scrobble <= :endTime AND last_scrobble >= :startTime
    """,
    )
    suspend fun getTotalScrobblesInRange(
        startTime: Long,
        endTime: Long,
    ): Long

    @Query(
        """
        SELECT COUNT(*) FROM scrobbles_archive 
        WHERE first_scrobble <= :endTime AND last_scrobble >= :startTime
    """,
    )
    suspend fun getUniqueTracksInRange(
        startTime: Long,
        endTime: Long,
    ): Int

    @Query("SELECT COUNT(DISTINCT artist_name_normalized) FROM scrobbles_archive")
    suspend fun getUniqueArtistCount(): Int

    @Query("SELECT COALESCE(SUM(LENGTH(timestamps_blob)), 0) FROM scrobbles_archive")
    suspend fun getStorageSizeBytes(): Long

    /**
     * Album name rewrite during album merge.
     */
    @Query(
        """
        UPDATE scrobbles_archive
        SET album_name = :targetAlbumTitle
        WHERE album_name = :sourceAlbumTitle
        AND artist_name_normalized = :artistNameNormalized
    """,
    )
    suspend fun updateAlbumName(
        sourceAlbumTitle: String,
        targetAlbumTitle: String,
        artistNameNormalized: String,
    ): Int

    // Promotion Operations
    @Query("SELECT EXISTS(SELECT 1 FROM scrobbles_archive WHERE track_hash = :trackHash)")
    suspend fun exists(trackHash: String): Boolean

    @Query(
        """
        SELECT * FROM scrobbles_archive 
        WHERE play_count >= :minPlayCount
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun getCandidatesForPromotion(
        minPlayCount: Int = 10,
        limit: Int = 50,
    ): List<ScrobbleArchive>

    // Batch Operations

    @Transaction
    suspend fun insertAllBatched(archives: List<ScrobbleArchive>): List<Long> {
        val results = mutableListOf<Long>()
        archives.chunked(BATCH_SIZE).forEach { batch ->
            results.addAll(insertAll(batch))
        }
        return results
    }

    /**
     * WARNING: This replaces timestamps entirely. For merging, use upsertWithMerge.
     */
    @Transaction
    suspend fun upsert(archive: ScrobbleArchive): Long {
        val existing = getByTrackHash(archive.trackHash)
        return if (existing != null) {
            update(archive.copy(id = existing.id))
            existing.id
        } else {
            insert(archive)
        }
    }

    /**
     * Merge new timestamps into the existing blob when the track already has an archive row.
     * Needed because the same track can appear in multiple import batches.
     *
     * Returns the archive id and how many of the incoming timestamps were new.
     */
    @Transaction
    suspend fun upsertWithMerge(
        archive: ScrobbleArchive,
        decompressTimestamps: (ByteArray) -> List<Long>,
        compressTimestamps: (List<Long>) -> ByteArray,
    ): Pair<Long, Int> {
        val existing = getByTrackHash(archive.trackHash)

        return if (existing != null) {
            // Merge timestamps
            val existingTimestamps = decompressTimestamps(existing.timestampsBlob).toMutableSet()
            val newTimestamps = decompressTimestamps(archive.timestampsBlob)

            val sizeBefore = existingTimestamps.size
            existingTimestamps.addAll(newTimestamps)
            val newCount = existingTimestamps.size - sizeBefore

            // Recompress merged timestamps
            val sortedTimestamps = existingTimestamps.sorted()
            if (sortedTimestamps.isEmpty()) {
                // Neither blob decoded to anything (corrupt or forged backup data). Leave the
                // existing row untouched - the code below would throw on first()/last().
                return Pair(existing.id, 0)
            }
            val mergedBlob = compressTimestamps(sortedTimestamps)

            // Update with merged data
            val merged =
                existing.copy(
                    timestampsBlob = mergedBlob,
                    playCount = sortedTimestamps.size,
                    firstScrobble = sortedTimestamps.first(),
                    lastScrobble = sortedTimestamps.last(),
                    updatedAt = System.currentTimeMillis(),
                )
            update(merged)

            Pair(existing.id, newCount)
        } else {
            val id = insert(archive)
            val count =
                if (archive.playCount > 0) {
                    archive.playCount
                } else {
                    decompressTimestamps(archive.timestampsBlob).size
                }
            Pair(id, count)
        }
    }

    /**
     * Upsert many archives with timestamp merge inside a single transaction using batched
     * `WHERE track_hash IN (...)` lookups and bulk `insertAll` / `updateAll` writes.
     */
    @Transaction
    suspend fun upsertAllWithMerge(
        archives: List<ScrobbleArchive>,
        decompressTimestamps: (ByteArray) -> List<Long>,
        compressTimestamps: (List<Long>) -> ByteArray,
    ): Int {
        if (archives.isEmpty()) return 0
        upsertAllWithMergeStats(archives, decompressTimestamps, compressTimestamps)
        return archives.size
    }

    data class ArchiveMergeStats(
        val newTimestamps: Int,
        val duplicateTimestamps: Int,
    )

    /**
     * Batched transactional merge returning exact counts of newly added timestamps vs duplicate
     * timestamps. Eliminates N+1 per-row SELECT/INSERT/UPDATE round-trips on large multi-year
     * archive imports (50K+ unique tracks).
     */
    @Transaction
    suspend fun upsertAllWithMergeStats(
        archives: List<ScrobbleArchive>,
        decompressTimestamps: (ByteArray) -> List<Long>,
        compressTimestamps: (List<Long>) -> ByteArray,
    ): ArchiveMergeStats {
        if (archives.isEmpty()) return ArchiveMergeStats(0, 0)

        // Batch-fetch all existing rows matching incoming track hashes (chunked under SQLite's 999 bind limit)
        val existingByHash = HashMap<String, ScrobbleArchive>(archives.size)
        val allHashes = archives.map { it.trackHash }.distinct()
        allHashes.chunked(900).forEach { hashChunk ->
            for (row in getByTrackHashes(hashChunk)) {
                existingByHash[row.trackHash] = row
            }
        }

        val toInsert = ArrayList<ScrobbleArchive>(archives.size)
        val toUpdate = ArrayList<ScrobbleArchive>()
        val insertedByHash = HashMap<String, ScrobbleArchive>()
        var newCount = 0
        var duplicateCount = 0
        val now = System.currentTimeMillis()

        for (archive in archives) {
            val incomingCount = archive.playCount.coerceAtLeast(0)
            val existing = existingByHash[archive.trackHash] ?: insertedByHash[archive.trackHash]

            if (existing != null) {
                val existingTimestamps = decompressTimestamps(existing.timestampsBlob).toMutableSet()
                val incomingTimestamps = decompressTimestamps(archive.timestampsBlob)
                val sizeBefore = existingTimestamps.size
                existingTimestamps.addAll(incomingTimestamps)
                val added = existingTimestamps.size - sizeBefore
                newCount += added
                duplicateCount += (incomingCount - added).coerceAtLeast(0)

                if (added > 0) {
                    val sortedTimestamps = existingTimestamps.sorted()
                    if (sortedTimestamps.isNotEmpty()) {
                        val merged =
                            existing.copy(
                                timestampsBlob = compressTimestamps(sortedTimestamps),
                                playCount = sortedTimestamps.size,
                                firstScrobble = sortedTimestamps.first(),
                                lastScrobble = sortedTimestamps.last(),
                                updatedAt = now,
                            )
                        if (existing.id > 0L) {
                            existingByHash[archive.trackHash] = merged
                            toUpdate.add(merged)
                        } else {
                            // Duplicate track hash within the same incoming list before insert
                            insertedByHash[archive.trackHash] = merged
                        }
                    }
                }
            } else {
                insertedByHash[archive.trackHash] = archive
                toInsert.add(archive)
                newCount += incomingCount
            }
        }

        if (toInsert.isNotEmpty()) {
            // Reconcile any in-batch duplicates that updated `insertedByHash`
            val finalInserts = toInsert.map { insertedByHash[it.trackHash] ?: it }
            finalInserts.chunked(BATCH_SIZE).forEach { chunk ->
                insertAll(chunk)
            }
        }
        if (toUpdate.isNotEmpty()) {
            // Deduplicate if the same existing row was merged multiple times in one batch
            val dedupedUpdates = LinkedHashMap<Long, ScrobbleArchive>(toUpdate.size)
            for (u in toUpdate) dedupedUpdates[u.id] = u
            dedupedUpdates.values.toList().chunked(BATCH_SIZE).forEach { chunk ->
                updateAll(chunk)
            }
        }

        return ArchiveMergeStats(newTimestamps = newCount, duplicateTimestamps = duplicateCount)
    }
}
