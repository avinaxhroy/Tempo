package me.avinas.tempo.worker

import me.avinas.tempo.data.stats.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class SpotlightUnlockWorkerTest {
    private val utc: ZoneId = ZoneId.of("UTC")

    @Test
    fun `daily work request repeats every 24h without requiring battery not low`() {
        val now = ZonedDateTime.of(2026, 12, 1, 7, 30, 0, 0, utc).toInstant().toEpochMilli()
        val request = SpotlightUnlockWorker.buildDailyWorkRequest(nowMillis = now, zoneId = utc)
        val spec = request.workSpec

        assertEquals(TimeUnit.HOURS.toMillis(24), spec.intervalDuration)
        assertEquals(TimeUnit.MINUTES.toMillis(30), spec.flexDuration)
        assertFalse(spec.constraints.requiresBatteryNotLow())
        assertTrue(request.tags.contains(SpotlightUnlockWorker.WORK_TAG))
    }

    @Test
    fun `calculateInitialDelayMillis before 9am schedules same day`() {
        val now = ZonedDateTime.of(2026, 12, 1, 7, 30, 0, 0, utc).toInstant().toEpochMilli()
        val delay = SpotlightUnlockWorker.calculateInitialDelayMillis(nowMillis = now, zoneId = utc)

        assertEquals(TimeUnit.MINUTES.toMillis(90), delay)
    }

    @Test
    fun `calculateInitialDelayMillis after 9am schedules next day`() {
        val now = ZonedDateTime.of(2026, 12, 1, 19, 59, 0, 0, utc).toInstant().toEpochMilli()
        val delay = SpotlightUnlockWorker.calculateInitialDelayMillis(nowMillis = now, zoneId = utc)

        val expectedMinutes = (13L * 60L) + 1L
        assertEquals(TimeUnit.MINUTES.toMillis(expectedMinutes), delay)
    }

    @Test
    fun `weekly notification fires on Sunday and catches up Mon to Wed without duplicating`() {
        val sunday = LocalDate.of(2026, 11, 29) // Sunday
        val monday = LocalDate.of(2026, 11, 30)
        val wednesday = LocalDate.of(2026, 12, 2)
        val thursday = LocalDate.of(2026, 12, 3)

        val sundayKey = SpotlightUnlockWorker.shouldNotifyPeriod(
            timeRange = TimeRange.THIS_WEEK,
            today = sunday,
            lastNotifiedPeriod = null,
            lastViewedPeriod = null,
        )
        assertEquals("W2026-11-23", sundayKey)

        // Missed Sunday -> catch up on Monday/Wednesday with the exact same period key
        assertEquals(
            "W2026-11-23",
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_WEEK, monday, null, null),
        )
        assertEquals(
            "W2026-11-23",
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_WEEK, wednesday, null, null),
        )

        // Already notified on Sunday -> no duplicate on Monday
        assertNull(
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_WEEK, monday, "W2026-11-23", null),
        )

        // Already viewed in-app -> no push needed
        assertNull(
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_WEEK, sunday, null, "W2026-11-23"),
        )

        // Thu..Sat -> locked
        assertNull(
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_WEEK, thursday, null, null),
        )
    }

    @Test
    fun `monthly notification fires on month end or days 1 to 3 and never mid-month`() {
        val novEnd = LocalDate.of(2026, 11, 30)
        val dec1 = LocalDate.of(2026, 12, 1)
        val dec3 = LocalDate.of(2026, 12, 3)
        val dec15 = LocalDate.of(2026, 12, 15)

        assertEquals(
            "M2026-11",
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_MONTH, novEnd, null, null),
        )
        assertEquals(
            "M2026-11",
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_MONTH, dec1, null, null),
        )
        assertEquals(
            "M2026-11",
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_MONTH, dec3, null, null),
        )
        assertNull(
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_MONTH, dec1, "M2026-11", null),
        )
        assertNull(
            SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_MONTH, dec15, null, null),
        )
    }

    @Test
    fun `yearly notification fires starting Dec 1 once per year`() {
        val nov30 = LocalDate.of(2026, 11, 30)
        val dec1 = LocalDate.of(2026, 12, 1)
        val dec10 = LocalDate.of(2026, 12, 10)

        assertNull(SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_YEAR, nov30, null, null))
        assertEquals("Y2026", SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_YEAR, dec1, null, null))
        assertNull(SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_YEAR, dec10, "Y2026", null))
        assertNull(SpotlightUnlockWorker.shouldNotifyPeriod(TimeRange.THIS_YEAR, dec1, null, "Y2026"))
    }

    @Test
    fun `all-time notification requires 6 months of history and sends only once`() {
        val today = LocalDate.of(2026, 12, 1)
        val sevenMonthsAgo = ZonedDateTime.of(2026, 5, 1, 10, 0, 0, 0, utc).toInstant().toEpochMilli()
        val fiveMonthsAgo = ZonedDateTime.of(2026, 7, 1, 10, 0, 0, 0, utc).toInstant().toEpochMilli()

        assertTrue(
            SpotlightUnlockWorker.shouldNotifyAllTime(
                today = today,
                earliestTimestamp = sevenMonthsAgo,
                allTimeNotified = false,
                legacyLastAllTimeReminderShown = null,
                zoneId = utc,
            ),
        )
        assertFalse(
            SpotlightUnlockWorker.shouldNotifyAllTime(
                today = today,
                earliestTimestamp = fiveMonthsAgo,
                allTimeNotified = false,
                legacyLastAllTimeReminderShown = null,
                zoneId = utc,
            ),
        )
        assertFalse(
            SpotlightUnlockWorker.shouldNotifyAllTime(
                today = today,
                earliestTimestamp = sevenMonthsAgo,
                allTimeNotified = true,
                legacyLastAllTimeReminderShown = null,
                zoneId = utc,
            ),
        )
        assertFalse(
            SpotlightUnlockWorker.shouldNotifyAllTime(
                today = today,
                earliestTimestamp = sevenMonthsAgo,
                allTimeNotified = false,
                legacyLastAllTimeReminderShown = "2026-11-01",
                zoneId = utc,
            ),
        )
    }
}
