package me.avinas.tempo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TodaySnapshotTest {
    private fun snapshot(
        totalMs: Long = 0,
        yesterdayMs: Long = 0,
        currentHour: Int = 23,
        hourlyTimeMs: List<Long> = List(24) { 0L },
    ) = TodaySnapshot(
        date = LocalDate.of(2026, 11, 26),
        totalMs = totalMs,
        yesterdayMs = yesterdayMs,
        playCount = 0,
        trackCount = 0,
        albumCount = 0,
        artistCount = 0,
        avgSessionMs = 0,
        hourlyPlays = List(24) { 0 },
        hourlyTimeMs = hourlyTimeMs,
        currentHour = currentHour,
    )

    @Test
    fun `growth is zero when yesterday had no listening`() {
        val s = snapshot(totalMs = 600_000, yesterdayMs = 0)
        assertEquals(0f, s.growthPercent, 0f)
        assertEquals("0%", s.growthString)
    }

    @Test
    fun `growth is signed against yesterday`() {
        assertEquals("+50%", snapshot(totalMs = 150, yesterdayMs = 100).growthString)
        assertEquals("-50%", snapshot(totalMs = 50, yesterdayMs = 100).growthString)
    }

    @Test
    fun `chart zeroes hours that have not happened yet`() {
        val s = snapshot(currentHour = 1, hourlyTimeMs = List(24) { 1000L })
        val values = s.chartData.split(",")
        assertEquals(24, values.size)
        assertEquals(listOf("1000.0", "1000.0"), values.take(2))
        assertTrue(values.drop(2).all { it == "0.0" })
    }

    @Test
    fun `hero and short durations`() {
        assertEquals("0m", formatHeroTime(0))
        assertEquals("38s", formatHeroTime(38_000))
        assertEquals("41m", formatHeroTime(41 * 60_000L))
        assertEquals("1h", formatHeroTime(60 * 60_000L))
        assertEquals("1h 3m", formatHeroTime(63 * 60_000L))
        assertEquals("<1m", formatShortDuration(30_000))
        assertEquals("38m", formatShortDuration(38 * 60_000L))
        assertEquals("1.1h", formatShortDuration(66 * 60_000L))
    }

    @Test
    fun `peak hour uses a 12 hour clock`() {
        assertEquals("12 AM", formatPeakHour(0))
        assertEquals("1 AM", formatPeakHour(1))
        assertEquals("11 AM", formatPeakHour(11))
        assertEquals("12 PM", formatPeakHour(12))
        assertEquals("7 PM", formatPeakHour(19))
        assertEquals("11 PM", formatPeakHour(23))
    }

    @Test
    fun `stale day detection trusts legacy data without a stamp`() {
        val today = LocalDate.of(2026, 11, 26)
        assertFalse(isStaleDay(null, today))
        assertFalse(isStaleDay("2026-11-26", today))
        assertTrue(isStaleDay("2026-11-25", today))
    }

    @Test
    fun `midnight refresh lands just after the next local midnight`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = ZonedDateTime.of(2026, 11, 26, 23, 30, 0, 0, zone)
        assertEquals(30 * 60_000L + 60_000L, millisUntilNextMidnightRefresh(now))
        val morning = ZonedDateTime.of(2026, 11, 26, 0, 0, 0, 0, zone)
        assertEquals(24 * 3_600_000L + 60_000L, millisUntilNextMidnightRefresh(morning))
    }

    @Test
    fun `midnight refresh follows the clock across a DST change`() {
        val zone = ZoneId.of("America/New_York")
        val springForwardDay = ZonedDateTime.of(2026, 3, 8, 0, 0, 0, 0, zone)
        assertEquals(23 * 3_600_000L + 60_000L, millisUntilNextMidnightRefresh(springForwardDay))
    }
}
