package me.avinas.tempo.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlaybackSessionFinishTest {
    private val t0 = 1_000_000L

    private fun playingSession(
        positionMs: Long = 0L,
        durationMs: Long? = 200_000L,
    ) = MusicTrackingService.PlaybackSession(
        packageName = "com.example.player",
        title = "Track",
        artist = "Artist",
        album = null,
        startTimestamp = t0,
        isPlaying = true,
        estimatedDurationMs = durationMs,
        hasReceivedInitialPosition = true,
        playbackStartPosition = positionMs,
        lastRecordedPosition = positionMs,
        lastKnownPosition = positionMs,
        lastPositionUpdateTime = t0,
    )

    @Test
    fun `ending a session is not a pause`() {
        val session = playingSession()
        session.updatePosition(60_000L, isCurrentlyPlaying = true, now = t0 + 60_000L)

        session.finish(now = t0 + 60_000L)

        assertEquals(0, session.pauseCount)
        assertFalse(session.isPlaying)
    }

    @Test
    fun `song that played to the end after the last poll is saved as a full play`() {
        val session = playingSession()
        // Last poll at 180 s; the song (200 s) ends and the next one starts. Its first callback
        // arrives 1 s into the new track.
        session.updatePosition(180_000L, isCurrentlyPlaying = true, now = t0 + 180_000L)

        val credited = session.finish(now = t0 + 201_000L, replacedByPositionMs = 1_000L)

        assertEquals(20_000L, credited)
        assertEquals(200_000L, session.calculateCurrentPlayDuration(t0 + 201_000L))
    }

    @Test
    fun `screen-off freeze cannot credit past the end of the track`() {
        val session = playingSession()
        session.updatePosition(50_000L, isCurrentlyPlaying = true, now = t0 + 50_000L)

        // Tempo was frozen for ten minutes; two songs later it finally hears about a change.
        session.finish(now = t0 + 650_000L, replacedByPositionMs = 90_000L)

        assertEquals(200_000L, session.calculateCurrentPlayDuration(t0 + 650_000L))
    }

    @Test
    fun `skip mid-song only credits time until the next track started`() {
        val session = playingSession()
        session.updatePosition(50_000L, isCurrentlyPlaying = true, now = t0 + 50_000L)

        // Skipped at ~60 s; the next track is 2 s in when its callback is handled.
        session.finish(now = t0 + 62_000L, replacedByPositionMs = 2_000L)

        assertEquals(60_000L, session.calculateCurrentPlayDuration(t0 + 62_000L))
    }

    @Test
    fun `unknown duration caps the unobserved tail`() {
        val session = playingSession(durationMs = null)
        session.updatePosition(40_000L, isCurrentlyPlaying = true, now = t0 + 40_000L)

        session.finish(now = t0 + 400_000L)

        assertEquals(
            40_000L + UnobservedPlaybackRules.UNKNOWN_DURATION_TAIL_CAP_MS,
            session.calculateCurrentPlayDuration(t0 + 400_000L),
        )
    }

    @Test
    fun `paused session gets no tail credit`() {
        val session = playingSession()
        session.updatePosition(70_000L, isCurrentlyPlaying = false, now = t0 + 70_000L)

        session.finish(now = t0 + 500_000L)

        assertEquals(70_000L, session.calculateCurrentPlayDuration(t0 + 500_000L))
        assertEquals(1, session.pauseCount)
    }

    @Test
    fun `player pausing right before the next track is not counted as a pause`() {
        val session = playingSession()
        session.updatePosition(199_500L, isCurrentlyPlaying = true, now = t0 + 199_500L)
        session.updatePosition(200_000L, isCurrentlyPlaying = false, now = t0 + 200_000L)
        assertEquals(1, session.pauseCount)

        session.finish(now = t0 + 201_000L, replacedByPositionMs = 0L)

        assertEquals(0, session.pauseCount)
    }

    @Test
    fun `a real pause long before the track change is kept`() {
        val session = playingSession()
        session.updatePosition(90_000L, isCurrentlyPlaying = false, now = t0 + 90_000L)

        session.finish(now = t0 + 120_000L, replacedByPositionMs = 0L)

        assertEquals(1, session.pauseCount)
    }

    @Test
    fun `buffering time is not extrapolated as play`() {
        val session = playingSession()
        session.updatePosition(30_000L, isCurrentlyPlaying = true, now = t0 + 30_000L)
        // Stuck buffering at 30 s for a minute; the poll marks the session observed.
        session.markObserved(now = t0 + 90_000L)

        session.finish(now = t0 + 95_000L)

        assertEquals(35_000L, session.calculateCurrentPlayDuration(t0 + 95_000L))
    }

    @Test
    fun `wall-clock session stops at the replacing track's start and never exceeds the track length`() {
        val session =
            MusicTrackingService.PlaybackSession(
                packageName = "com.example.player",
                title = "Track",
                artist = "Artist",
                album = null,
                startTimestamp = t0,
                isPlaying = true,
                estimatedDurationMs = 180_000L,
            )

        session.finish(now = t0 + 900_000L)

        assertEquals(180_000L, session.calculateCurrentPlayDuration(t0 + 900_000L))
    }

    @Test
    fun `unobserved start is credited and moves the start time back`() {
        val now = t0 + 600_000L
        val session = playingSession(positionMs = 90_000L).apply { startTimestamp = now; lastPositionUpdateTime = now }

        session.creditUnobservedStart(90_000L, now)

        assertEquals(90_000L, session.calculateCurrentPlayDuration(now))
        assertEquals(0L, session.playbackStartPosition)
        assertEquals(now - 90_000L, session.startTimestamp)
    }
}
