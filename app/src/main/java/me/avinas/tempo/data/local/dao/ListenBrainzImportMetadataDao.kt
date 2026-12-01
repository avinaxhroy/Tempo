package me.avinas.tempo.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import me.avinas.tempo.data.local.entities.ListenBrainzImportMetadata

@Dao
interface ListenBrainzImportMetadataDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(metadata: ListenBrainzImportMetadata): Long

    @Update
    suspend fun update(metadata: ListenBrainzImportMetadata)

    @Query("SELECT * FROM listenbrainz_import_metadata ORDER BY import_started_at DESC")
    suspend fun getAll(): List<ListenBrainzImportMetadata>

    @Query("SELECT * FROM listenbrainz_import_metadata WHERE id = :id")
    suspend fun getById(id: Long): ListenBrainzImportMetadata?

    @Query(
        """
        SELECT * FROM listenbrainz_import_metadata
        WHERE listenbrainz_username = :username
        ORDER BY import_started_at DESC
        LIMIT 1
        """,
    )
    suspend fun getLatestForUsername(username: String): ListenBrainzImportMetadata?

    @Query(
        """
        SELECT * FROM listenbrainz_import_metadata
        WHERE status = 'COMPLETED'
        ORDER BY import_completed_at DESC
        LIMIT 1
        """,
    )
    suspend fun getLatestCompleted(): ListenBrainzImportMetadata?

    @Query(
        """
        SELECT * FROM listenbrainz_import_metadata
        WHERE listenbrainz_username = :username
        AND import_mode = 'API'
        AND status = 'COMPLETED'
        ORDER BY import_completed_at DESC
        LIMIT 1
        """,
    )
    suspend fun getLatestCompletedApiForUsername(username: String): ListenBrainzImportMetadata?

    @Query(
        """
        SELECT * FROM listenbrainz_import_metadata
        WHERE status IN ('PENDING', 'DISCOVERING', 'IN_PROGRESS')
        ORDER BY import_started_at DESC
        LIMIT 1
        """,
    )
    suspend fun getActiveImport(): ListenBrainzImportMetadata?

    @Query(
        """
        SELECT * FROM listenbrainz_import_metadata
        WHERE status IN ('PENDING', 'DISCOVERING', 'IN_PROGRESS')
        ORDER BY import_started_at DESC
        LIMIT 1
        """,
    )
    fun observeActiveImport(): Flow<ListenBrainzImportMetadata?>

    @Query("UPDATE listenbrainz_import_metadata SET status = :status WHERE id = :id")
    suspend fun updateStatus(
        id: Long,
        status: String,
    )

    @Query(
        """
        UPDATE listenbrainz_import_metadata
        SET current_max_ts = :currentMaxTs,
            pages_fetched = :pagesFetched,
            listens_processed = :listensProcessed,
            events_imported = :eventsImported,
            tracks_created = :tracksCreated,
            artists_created = :artistsCreated,
            listens_archived = :listensArchived,
            duplicates_skipped = :duplicatesSkipped,
            last_sync_cursor = :lastSyncCursor,
            earliest_listen = :earliestListen,
            latest_listen = :latestListen
        WHERE id = :id
        """,
    )
    suspend fun updateProgress(
        id: Long,
        currentMaxTs: Long?,
        pagesFetched: Int,
        listensProcessed: Long,
        eventsImported: Long,
        tracksCreated: Long,
        artistsCreated: Long,
        listensArchived: Long,
        duplicatesSkipped: Long,
        lastSyncCursor: Long?,
        earliestListen: Long?,
        latestListen: Long?,
    )

    @Query(
        """
        UPDATE listenbrainz_import_metadata
        SET status = 'COMPLETED',
            import_completed_at = :completedAt,
            events_imported = :eventsImported,
            tracks_created = :tracksCreated,
            artists_created = :artistsCreated,
            listens_archived = :listensArchived,
            duplicates_skipped = :duplicatesSkipped,
            last_sync_cursor = :lastSyncCursor,
            earliest_listen = :earliestListen,
            latest_listen = :latestListen
        WHERE id = :id
        """,
    )
    suspend fun markCompleted(
        id: Long,
        completedAt: Long,
        eventsImported: Long,
        tracksCreated: Long,
        artistsCreated: Long,
        listensArchived: Long,
        duplicatesSkipped: Long,
        lastSyncCursor: Long?,
        earliestListen: Long?,
        latestListen: Long?,
    )

    @Query(
        """
        UPDATE listenbrainz_import_metadata
        SET status = 'FAILED',
            import_completed_at = :failedAt,
            error_message = :errorMessage
        WHERE id = :id
        """,
    )
    suspend fun markFailed(
        id: Long,
        failedAt: Long,
        errorMessage: String?,
    )

    @Query(
        """
        UPDATE listenbrainz_import_metadata
        SET last_sync_cursor = :cursor,
            last_sync_timestamp = :timestamp
        WHERE id = :id
        """,
    )
    suspend fun updateSyncCursor(
        id: Long,
        cursor: Long,
        timestamp: Long,
    )

    @Query("DELETE FROM listenbrainz_import_metadata")
    suspend fun deleteAll()
}
