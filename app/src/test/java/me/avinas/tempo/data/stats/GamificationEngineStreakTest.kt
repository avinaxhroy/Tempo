package me.avinas.tempo.data.stats

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * Streak behaviour across timezones, in the terms the repositories now pass in.
 *
 * Day lists come from the SQL fragments in [me.avinas.tempo.data.local.LocalTimeSql], which freeze
 * each play in the zone it was recorded in; `today` is the current date in the most recent play's
 * zone ([me.avinas.tempo.data.local.DeviceTimeZone.todayIn]). These tests therefore describe the
 * exact pair the app computes, without a database or a clock.
 */
class GamificationEngineStreakTest {
    @Test
    fun `a trip cannot re-bucket history and shorten a streak`() {
        // The report: 110 days in the UK, read as 40 on landing in Thailand. With every day frozen
        // in the zone it was played in, the count no longer depends on where the phone is.
        val dates = consecutiveDaysEndingOn("2024-03-01", 110)

        val streak = GamificationEngine.calculateStreak(dates, LocalDate.parse("2024-03-01"))

        assertEquals(110, streak.currentStreak)
        assertEquals(110, streak.longestStreak)
    }

    @Test
    fun `the newest day still counts when a westward trip puts it ahead of the phone`() {
        // Flying west: the play is recorded on 2024-03-02 in the zone it happened in, while the
        // phone (now behind that zone) still reads 2024-03-01. Passing the phone's date used to
        // pass the row over as "in the future" and drop a day off the streak.
        val dates = listOf("2024-03-02", "2024-03-01")

        assertEquals(2, GamificationEngine.calculateStreak(dates, LocalDate.parse("2024-03-01")).currentStreak)
    }

    @Test
    fun `an eastward flight that loses a calendar day keeps the streak alive`() {
        // Last play at home on 2024-03-01; a +12 hop skips 2024-03-02 entirely, so the phone reads
        // 2024-03-03. The anchor is the last play's zone, where it is still 2024-03-02 -- yesterday
        // -- and the streak survives.
        val dates = listOf("2024-03-01")

        assertEquals(1, GamificationEngine.calculateStreak(dates, LocalDate.parse("2024-03-02")).currentStreak)
    }

    @Test
    fun `days counted twice by a westbound trip are still one listening day`() {
        // Crossing a boundary west repeats a calendar date; the duplicate must not inflate the run.
        val dates = listOf("2024-03-03", "2024-03-03", "2024-03-02", "2024-03-01")

        assertEquals(3, GamificationEngine.calculateStreak(dates, LocalDate.parse("2024-03-03")).currentStreak)
    }

    @Test
    fun `not having listened yet today does not break the streak`() {
        val dates = listOf("2024-03-02", "2024-03-01")

        assertEquals(2, GamificationEngine.calculateStreak(dates, LocalDate.parse("2024-03-03")).currentStreak)
    }

    @Test
    fun `two silent days end the streak`() {
        val dates = listOf("2024-03-01", "2024-02-28")

        val streak = GamificationEngine.calculateStreak(dates, LocalDate.parse("2024-03-03"))

        assertEquals(0, streak.currentStreak)
        assertEquals(1, streak.longestStreak)
    }

    @Test
    fun `longest streak spans the whole history regardless of the current zone`() {
        val oldRun = consecutiveDaysEndingOn("2023-11-30", 110)
        val recentRun = consecutiveDaysEndingOn("2024-03-03", 3)
        val dates = (recentRun + oldRun).sortedDescending()

        val streak = GamificationEngine.calculateStreak(dates, LocalDate.parse("2024-03-03"))

        assertEquals(3, streak.currentStreak)
        assertEquals(110, streak.longestStreak)
    }

    @Test
    fun `empty and unparseable histories are tolerated`() {
        assertEquals(0, GamificationEngine.calculateStreak(emptyList(), LocalDate.parse("2024-03-03")).currentStreak)
        assertEquals(0, GamificationEngine.calculateStreak(listOf("not-a-date"), LocalDate.parse("2024-03-03")).currentStreak)
    }

    @Test
    fun `corrupt future-dated events cannot wipe a 289-day streak`() {
        val today = LocalDate.parse("2026-11-26")
        val realDates = consecutiveDaysEndingOn("2026-11-26", 290)
        val corrupted = listOf("2099-01-01", today.plusDays(5).toString()) + realDates

        val details = GamificationEngine.calculateStreakDetails(
            corrupted.map { GamificationEngine.StreakDay(LocalDate.parse(it)) },
            today,
        )

        assertEquals(290, details.currentStreak)
        assertEquals(290, details.longestStreak)
        assertEquals(today, details.lastStreakDate)
        assertEquals(290, details.totalActiveDays)
    }

