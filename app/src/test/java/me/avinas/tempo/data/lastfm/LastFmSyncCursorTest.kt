package me.avinas.tempo.data.lastfm

import me.avinas.tempo.data.local.entities.LastFmImportMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for Last.fm sync watermark, backwards timestamp cursor, and adaptive rate limiter.
 */
class LastFmSyncCursorTest {
    private val cursorSec = 1_700_000_000L

    // ── SyncWatermark ────────────────────────────────────────────────────────

    @Test
    fun `clean full scan advances to the newest scrobble seen`() {
        val newest = (cursorSec + 500) * 1000
        val result =
            SyncWatermark.nextCursor(
                currentCursor = cursorSec,
                minProcessedMs = (cursorSec + 100) * 1000,
                maxProcessedMs = newest,
                fullyScanned = true,
            )

        assertEquals(newest / 1000, result)
    }

    @Test
    fun `early stop holds currentCursor so older unscanned pages are never skipped`() {
        // Last.fm getRecentTracks walks newest -> oldest. If pages 1..3 returned [t+500..t+100]
        // and page 4 failed (or SYNC_MAX_PAGES hit), pages 4..N contain [t..t+99]. Advancing the
        // cursor to t+100 would permanently drop [t..t+99]; holding at currentCursor re-scans it.
        val result =
            SyncWatermark.nextCursor(
                currentCursor = cursorSec,
                minProcessedMs = (cursorSec + 100) * 1000,
                maxProcessedMs = (cursorSec + 500) * 1000,
                fullyScanned = false,
            )

        assertEquals(cursorSec, result)
    }

    @Test
    fun `cursor never moves backwards`() {
        val result =
            SyncWatermark.nextCursor(
                currentCursor = cursorSec,
                minProcessedMs = (cursorSec - 9_000) * 1000,
                maxProcessedMs = (cursorSec - 8_000) * 1000,
                fullyScanned = true,
            )

        assertEquals(cursorSec, result)
    }

    @Test
    fun `milliseconds truncate down to whole seconds`() {
        val result =
            SyncWatermark.nextCursor(
                currentCursor = cursorSec,
                minProcessedMs = 0,
                maxProcessedMs = (cursorSec + 7) * 1000 + 999,
                fullyScanned = true,
            )

        assertEquals(cursorSec + 7, result)
    }

    // ── LastFmBackwardCursor ─────────────────────────────────────────────────

    @Test
    fun `initial cursor pins to upper bound on fresh import and resumes from earliestScrobble`() {
        val fresh = LastFmBackwardCursor.initial(pinnedUpperBoundSec = 1_750_000_000L, resumeFrom = null)
        assertEquals(1_750_000_000L, fresh.toSec)
        assertEquals(1, fresh.page)

        val resumable =
            LastFmImportMetadata(
                id = 1,
                lastfmUsername = "alice",
                importTier = "STANDARD",
                activeTrackThreshold = 1000,
                recentMonthsIncluded = 12,
                totalScrobblesFound = 200_000,
                earliestScrobble = 1_600_000_000_000L,
                currentPage = 42,
                status = LastFmImportMetadata.STATUS_IN_PROGRESS,
            )
        val resumed = LastFmBackwardCursor.initial(pinnedUpperBoundSec = 1_750_000_000L, resumeFrom = resumable)
        assertEquals(1_600_000_001L, resumed.toSec)
        assertEquals(1, resumed.page)
    }

    @Test
    fun `backward cursor advances to oldestSec + 1 at page 1 in normal case`() {
        val current = LastFmBackwardCursor.Cursor(toSec = 1_700_000_000L, page = 1)
        val step =
            LastFmBackwardCursor.advance(
                current = current,
                pageTimestampsSec = listOf(1_699_999_900L, 1_699_990_000L),
                reportedTotalPages = 500,
            )
        assertEquals(
            LastFmBackwardCursor.Step.Next(LastFmBackwardCursor.Cursor(toSec = 1_699_990_001L, page = 1)),
            step,
        )
    }

    @Test
    fun `backward cursor paginates within same second when more than 200 scrobbles collide`() {
        val current = LastFmBackwardCursor.Cursor(toSec = 1_700_000_000L, page = 1)
        val step =
            LastFmBackwardCursor.advance(
                current = current,
                pageTimestampsSec = listOf(1_699_999_999L, 1_699_999_999L),
                reportedTotalPages = 3,
            )
        assertEquals(
            LastFmBackwardCursor.Step.Next(LastFmBackwardCursor.Cursor(toSec = 1_700_000_000L, page = 2)),
            step,
        )
    }

    @Test
    fun `backward cursor finishes cleanly on last page or unix epoch floor`() {
        val lastPage =
            LastFmBackwardCursor.advance(
                current = LastFmBackwardCursor.Cursor(toSec = 1_700_000_000L, page = 1),
                pageTimestampsSec = listOf(1_699_990_000L),
                reportedTotalPages = 1,
            )
        assertEquals(LastFmBackwardCursor.Step.Done, lastPage)

        val epochFloor =
            LastFmBackwardCursor.advance(
                current = LastFmBackwardCursor.Cursor(toSec = 1_700_000_000L, page = 1),
                pageTimestampsSec = listOf(0L),
                reportedTotalPages = 1,
            )
        assertEquals(LastFmBackwardCursor.Step.Done, epochFloor)
    }

    // ── LastFmRateLimiter ────────────────────────────────────────────────────

    @Test
    fun `rate limiter backs off on 429 and recovers gradually on consecutive successes`() {
        val limiter = LastFmRateLimiter(baseDelayMs = 250L, maxDelayMs = 5_000L)
        assertEquals(250L, limiter.currentDelayMs())

        limiter.onRateLimited()
        assertEquals(1_000L, limiter.currentDelayMs())

        limiter.onRateLimited()
        assertEquals(2_000L, limiter.currentDelayMs())

        repeat(10) { limiter.onSuccess() }
        assertTrue(limiter.currentDelayMs() < 2_000L)

        limiter.reset()
        assertEquals(250L, limiter.currentDelayMs())
    }
}
