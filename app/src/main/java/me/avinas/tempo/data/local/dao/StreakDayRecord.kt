package me.avinas.tempo.data.local.dao

import androidx.room.ColumnInfo

data class StreakDayRecord(
    @ColumnInfo(name = "listen_date") val listenDate: String,
    @ColumnInfo(name = "min_ts") val minTimestamp: Long,
    @ColumnInfo(name = "max_ts") val maxTimestamp: Long,
    @ColumnInfo(name = "first_offset") val firstOffsetMinutes: Int?,
    @ColumnInfo(name = "last_offset") val lastOffsetMinutes: Int?,
)
