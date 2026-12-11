package me.avinas.tempo.ui.home

import me.avinas.tempo.data.stats.DailyListening
import me.avinas.tempo.data.stats.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class PeriodBucketsTest {
    private val wednesday = LocalDate.of(2026, 12, 9)

    private fun day(date: LocalDate, minutes: Long) = DailyListening(date.toString(), 1, minutes * 60_000, 1, 1)

    @Test
    fun weekHasSevenDaysWithFutureAndCurrentMarked() {
        val bars = PeriodBuckets.build(TimeRange.THIS_WEEK, listOf(day(wednesday, 42), day(wednesday.minusDays(2), 10)), wednesday, null, Locale.ENGLISH)
        assertEquals(7, bars.size)
        assertEquals(10f, bars[0].value) // Monday
        assertEquals(42f, bars[2].value)
        assertTrue(bars[2].isCurrent)
        assertTrue(bars.drop(3).all { it.isFuture && it.value == 0f })
        assertEquals("M", bars[0].label)
    }

    @Test
    fun monthHasOneBarPerDayAndSparseLabels() {
        val bars = PeriodBuckets.build(TimeRange.THIS_MONTH, emptyList(), wednesday, null, Locale.ENGLISH)
        assertEquals(31, bars.size)
        assertEquals(listOf("1", "8", "15", "22", "29"), bars.mapNotNull { it.label })
        assertTrue(bars[8].isCurrent)
    }

    @Test
    fun yearIsWeeklyAndSumsDaysIntoWeeks() {
        val jan1 = LocalDate.of(2026, 1, 1)
        val bars = PeriodBuckets.build(TimeRange.THIS_YEAR, listOf(day(jan1, 30), day(jan1.plusDays(6), 30), day(jan1.plusDays(7), 5)), wednesday, null, Locale.ENGLISH)
        assertEquals(53, bars.size)
        assertEquals(60f, bars[0].value)
        assertEquals(5f, bars[1].value)
        assertEquals(1, bars.count { it.isCurrent })
        assertTrue(bars.last().isFuture)
        assertEquals("Jan", bars[0].label)
    }

    @Test
    fun allTimeShowsAtLeastTwelveMonths() {
        val bars = PeriodBuckets.build(TimeRange.ALL_TIME, listOf(day(wednesday, 20)), wednesday, wednesday, Locale.ENGLISH)
        assertEquals(12, bars.size)
        assertTrue(bars.last().isCurrent)
        assertEquals(20f, bars.last().value)
    }

    @Test
    fun allTimeSwitchesToYearsPastThreeYears() {
        val earliest = LocalDate.of(2020, 3, 1)
        val bars = PeriodBuckets.build(TimeRange.ALL_TIME, listOf(day(earliest, 15)), wednesday, earliest, Locale.ENGLISH)
        assertEquals((2020..2026).count(), bars.size)
        assertEquals(15f, bars.first().value)
        assertEquals("2026", bars.last().label)
    }
}

class NumeralRunsTest {
    @Test
    fun splitsDigitsFromUnits() {
        assertEquals(listOf("16" to false, "h " to true, "42" to false, "m" to true), me.avinas.tempo.ui.design.splitRuns("16h 42m"))
        assertEquals(listOf("11 " to false, "PM" to true), me.avinas.tempo.ui.design.splitRuns("11 PM"))
        assertEquals(listOf("23:00" to false), me.avinas.tempo.ui.design.splitRuns("23:00"))
    }
}
