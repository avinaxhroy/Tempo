package me.avinas.tempo.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "16h 42m", "42m", "16h", "0m". Digits are what [Numeral] sets large; letters become units. */
fun formatDuration(ms: Long): String {
    val totalMinutes = (ms / 60_000).coerceAtLeast(0)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours == 0L -> "${minutes}m"
        minutes == 0L -> "${hours}h"
        else -> "${hours}h ${minutes}m"
    }
}

/** Hours only, for all-time totals where minutes are noise: "368h". */
fun formatHours(ms: Long): String = "${NumberFormat.getIntegerInstance().format(ms / 3_600_000)}h"

fun formatCount(n: Number): String = NumberFormat.getIntegerInstance().format(n)

/** The app locale, read so composables update when the user switches language. */
@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/**
 * Returns a localized [DateTimeFormatter] with natural CJK date/month order for Chinese,
 * preserving [pattern] verbatim for other locales so existing tests and formats stay unchanged.
 */
fun localizedDateFormatter(pattern: String, locale: Locale = Locale.getDefault()): DateTimeFormatter =
    DateTimeFormatter.ofPattern(localizedDatePattern(pattern, locale), locale)

/**
 * Maps an English-style pattern to a natural Chinese pattern when [locale] is Chinese (`zh`),
 * returning [pattern] untouched otherwise.
 */
fun localizedDatePattern(pattern: String, locale: Locale = Locale.getDefault()): String {
    if (locale.language != "zh") return pattern
    return when (pattern) {
        "EEE d MMM" -> "M月d日 E"
        "d MMM", "MMM d", "MMMM d" -> "M月d日"
        "MMM d, yyyy", "MMMM d, yyyy" -> "yyyy年M月d日"
        "MMMM yyyy" -> "yyyy年M月"
        "MMM yy" -> "yy年M月"
        "MMMM", "MMM" -> "M月"
        "MMM d, HH:mm" -> "M月d日 HH:mm"
        else -> pattern
    }
}
