package me.avinas.tempo.widget

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.widget.utils.WidgetHub
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Everything the "today" widgets display, computed once and shared by [WidgetWorker] (full
 * rebuild) and [TodayRefreshWorker] (cheap event-driven refresh) so the two can never disagree
 * about a figure or a format.
 *
 * Kept free of Android types so the derived strings can be unit-tested on the JVM.
 */
data class TodaySnapshot(
    val date: LocalDate,
    val totalMs: Long,
    val yesterdayMs: Long,
    val playCount: Int,
    val trackCount: Int,
    val albumCount: Int,
    val artistCount: Int,
    val avgSessionMs: Long,
    val hourlyPlays: List<Int>,
    val hourlyTimeMs: List<Long>,
    val currentHour: Int,
) {
    val heroTime: String get() = formatHeroTime(totalMs)
    val shortTime: String get() = formatShortDuration(totalMs)
    val yesterdayShortTime: String get() = formatShortDuration(yesterdayMs)
    val avgSession: String get() = formatShortDuration(avgSessionMs)

    val growthPercent: Float
        get() = if (yesterdayMs > 0) (totalMs - yesterdayMs).toFloat() / yesterdayMs * 100 else 0f

    val growthString: String
        get() = "${if (growthPercent > 0) "+" else ""}${growthPercent.toInt()}%"

    val hoursString: String get() = String.format(Locale.US, "%.1f", totalMs / 3_600_000.0)

    val hourlyPlaysCsv: String get() = hourlyPlays.joinToString(",")

    /** Listening time per hour for the chart; hours that have not happened yet are zero. */
    val chartData: String
        get() = hourlyTimeMs.mapIndexed { hour, ms -> if (hour <= currentHour) ms.toFloat() else 0f }.joinToString(",")
}

/**
 * Loads today's snapshot.
 *
 * TODAY is invalidated first: the repository cache lives five minutes, and the midnight refresh
 * would otherwise be served the figures cached at 23:58 and repaint yesterday as today.
 */
suspend fun StatsRepository.loadTodaySnapshot(now: LocalDateTime = LocalDateTime.now()): TodaySnapshot {
    invalidateCache(TimeRange.TODAY)
    val overview = getListeningOverview(TimeRange.TODAY)
    val comparison = getPeriodComparison(TimeRange.TODAY)
    val hourly = getHourlyDistribution(TimeRange.TODAY).associateBy { it.hour }
    return TodaySnapshot(
        date = now.toLocalDate(),
        totalMs = overview.totalListeningTimeMs,
        yesterdayMs = comparison.previousPeriodTimeMs,
        playCount = overview.totalPlayCount,
        trackCount = overview.uniqueTracksCount,
        albumCount = overview.uniqueAlbumsCount,
        artistCount = overview.uniqueArtistsCount,
        avgSessionMs = overview.averageSessionDurationMs,
        hourlyPlays = (0..23).map { hourly[it]?.playCount ?: 0 },
        hourlyTimeMs = (0..23).map { hourly[it]?.totalTimeMs ?: 0L },
        currentHour = now.hour,
    )
}

/** Writes every "today" key, including the day stamp that lets the renderers spot stale data. */
fun MutablePreferences.putToday(snapshot: TodaySnapshot) {
    fun set(key: String, value: String) {
        this[stringPreferencesKey(key)] = value
    }
    set(WidgetHub.PREF_TODAY_DATE, snapshot.date.toString())
    set(WidgetHub.PREF_TODAY_HOURS, snapshot.hoursString)
    set(WidgetHub.PREF_TODAY_GROWTH, snapshot.growthString)
    set(WidgetHub.PREF_TODAY_CHART_DATA, snapshot.chartData)
    set(WidgetHub.PREF_TODAY_HERO_TIME, snapshot.heroTime)
    set(WidgetHub.PREF_TODAY_PLAY_COUNT, snapshot.playCount.toString())
    set(WidgetHub.PREF_TODAY_TRACK_COUNT, snapshot.trackCount.toString())
    set(WidgetHub.PREF_TODAY_ALBUM_COUNT, snapshot.albumCount.toString())
    set(WidgetHub.PREF_TODAY_ARTIST_COUNT, snapshot.artistCount.toString())
    set(WidgetHub.PREF_TODAY_AVG_SESSION, snapshot.avgSession)
    set(WidgetHub.PREF_TODAY_SHORT_TIME, snapshot.shortTime)
    set(WidgetHub.PREF_TODAY_TOTAL_MS, snapshot.totalMs.toString())
    set(WidgetHub.PREF_YESTERDAY_SHORT_TIME, snapshot.yesterdayShortTime)
    set(WidgetHub.PREF_YESTERDAY_TOTAL_MS, snapshot.yesterdayMs.toString())
    set(WidgetHub.PREF_TODAY_GROWTH_PERCENT, snapshot.growthPercent.toString())
    set(WidgetHub.PREF_TODAY_HOURLY_PLAYS, snapshot.hourlyPlaysCsv)
}

/**
 * True when stored "today" figures belong to an earlier day. A missing stamp is trusted: widgets
 * written before the stamp existed carry real data and are replaced by the next refresh.
 */
fun isStaleDay(stamp: String?, today: LocalDate = LocalDate.now()): Boolean = stamp != null && stamp != today.toString()

/** Slack after midnight so the day boundary has certainly passed when the refresh runs. */
private const val MIDNIGHT_SLACK_MS = 60_000L

/** Milliseconds from [now] to just after the next local midnight. */
fun millisUntilNextMidnightRefresh(now: ZonedDateTime): Long =
    Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone)).toMillis() + MIDNIGHT_SLACK_MS

/** "7 PM", "12 AM", "12 PM": the 12-hour label for [hour] (0-23). */
fun formatPeakHour(hour: Int): String {
    val h12 = if (hour % 12 == 0) 12 else hour % 12
    return "$h12 ${if (hour >= 12) "PM" else "AM"}"
}

/** Hero numeral form for today's total: "1h 3m", "41m", "38s". */
fun formatHeroTime(ms: Long): String {
    val totalMinutes = ms / 60_000
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        ms <= 0L -> "0m"
        hours == 0L && minutes == 0L -> "${ms / 1000}s"
        hours == 0L -> "${minutes}m"
        minutes == 0L -> "${hours}h"
        else -> "${hours}h ${minutes}m"
    }
}

/** Compact form for the comparison labels: "38m", "1.1h". */
fun formatShortDuration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        ms <= 0L -> "0m"
        minutes < 1 -> "<1m"
        minutes < 60 -> "${minutes}m"
        else -> String.format(Locale.US, "%.1fh", minutes / 60.0)
    }
}
