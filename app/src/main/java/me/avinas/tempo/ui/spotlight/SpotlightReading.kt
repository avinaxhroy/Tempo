package me.avinas.tempo.ui.spotlight

import androidx.compose.runtime.Immutable
import me.avinas.tempo.data.stats.TimeRange
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The order findings are read in on the Spotlight screen: people and songs alternate with habits,
 * so the page has a rhythm instead of a random shuffle. Facts that would repeat each other are
 * dropped: a "first find" for an artist that already has its own card, or the old peak card when
 * the hours card shows the same day.
 */
internal fun spotlightReadingOrder(cards: List<SpotlightCardData>): List<SpotlightCardData> {
    val featuredArtists = cards.mapNotNullTo(HashSet()) { card ->
        when (card) {
            is SpotlightCardData.NewObsession -> card.artistName.lowercase()
            is SpotlightCardData.ArtistLoyalty -> card.artistName.lowercase()
            else -> null
        }
    }
    val hasHours = cards.any { it is SpotlightCardData.CosmicClock }
    return cards
        .filterNot { it is SpotlightCardData.EarlyAdopter && it.artistName.lowercase() in featuredArtists }
        .filterNot { it is SpotlightCardData.ListeningPeak && hasHours }
        .distinctBy { it.id }
        .sortedBy(::readingRank)
}

private fun readingRank(card: SpotlightCardData): Int = when (card) {
    is SpotlightCardData.NewObsession -> 0
    is SpotlightCardData.CosmicClock -> 1
    is SpotlightCardData.ForgottenFavorite -> 2
    is SpotlightCardData.WeekendWarrior -> 3
    is SpotlightCardData.ArtistLoyalty -> 4
    is SpotlightCardData.DeepDive -> 5
    is SpotlightCardData.EarlyAdopter -> 6
    is SpotlightCardData.Discovery -> 7
    is SpotlightCardData.ListeningPeak -> 8
}

/** How far a locked story's period has run, and how many days are left until it opens. */
@Immutable
data class StoryCountdown(val progress: Float, val daysToGo: Int)

/**
 * Countdown for a story that is locked by the calendar ([SpotlightPeriodFormatter.isStoryUnlocked]).
 * `null` when the story is open, and for All time, whose lock depends on data age instead.
 */
internal fun storyCountdown(timeRange: TimeRange, now: LocalDate = LocalDate.now()): StoryCountdown? {
    if (SpotlightPeriodFormatter.isStoryUnlocked(timeRange, now)) return null
    val (start, opens) = when (timeRange) {
        TimeRange.THIS_WEEK -> now.with(DayOfWeek.MONDAY) to now.with(DayOfWeek.SUNDAY)
        TimeRange.THIS_MONTH -> now.withDayOfMonth(1) to now.withDayOfMonth(now.lengthOfMonth())
        TimeRange.THIS_YEAR -> now.withDayOfYear(1) to LocalDate.of(now.year, 12, 1)
        else -> return null
    }
    val span = ChronoUnit.DAYS.between(start, opens).coerceAtLeast(1)
    val done = ChronoUnit.DAYS.between(start, now).coerceIn(0, span)
    return StoryCountdown(progress = done.toFloat() / span, daysToGo = ChronoUnit.DAYS.between(now, opens).toInt().coerceAtLeast(1))
}