    @Test
    fun `eastward timezone jump skipping a calendar date preserves streak continuity`() {
        // Last play in New York (-300): 2024-03-01 23:00 -05:00 (2024-03-02T04:00:00Z)
        // Next play in Tokyo (+540): 2024-03-03 08:00 +09:00 (2024-03-02T23:00:00Z) -- 19h later
        val day1Ts = Instant.parse("2024-03-02T04:00:00Z").toEpochMilli()
        val day3Ts = Instant.parse("2024-03-02T23:00:00Z").toEpochMilli()
        val days = listOf(
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-03"),
                minTimestampMs = day3Ts,
                maxTimestampMs = day3Ts,
                firstOffsetMinutes = 540,
                lastOffsetMinutes = 540,
            ),
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-01"),
                minTimestampMs = day1Ts,
                maxTimestampMs = day1Ts,
                firstOffsetMinutes = -300,
                lastOffsetMinutes = -300,
            ),
        )

        val details = GamificationEngine.calculateStreakDetails(days, LocalDate.parse("2024-03-03"))

        assertEquals(2, details.currentStreak)
        assertEquals(2, details.longestStreak)
        assertEquals(LocalDate.parse("2024-03-01"), details.currentStreakStartDate)
    }

    @Test
    fun `same-timezone two-day calendar gap breaks the streak even if timestamps are ~24h apart`() {
        // 2024-03-01 23:55 UTC and 2024-03-03 00:05 UTC -- missed all of 2024-03-02 in UTC
        val day1Ts = Instant.parse("2024-03-01T23:55:00Z").toEpochMilli()
        val day3Ts = Instant.parse("2024-03-03T00:05:00Z").toEpochMilli()
        val days = listOf(
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-03"),
                minTimestampMs = day3Ts,
                maxTimestampMs = day3Ts,
                firstOffsetMinutes = 0,
                lastOffsetMinutes = 0,
            ),
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-01"),
                minTimestampMs = day1Ts,
                maxTimestampMs = day1Ts,
                firstOffsetMinutes = 0,
                lastOffsetMinutes = 0,
            ),
        )

        val details = GamificationEngine.calculateStreakDetails(days, LocalDate.parse("2024-03-03"))

        assertEquals(1, details.currentStreak)
        assertEquals(1, details.longestStreak)
    }

    @Test
    fun `multi-flight day preserves eastward jump using correlated first and last offsets`() {
        // Day 1 last play in NY (-300): 2024-03-01 23:00 -05:00 (2024-03-02T04:00:00Z)
        // Day 3 first play in Tokyo (+540): 2024-03-03 08:00 +09:00 (2024-03-02T23:00:00Z),
        // then flew west to LA (-480) later that same calendar day.
        val day1Ts = Instant.parse("2024-03-02T04:00:00Z").toEpochMilli()
        val day3FirstTs = Instant.parse("2024-03-02T23:00:00Z").toEpochMilli()
        val day3LastTs = Instant.parse("2024-03-03T20:00:00Z").toEpochMilli()
        val days = listOf(
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-03"),
                minTimestampMs = day3FirstTs,
                maxTimestampMs = day3LastTs,
                firstOffsetMinutes = 540,
                lastOffsetMinutes = -480,
            ),
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-01"),
                minTimestampMs = day1Ts,
                maxTimestampMs = day1Ts,
                firstOffsetMinutes = -300,
                lastOffsetMinutes = -300,
            ),
        )

        val details = GamificationEngine.calculateStreakDetails(days, LocalDate.parse("2024-03-03"))

        assertEquals(2, details.currentStreak)
        assertEquals(2, details.longestStreak)
    }

    @Test
    fun `skipping a day at home then flying east later on day 3 does not falsely bridge`() {
        // Played Day 1 in NY (-300), skipped all of Day 2 in NY, played Day 3 morning in NY (-300),
        // then flew to Tokyo (+540) later on Day 3.
        val day1Ts = Instant.parse("2024-03-02T04:00:00Z").toEpochMilli()
        val day3FirstTs = Instant.parse("2024-03-03T13:00:00Z").toEpochMilli()
        val day3LastTs = Instant.parse("2024-03-04T02:00:00Z").toEpochMilli()
        val days = listOf(
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-03"),
                minTimestampMs = day3FirstTs,
                maxTimestampMs = day3LastTs,
                firstOffsetMinutes = -300,
                lastOffsetMinutes = 540,
            ),
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-01"),
                minTimestampMs = day1Ts,
                maxTimestampMs = day1Ts,
                firstOffsetMinutes = -300,
                lastOffsetMinutes = -300,
            ),
        )

        val details = GamificationEngine.calculateStreakDetails(days, LocalDate.parse("2024-03-03"))

        assertEquals(1, details.currentStreak)
        assertEquals(1, details.longestStreak)
    }

    @Test
    fun `DST spring forward (+60m) with a missed calendar day breaks the streak`() {
        // Sat 2024-03-09 23:30 EST (-300) -> Mon 2024-03-11 09:00 EDT (-240), 32.5h silence skipping Sunday
        val satTs = Instant.parse("2024-03-10T04:30:00Z").toEpochMilli()
        val monTs = Instant.parse("2024-03-11T13:00:00Z").toEpochMilli()
        val days = listOf(
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-11"),
                minTimestampMs = monTs,
                maxTimestampMs = monTs,
                firstOffsetMinutes = -240,
                lastOffsetMinutes = -240,
            ),
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-09"),
                minTimestampMs = satTs,
                maxTimestampMs = satTs,
                firstOffsetMinutes = -300,
                lastOffsetMinutes = -300,
            ),
        )

        val details = GamificationEngine.calculateStreakDetails(days, LocalDate.parse("2024-03-11"))

        assertEquals(1, details.currentStreak)
        assertEquals(1, details.longestStreak)
    }

    @Test
    fun `zero or negative timestamps do not trigger timezone jump bridging`() {
        val days = listOf(
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-03"),
                minTimestampMs = 1_000L,
                maxTimestampMs = 1_000L,
                firstOffsetMinutes = 540,
                lastOffsetMinutes = 540,
            ),
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-01"),
                minTimestampMs = 0L,
                maxTimestampMs = 0L,
                firstOffsetMinutes = -300,
                lastOffsetMinutes = -300,
            ),
        )

        val details = GamificationEngine.calculateStreakDetails(days, LocalDate.parse("2024-03-03"))

        assertEquals(1, details.currentStreak)
    }

    @Test
    fun `merging duplicate StreakDay entries correlates offsets by timestamp regardless of order`() {
        val day1Ts = Instant.parse("2024-03-02T04:00:00Z").toEpochMilli()
        val day3EarlyTs = Instant.parse("2024-03-02T23:00:00Z").toEpochMilli()
        val day3LateTs = Instant.parse("2024-03-03T20:00:00Z").toEpochMilli()
        val days = listOf(
            // Late entry listed BEFORE early entry on the same calendar date
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-03"),
                minTimestampMs = day3LateTs,
                maxTimestampMs = day3LateTs,
                firstOffsetMinutes = -480,
                lastOffsetMinutes = -480,
            ),
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-03"),
                minTimestampMs = day3EarlyTs,
                maxTimestampMs = day3EarlyTs,
                firstOffsetMinutes = 540,
                lastOffsetMinutes = 540,
            ),
            GamificationEngine.StreakDay(
                date = LocalDate.parse("2024-03-01"),
                minTimestampMs = day1Ts,
                maxTimestampMs = day1Ts,
                firstOffsetMinutes = -300,
                lastOffsetMinutes = -300,
            ),
        )

        val details = GamificationEngine.calculateStreakDetails(days, LocalDate.parse("2024-03-03"))

        assertEquals(2, details.currentStreak)
        assertEquals(2, details.totalActiveDays)
    }

    @Test
    fun `only future-dated events return all zeros`() {
        val today = LocalDate.parse("2026-11-26")
        val details = GamificationEngine.calculateStreakDetails(
            listOf(GamificationEngine.StreakDay(LocalDate.parse("2099-01-01"))),
            today,
        )

        assertEquals(0, details.currentStreak)
        assertEquals(0, details.longestStreak)
        assertEquals(null, details.lastStreakDate)
        assertEquals(0, details.totalActiveDays)
    }

    @Test
    fun `calculateStreakDetails merges duplicates handles unsorted input and crosses leap year and year boundaries`() {
        val days = listOf(
            GamificationEngine.StreakDay(LocalDate.parse("2024-01-01")),
            GamificationEngine.StreakDay(LocalDate.parse("2023-12-30")),
            GamificationEngine.StreakDay(LocalDate.parse("2023-12-31")),
            GamificationEngine.StreakDay(LocalDate.parse("2023-12-31")),
            GamificationEngine.StreakDay(LocalDate.parse("2024-02-28")),
            GamificationEngine.StreakDay(LocalDate.parse("2024-02-29")),
            GamificationEngine.StreakDay(LocalDate.parse("2024-03-01")),
            GamificationEngine.StreakDay(LocalDate.parse("2024-03-02")),
        )

        val details = GamificationEngine.calculateStreakDetails(days, LocalDate.parse("2024-03-02"))

        assertEquals(4, details.currentStreak)
        assertEquals(LocalDate.parse("2024-02-28"), details.currentStreakStartDate)
        assertEquals(4, details.longestStreak)
        assertEquals(LocalDate.parse("2024-02-28"), details.longestStreakStartDate)
        assertEquals(LocalDate.parse("2024-03-02"), details.longestStreakEndDate)
        assertEquals(7, details.totalActiveDays)
    }

    private fun consecutiveDaysEndingOn(
        end: String,
        count: Int,
    ): List<String> {
        val last = LocalDate.parse(end)
        return (0 until count).map { last.minusDays(it.toLong()).toString() }.sortedDescending()
    }
}
