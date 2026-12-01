package me.avinas.tempo.widget

import me.avinas.tempo.data.stats.DailyListening
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Direction of a change label such as "+12%", "-5%", "New" or "--". */
enum class Trend { UP, DOWN, FLAT }

/**
 * Week-over-week label for the widgets.
 *
 * With no listening in the previous week there is nothing to compare against. The old code
 * reported "+100%" for that case, including a week with no listening at all.
 */
fun formatWeeklyGrowth(
    currentMs: Long,
    previousMs: Long,
): String =
    when {
        previousMs > 0 -> {
            val percent = ((currentMs - previousMs).toFloat() / previousMs * 100).toInt()
            "${if (percent > 0) "+" else ""}$percent%"
        }

        currentMs > 0 -> "New"
        else -> "--"
    }

fun trendOf(label: String): Trend =
    when {
        label.startsWith("+") && label != "+0%" -> Trend.UP
        label.startsWith("-") && label != "-0%" && label != "--" -> Trend.DOWN
        label == "New" -> Trend.UP
        else -> Trend.FLAT
    }

/**
 * One listening-time value per calendar day from [start] to [end] inclusive, oldest first.
 *
 * The daily query only returns days that have listening, so charting its rows directly squeezed
 * the idle days out and drew a 3-day week as three full-width bars. Days without a row are zero.
 * Capped at seven days; [daily] may be in any order.
 */
fun zeroFilledDailyMs(
    daily: List<DailyListening>,
    start: LocalDate,
    end: LocalDate,
): List<Float> {
    val byDate = daily.associate { it.date to it.totalTimeMs }
    val days = (ChronoUnit.DAYS.between(start, end) + 1).coerceIn(1, 7).toInt()
    return (0 until days).map { (byDate[start.plusDays(it.toLong()).toString()] ?: 0L).toFloat() }
}
