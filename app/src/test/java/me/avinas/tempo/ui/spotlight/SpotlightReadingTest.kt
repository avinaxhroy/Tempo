package me.avinas.tempo.ui.spotlight

import me.avinas.tempo.data.stats.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class SpotlightReadingTest {

    private val hours = SpotlightCardData.CosmicClock(
        dayPercentage = 40, nightPercentage = 60, dayTopGenre = "", nightTopGenre = "",
        sunListenerType = "Moon Owl", hourlyLevels = List(24) { it },
    )
    private val obsession = SpotlightCardData.NewObsession(
        artistName = "Seedhe Maut", artistImageUrl = null, playCount = 30, daysKnown = 12, percentOfListening = 14,
    )
    private val firstFind = SpotlightCardData.EarlyAdopter(
        artistName = "seedhe maut", artistImageUrl = null, discoveryDate = "2026-11-02", daysBeforeMainstream = 0,
    )
    private val otherFind = firstFind.copy(artistName = "Karan Aujla")
    private val session = SpotlightCardData.DeepDive(durationMinutes = 95, date = "", timeOfDay = "", topArtist = null)
    private val discovery = SpotlightCardData.Discovery(
        discoveryType = "The Explorer", newContentPercentage = 72, varietyScore = 60, topNewArtist = null, description = "",
    )
    private val peak = SpotlightCardData.ListeningPeak(peakTime = "22:00", peakTimeRange = "20:00 - 00:00", totalMinutes = 300)

    @Test
    fun `findings follow the reading order regardless of the shuffle`() {
        val ordered = spotlightReadingOrder(listOf(discovery, session, hours, otherFind, obsession))
        assertEquals(listOf(obsession, hours, session, otherFind, discovery), ordered)
    }

    @Test
    fun `a first find for an artist that already has a card is dropped`() {
        val ordered = spotlightReadingOrder(listOf(firstFind, obsession))
        assertEquals(listOf(obsession), ordered)
    }

    @Test
    fun `the peak card is dropped when the hours card is shown`() {
        assertEquals(listOf(hours), spotlightReadingOrder(listOf(peak, hours)))
        assertEquals(listOf(peak), spotlightReadingOrder(listOf(peak)))
    }

    @Test
    fun `open stories have no countdown`() {
        assertNull(storyCountdown(TimeRange.THIS_WEEK, LocalDate.of(2026, 12, 13))) // Sunday
        assertNull(storyCountdown(TimeRange.THIS_MONTH, LocalDate.of(2026, 12, 31)))
        assertNull(storyCountdown(TimeRange.THIS_YEAR, LocalDate.of(2026, 12, 11)))
        assertNull(storyCountdown(TimeRange.ALL_TIME, LocalDate.of(2026, 6, 11)))
    }

    @Test
    fun `week counts down to Sunday`() {
        val c = storyCountdown(TimeRange.THIS_WEEK, LocalDate.of(2026, 12, 10))!! // Thursday
        assertEquals(3, c.daysToGo)
        assertEquals(0.5f, c.progress, 0.001f)
    }

    @Test
    fun `month counts down to its last day`() {
        val c = storyCountdown(TimeRange.THIS_MONTH, LocalDate.of(2026, 11, 16))!!
        assertEquals(14, c.daysToGo)
        assertEquals(15f / 29f, c.progress, 0.001f)
    }

    @Test
    fun `year counts down to December 1`() {
        val c = storyCountdown(TimeRange.THIS_YEAR, LocalDate.of(2026, 11, 30))!!
        assertEquals(1, c.daysToGo)
        assertEquals(333f / 334f, c.progress, 0.001f)
    }
}
