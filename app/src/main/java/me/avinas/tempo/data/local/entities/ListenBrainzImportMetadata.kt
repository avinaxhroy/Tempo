package me.avinas.tempo.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Tracks ListenBrainz import sessions (both API pagination and offline export file imports).
 *
 * Stores configuration, crash-safe cursor state (`current_max_ts`), cumulative counters, and the
 * incremental sync watermark (`last_sync_cursor` in Unix seconds).
 */
@Entity(tableName = "listenbrainz_import_metadata")
data class ListenBrainzImportMetadata(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "listenbrainz_username")
    val listenbrainzUsername: String,
    @ColumnInfo(name = "import_mode")
    val importMode: String,
    @ColumnInfo(name = "import_tier")
    val importTier: String,
    @ColumnInfo(name = "active_track_threshold")
    val activeTrackThreshold: Int,
    @ColumnInfo(name = "recent_months_included")
    val recentMonthsIncluded: Int,
    @ColumnInfo(name = "total_listens_found")
    val totalListensFound: Long,
    @ColumnInfo(name = "earliest_listen")
    val earliestListen: Long? = null,
    @ColumnInfo(name = "latest_listen")
    val latestListen: Long? = null,
    @ColumnInfo(name = "status")
    val status: String = STATUS_PENDING,
    /** Unix timestamp (seconds) cursor for resuming backwards API pagination (`max_ts`). */
    @ColumnInfo(name = "current_max_ts")
    val currentMaxTs: Long? = null,
    @ColumnInfo(name = "pages_fetched")
    val pagesFetched: Int = 0,
    @ColumnInfo(name = "listens_processed")
    val listensProcessed: Long = 0,
    @ColumnInfo(name = "events_imported")
    val eventsImported: Long = 0,
    @ColumnInfo(name = "tracks_created")
    val tracksCreated: Long = 0,
    @ColumnInfo(name = "artists_created")
    val artistsCreated: Long = 0,
    @ColumnInfo(name = "listens_archived")
    val listensArchived: Long = 0,
    @ColumnInfo(name = "duplicates_skipped")
    val duplicatesSkipped: Long = 0,
    /** Newest `listened_at` (Unix seconds) imported, used by incremental sync. */
    @ColumnInfo(name = "last_sync_cursor")
    val lastSyncCursor: Long? = null,
    @ColumnInfo(name = "last_sync_timestamp")
    val lastSyncTimestamp: Long? = null,
    @ColumnInfo(name = "import_started_at")
    val importStartedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "import_completed_at")
    val importCompletedAt: Long? = null,
    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_DISCOVERING = "DISCOVERING"
        const val STATUS_IN_PROGRESS = "IN_PROGRESS"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_CANCELLED = "CANCELLED"

        const val MODE_API = "API"
        const val MODE_FILE = "FILE"

        const val TIER_QUICK = "QUICK"
        const val TIER_STANDARD = "STANDARD"
        const val TIER_DEEP = "DEEP"
        const val TIER_ALL_ACTIVE = "ALL_ACTIVE"
    }

    val isResumable: Boolean
        get() = status == STATUS_IN_PROGRESS

    val isComplete: Boolean
        get() = status == STATUS_COMPLETED

    val progressPercentage: Int
        get() =
            if (totalListensFound > 0) {
                ((listensProcessed * 100) / totalListensFound).toInt().coerceIn(0, 100)
            } else {
                0
            }
}
