package me.avinas.tempo.widget

import me.avinas.tempo.data.stats.DailyListening
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class WeeklyStatsTest {
    private fun day(
        date: String,
        ms: Long,
    ) = DailyListening(date = date, playCount = 1, totalTimeMs = ms, uniqueTracks = 1, uniqueArtists = 1)

    @Test
    fun `growth is signed against last week`() {
        assertEquals("+50%", formatWeeklyGrowth(150, 100))
        assertEquals("-50%", formatWeeklyGrowth(50, 100))
        assertEquals("0%", formatWeeklyGrowth(100, 100))
    }

    @Test
    fun `growth without a previous week is not reported as plus 100 percent`() {
        assertEquals("New", formatWeeklyGrowth(5_000, 0))
        assertEquals("--", formatWeeklyGrowth(0, 0))
    }

    @Test
    fun `trend follows the label`() {
        assertEquals(Trend.UP, trendOf("+12%"))
        assertEquals(Trend.UP, trendOf("New"))
        assertEquals(Trend.DOWN, trendOf("-5%"))
        assertEquals(Trend.FLAT, trendOf("0%"))
        assertEquals(Trend.FLAT, trendOf("+0%"))
        assertEquals(Trend.FLAT, trendOf("--"))
    }

    @Test
    fun `idle days are zero filled in calendar order`() {
        val start = LocalDate.of(2026, 11, 23)
        val end = LocalDate.of(2026, 11, 26)
        val daily = listOf(day("2026-11-26", 300), day("2026-11-23", 100))
        assertEquals(listOf(100f, 0f, 0f, 300f), zeroFilledDailyMs(daily, start, end))
    }

    @Test
    fun `week window is capped at seven days and never empty`() {
        val start = LocalDate.of(2026, 11, 16)
        assertEquals(7, zeroFilledDailyMs(emptyList(), start, start.plusDays(20)).size)
        assertEquals(1, zeroFilledDailyMs(emptyList(), start, start).size)
        assertEquals(1, zeroFilledDailyMs(emptyList(), start, start.minusDays(3)).size)
    }
}
