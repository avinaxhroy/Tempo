package me.avinas.tempo.ui.spotlight

import android.content.Context
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.design.localizedDateFormatter
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

object SpotlightPeriodFormatter {

    fun effectivePeriodStart(
        timeRange: TimeRange,
        now: LocalDate = LocalDate.now()
    ): LocalDate = when (timeRange) {
        TimeRange.THIS_WEEK -> {
            val weekStart = now.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            if (now.dayOfWeek.value <= 3) weekStart.minusWeeks(1) else weekStart
        }
        TimeRange.THIS_MONTH -> {
            if (now.dayOfMonth <= 3) now.minusMonths(1).withDayOfMonth(1)
            else now.withDayOfMonth(1)
        }
        TimeRange.THIS_YEAR -> now.withDayOfYear(1)
        TimeRange.TODAY -> now
        TimeRange.ALL_TIME -> now
    }

    fun periodLabel(
        timeRange: TimeRange,
        now: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault()
    ): String {
        val start = effectivePeriodStart(timeRange, now)

        return when (timeRange) {
            TimeRange.THIS_MONTH -> start.format(localizedDateFormatter("MMMM", locale))
            TimeRange.THIS_WEEK -> formatWeekLabel(start, locale)
            TimeRange.THIS_YEAR -> start.year.toString()
            TimeRange.ALL_TIME -> "All Time"
            TimeRange.TODAY -> start.format(localizedDateFormatter("MMM d", locale))
        }
    }

    fun periodLabel(
        context: Context,
        timeRange: TimeRange,
        now: LocalDate = LocalDate.now(),
        locale: Locale = Locale.getDefault(),
    ): String = when (timeRange) {
        TimeRange.ALL_TIME -> context.getString(R.string.spotlight_period_all_time)
        else -> periodLabel(timeRange = timeRange, now = now, locale = locale)
    }

    fun viewStoryText(
        context: Context,
        timeRange: TimeRange,
        now: LocalDate = LocalDate.now()
    ): String = when (timeRange) {
        TimeRange.THIS_WEEK, TimeRange.THIS_MONTH, TimeRange.THIS_YEAR ->
            context.getString(R.string.spotlight_view_story_for, periodLabel(context, timeRange, now))
        else -> context.getString(R.string.spotlight_view_story)
    }

    fun storyTitle(
        context: Context,
        timeRange: TimeRange,
        year: Int? = null,
        now: LocalDate = LocalDate.now()
    ): String = when (timeRange) {
        TimeRange.THIS_WEEK, TimeRange.THIS_MONTH -> periodLabel(context, timeRange, now)
        TimeRange.THIS_YEAR -> context.getString(R.string.spotlight_this_year_title, year ?: now.year)
        TimeRange.ALL_TIME -> context.getString(R.string.spotlight_all_time_title)
        else -> context.getString(R.string.spotlight_default_title)
    }

    /**
     * Whether a story for [timeRange] is unlocked by calendar rules. ALL_TIME is excluded: it
     * needs a data-age check that only the ViewModel can do asynchronously.
     */
    fun isStoryUnlocked(timeRange: TimeRange, now: LocalDate = LocalDate.now()): Boolean = when (timeRange) {
        TimeRange.THIS_WEEK -> now.dayOfWeek == DayOfWeek.SUNDAY || now.dayOfWeek.value <= 3
        TimeRange.THIS_MONTH -> now.dayOfMonth <= 3 || now.dayOfMonth == now.lengthOfMonth()
        TimeRange.THIS_YEAR -> now.monthValue >= 12
        else -> true
    }

    /**
     * Best time range for a direct story launch, or `null` when all three are locked.
     * ALL_TIME is intentionally excluded.
     */
    fun getDirectStoryTimeRange(now: LocalDate = LocalDate.now()): TimeRange? =
        listOf(TimeRange.THIS_WEEK, TimeRange.THIS_MONTH, TimeRange.THIS_YEAR)
            .firstOrNull { isStoryUnlocked(it, now) }

    /**
     * Stable key for the story period at [now], used to track whether the user has already
     * viewed it. Format: "W<ISO date>" for week, "M<YYYY-MM>" for month, "Y<YYYY>" for year.
     */
    fun storyPeriodKey(timeRange: TimeRange, now: LocalDate = LocalDate.now()): String {
        val start = effectivePeriodStart(timeRange, now)
        return when (timeRange) {
            TimeRange.THIS_WEEK -> "W${start}"
            TimeRange.THIS_MONTH -> "M${start.year}-${start.monthValue.toString().padStart(2, '0')}"
            TimeRange.THIS_YEAR -> "Y${start.year}"
            else -> "O${start}"
        }
    }

    private fun formatWeekLabel(start: LocalDate, locale: Locale): String {
        val end = start.plusDays(6)
        if (locale.language == "zh") {
            return when {
                start.year != end.year ->
                    "${start.year}年${start.monthValue}月${start.dayOfMonth}日 - ${end.year}年${end.monthValue}月${end.dayOfMonth}日"
                start.month == end.month ->
                    "${start.monthValue}月${start.dayOfMonth}日-${end.dayOfMonth}日"
                else ->
                    "${start.monthValue}月${start.dayOfMonth}日 - ${end.monthValue}月${end.dayOfMonth}日"
            }
        }
        val shortMonth = DateTimeFormatter.ofPattern("MMM", locale)

        return when {
            start.year != end.year ->
                "${start.format(shortMonth)} ${start.dayOfMonth}, ${start.year} - ${end.format(shortMonth)} ${end.dayOfMonth}, ${end.year}"
            start.month == end.month ->
                "${start.format(shortMonth)} ${start.dayOfMonth}-${end.dayOfMonth}"
            else ->
                "${start.format(shortMonth)} ${start.dayOfMonth} - ${end.format(shortMonth)} ${end.dayOfMonth}"
        }
    }
}
