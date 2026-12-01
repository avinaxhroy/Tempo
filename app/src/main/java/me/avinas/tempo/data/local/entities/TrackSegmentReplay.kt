package me.avinas.tempo.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Stores dynamically inferred favorite segment replay intervals (`[startMs, endMs]`) per track,
 * refined across listening sessions via fuzzy IoU/containment clustering without inflating
 * full-song play/replay counts.
 */
@Entity(
    tableName = "track_segment_replays",
    foreignKeys = [
        ForeignKey(
            entity = Track::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["track_id"]),
        Index(value = ["track_id", "replay_count"]),
    ],
)
data class TrackSegmentReplay(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "track_id")
    val trackId: Long,
    @ColumnInfo(name = "start_ms")
    val startMs: Long,
    @ColumnInfo(name = "end_ms")
    val endMs: Long,
    @ColumnInfo(name = "replay_count", defaultValue = "1")
    val replayCount: Int = 1,
    @ColumnInfo(name = "session_count", defaultValue = "1")
    val sessionCount: Int = 1,
    @ColumnInfo(name = "last_replayed_at", defaultValue = "0")
    val lastReplayedAt: Long = 0L,
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)
}
