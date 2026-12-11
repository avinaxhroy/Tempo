package me.avinas.tempo.ui.home

import me.avinas.tempo.data.stats.DailyListening
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.design.BarDatum
import me.avinas.tempo.ui.design.localizedDateFormatter
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Turns daily listening into the bar run for a period (DESIGN.md §7.1): a week is 7 days, a
 * month one bar per day, a year one bar per week, all time one bar per month (per year past
 * three years). Future buckets are kept so the run always shows the whole period.
 */
object PeriodBuckets {
    private const val MAX_MONTHS = 36
    private const val MAX_LABELS = 6

    fun build(
        range: TimeRange,
        daily: List<DailyListening>,
        today: LocalDate,
        earliest: LocalDate?,
        locale: Locale = Locale.getDefault(),
    ): List<BarDatum> {
        val minutesByDate = daily.associate { LocalDate.parse(it.date) to it.totalTimeMs / 60_000f }
        fun sum(from: LocalDate, toInclusive: LocalDate): Float =
            minutesByDate.entries.sumOf { (d, m) -> if (!d.isBefore(from) && !d.isAfter(toInclusive)) m.toDouble() else 0.0 }.toFloat()

        val dayFormat = localizedDateFormatter("EEE d MMM", locale)
        return when (range) {
            TimeRange.TODAY, TimeRange.THIS_WEEK -> {
                val monday = today.minusDays(today.dayOfWeek.value - 1L)
                (0 until 7).map { i ->
                    val d = monday.plusDays(i.toLong())
                    BarDatum(
                        value = minutesByDate[d] ?: 0f,
                        label = d.dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                        description = d.format(dayFormat),
                        isCurrent = d == today,
                        isFuture = d.isAfter(today),
                    )
                }
            }
            TimeRange.THIS_MONTH -> {
                val month = YearMonth.from(today)
                (1..month.lengthOfMonth()).map { day ->
                    val d = month.atDay(day)
                    BarDatum(
                        value = minutesByDate[d] ?: 0f,
                        label = if ((day - 1) % 7 == 0) "$day" else null,
                        description = d.format(dayFormat),
                        isCurrent = d == today,
                        isFuture = d.isAfter(today),
                    )
                }
            }
            TimeRange.THIS_YEAR -> {
                val jan1 = today.withDayOfYear(1)
                val weeks = (today.lengthOfYear() + 6) / 7
                val weekFormat = localizedDateFormatter("d MMM", locale)
                (0 until weeks).map { w ->
                    val start = jan1.plusDays(w * 7L)
                    val end = minOf(start.plusDays(6), jan1.plusYears(1).minusDays(1))
                    val firstOfMonthInside = (0..6).map { start.plusDays(it.toLong()) }
                        .firstOrNull { it.dayOfMonth == 1 && !it.isAfter(end) && it.monthValue % 2 == 1 }
                    BarDatum(
                        value = sum(start, end),
                        label = firstOfMonthInside?.month?.getDisplayName(TextStyle.SHORT, locale),
                        description = "${start.format(weekFormat)} – ${end.format(weekFormat)}",
                        isCurrent = !today.isBefore(start) && !today.isAfter(end),
                        isFuture = start.isAfter(today),
                    )
                }
            }
            TimeRange.ALL_TIME -> {
                val current = YearMonth.from(today)
                val first = (earliest ?: minutesByDate.keys.minOrNull())?.let(YearMonth::from) ?: current
                val start = minOf(first, current.minusMonths(11))
                val months = ((current.year - start.year) * 12 + current.monthValue - start.monthValue) + 1
                if (months > MAX_MONTHS) {
                    val years = (start.year..current.year).toList()
                    val step = (years.size + MAX_LABELS - 1) / MAX_LABELS
                    years.mapIndexed { i, y ->
                        BarDatum(
                            value = sum(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31)),
                            label = if (i % step == 0 || y == current.year) "$y" else null,
                            description = "$y",
                            isCurrent = y == current.year,
                        )
                    }
                } else {
                    val step = (months + MAX_LABELS - 1) / MAX_LABELS
                    val monthFormat = localizedDateFormatter("MMMM yyyy", locale)
                    val shortFormat = localizedDateFormatter("MMM yy", locale)
                    (0 until months).map { i ->
                        val ym = start.plusMonths(i.toLong())
                        BarDatum(
                            value = sum(ym.atDay(1), ym.atEndOfMonth()),
                            label = if ((months - 1 - i) % step == 0) ym.format(shortFormat) else null,
                            description = ym.format(monthFormat),
                            isCurrent = ym == current,
                        )
                    }
                }
            }
        }
    }
}
