package me.avinas.tempo.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSessionStateMachineTest {

    @Test
    fun `final playing-to-paused transition accumulates final playback delta`() {
        val t0 = 1_000_000L
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.spotify.music",
            title = "Track",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            hasReceivedInitialPosition = true,
            lastRecordedPosition = 10_000L,
            lastKnownPosition = 10_000L,
            lastPositionUpdateTime = t0,
        )

        // Advance 5s while playing
        session.updatePosition(15_000L, isCurrentlyPlaying = true, now = t0 + 5_000L)
        assertEquals(5_000L, session.calculateCurrentPlayDuration(t0 + 5_000L))
        assertTrue(session.isPlaying)

        // Pause callback arrives 4s later at 19_000ms with isCurrentlyPlaying = false
        session.updatePosition(19_000L, isCurrentlyPlaying = false, now = t0 + 9_000L)
        assertEquals(9_000L, session.calculateCurrentPlayDuration(t0 + 9_000L))
        assertFalse(session.isPlaying)
        assertEquals(1, session.pauseCount)

        // Scrubbing forward while already paused must NOT accumulate play time
        session.updatePosition(40_000L, isCurrentlyPlaying = false, now = t0 + 12_000L)
        assertEquals(9_000L, session.calculateCurrentPlayDuration(t0 + 12_000L))
    }

    @Test
    fun `first MediaSession position preserves bounded wall-clock time without counting mid-track offset`() {
        val t0 = 1_000_000L
        // Notification started session while playing
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.example.player",
            title = "Track",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            hasReceivedInitialPosition = false,
        )

        // 5 seconds later, MediaSession attaches reporting track started at 90_000ms (1:30)
        session.updatePosition(90_000L, isCurrentlyPlaying = true, now = t0 + 5_000L)
        assertEquals(5_000L, session.calculateCurrentPlayDuration(t0 + 5_000L))
        assertTrue(session.hasReceivedInitialPosition)

        // If song was genuinely started at 90_000ms right when created (elapsed ~0ms), offset is NOT counted
        val immediateSession = MusicTrackingService.PlaybackSession(
            packageName = "com.example.player",
            title = "Track",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            hasReceivedInitialPosition = false,
        )
        immediateSession.updatePosition(90_000L, isCurrentlyPlaying = true, now = t0)
        assertEquals(0L, immediateSession.calculateCurrentPlayDuration(t0))
    }

    @Test
    fun `notification-only session without MediaSession positions tracks bounded wall-clock time across pause and resume`() {
        val t0 = 1_000_000L
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.example.notifonly",
            title = "Track",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            estimatedDurationMs = 100_000L,
            hasReceivedInitialPosition = false,
        )

        assertEquals(20_000L, session.calculateCurrentPlayDuration(t0 + 20_000L))
        session.pause(t0 + 20_000L)
        assertEquals(20_000L, session.calculateCurrentPlayDuration(t0 + 120_000L))

        session.resume(t0 + 120_000L)
        assertEquals(100_000L, session.totalPauseDurationMs)
        assertEquals(35_000L, session.calculateCurrentPlayDuration(t0 + 135_000L))

        // Unknown position (-1) syncs play/pause without breaking wall-clock fallback
        session.updatePosition(-1L, isCurrentlyPlaying = false, now = t0 + 140_000L)
        assertFalse(session.isPlaying)
        assertEquals(40_000L, session.calculateCurrentPlayDuration(t0 + 200_000L))
    }

    @Test
    fun `static position poll while playing does not break subsequent delta acceptance`() {
        val t0 = 1_000_000L
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.spotify.music",
            title = "Track",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            hasReceivedInitialPosition = true,
            lastRecordedPosition = 10_000L,
            lastKnownPosition = 10_000L,
            lastPositionUpdateTime = t0,
        )

        // Stale poll returns same 10_000ms at t0 + 5s (e.g. player hadn't refreshed position yet)
        session.updatePosition(10_000L, isCurrentlyPlaying = true, now = t0 + 5_000L)
        // 1s later at t0 + 6s, player catches up to 16_000ms (+6_000ms since t0, >2s since t0+5s!)
        session.updatePosition(16_000L, isCurrentlyPlaying = true, now = t0 + 6_000L)

        assertEquals(6_000L, session.calculateCurrentPlayDuration(t0 + 6_000L))
        assertEquals(0, session.seekCount)
    }

    @Test
    fun `looping back to beginning after sufficient play flags pendingReplayDetected`() {
        val t0 = 1_000_000L
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.spotify.music",
            title = "Track",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            estimatedDurationMs = 100_000L,
            hasReceivedInitialPosition = true,
            accumulatedPositionMs = 95_000L,
            lastRecordedPosition = 98_000L,
            lastKnownPosition = 98_000L,
            lastPositionUpdateTime = t0,
        )

        session.updatePosition(500L, isCurrentlyPlaying = true, now = t0 + 3_000L)
        assertTrue(session.pendingReplayDetected)
    }

    @Test
    fun `playback at 1_5x and 2x speed accumulates deltas without false seek rejection`() {
        val t0 = 1_000_000L
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.spotify.music",
            title = "Podcast-Style Song",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            hasReceivedInitialPosition = true,
            lastRecordedPosition = 0L,
            lastKnownPosition = 0L,
            lastPositionUpdateTime = t0,
        )

        session.updatePosition(7_500L, isCurrentlyPlaying = true, now = t0 + 5_000L, playbackSpeed = 1.5f)
        session.updatePosition(17_500L, isCurrentlyPlaying = true, now = t0 + 10_000L, playbackSpeed = 2.0f)

        assertEquals(17_500L, session.calculateCurrentPlayDuration(t0 + 10_000L))
        assertEquals(0, session.seekCount)
    }

    @Test
    fun `short 28s track loop triggers pendingReplayDetected using scaled threshold`() {
        val t0 = 1_000_000L
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.spotify.music",
            title = "Short Interlude",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            estimatedDurationMs = 28_000L,
            hasReceivedInitialPosition = true,
            accumulatedPositionMs = 24_000L,
            lastRecordedPosition = 26_000L,
            lastKnownPosition = 26_000L,
            lastPositionUpdateTime = t0,
        )

        session.updatePosition(500L, isCurrentlyPlaying = true, now = t0 + 2_000L)
        assertTrue(session.pendingReplayDetected)
    }

    @Test
    fun `concurrent updatePosition calls serialize cleanly without losing or double-counting deltas`() {
        val t0 = 1_000_000L
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.spotify.music",
            title = "Concurrent Track",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            hasReceivedInitialPosition = true,
            lastRecordedPosition = 0L,
            lastKnownPosition = 0L,
            lastPositionUpdateTime = t0,
        )

        val latch = java.util.concurrent.CountDownLatch(1)
        val t1 = Thread {
            latch.await()
            for (i in 1..500) {
                session.updatePosition(i * 100L, isCurrentlyPlaying = true, now = t0 + i * 100L)
            }
        }
        val t2 = Thread {
            latch.await()
            for (i in 1..500) {
                session.calculateCurrentPlayDuration(t0 + i * 100L)
            }
        }
        t1.start()
        t2.start()
        latch.countDown()
        t1.join()
        t2.join()

        assertEquals(50_000L, session.calculateCurrentPlayDuration(t0 + 50_000L))
    }
}
