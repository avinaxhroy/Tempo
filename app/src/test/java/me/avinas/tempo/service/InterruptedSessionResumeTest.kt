package me.avinas.tempo.service

import java.lang.reflect.Proxy
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.repository.ListeningRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterruptedSessionResumeTest {

    // ---- InterruptedSessionPolicy ----

    @Test
    fun `shouldRecord accepts mid-song stops and rejects near-start or near-end stops`() {
        // Stopped at 90s of a 210s track
        assertTrue(
            InterruptedSessionPolicy.shouldRecord(
                stopPositionMs = 90_000L,
                accumulatedPlayMs = 90_000L,
                estimatedDurationMs = 210_000L,
                hasReceivedInitialPosition = true,
            ),
        )
        // Without initial MediaSession position
        assertFalse(
            InterruptedSessionPolicy.shouldRecord(
                stopPositionMs = 90_000L,
                accumulatedPlayMs = 90_000L,
                estimatedDurationMs = 210_000L,
                hasReceivedInitialPosition = false,
            ),
        )
        // Near start (< 5s)
        assertFalse(
            InterruptedSessionPolicy.shouldRecord(
                stopPositionMs = 4_000L,
                accumulatedPlayMs = 4_000L,
                estimatedDurationMs = 210_000L,
                hasReceivedInitialPosition = true,
            ),
        )
        // Near end (within 10s or >= 92%)
        assertFalse(
            InterruptedSessionPolicy.shouldRecord(
                stopPositionMs = 202_000L,
                accumulatedPlayMs = 202_000L,
                estimatedDurationMs = 210_000L,
                hasReceivedInitialPosition = true,
            ),
        )
        assertFalse(
            InterruptedSessionPolicy.shouldRecord(
                stopPositionMs = 195_000L,
                accumulatedPlayMs = 195_000L,
                estimatedDurationMs = 210_000L,
                hasReceivedInitialPosition = true,
            ),
        )
    }

    @Test
    fun `canResume validates track, position window, and expiry`() {
        val tEnded = 1_000_000L
        val state = InterruptedSessionState(
            sessionId = "sess-mid",
            packageName = "com.player",
            trackId = 7L,
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            startTimestamp = tEnded - 90_000L,
            endedAtTimestamp = tEnded,
            playbackStartPositionMs = 0L,
            stopPositionMs = 90_000L,
            accumulatedPlayMs = 90_000L,
            estimatedDurationMs = 240_000L,
            pauseCount = 1,
            totalPauseDurationMs = 2_000L,
            seekCount = 0,
            positionUpdatesCount = 6,
            wasSaved = true,
            wasReplay = false,
        )

        // Exact resume position
        assertTrue(
            InterruptedSessionPolicy.canResume(state, "Midnight City", "M83", 90_000L, 240_000L, tEnded + 60_000L),
        )
        // Within 15s backward auto-rewind tolerance
        assertTrue(
            InterruptedSessionPolicy.canResume(state, "Midnight City", "M83", 76_000L, 240_000L, tEnded + 60_000L),
        )
        // Within 35s forward tolerance (e.g. missed poll before app kill)
        assertTrue(
            InterruptedSessionPolicy.canResume(state, "Midnight City", "M83", 120_000L, 240_000L, tEnded + 60_000L),
        )
        // Restarting from beginning is a fresh play, not a resume
        assertFalse(
            InterruptedSessionPolicy.canResume(state, "Midnight City", "M83", 0L, 240_000L, tEnded + 60_000L),
        )
        assertFalse(
            InterruptedSessionPolicy.canResume(state, "Midnight City", "M83", 2_000L, 240_000L, tEnded + 60_000L),
        )
        // Too far from stop position
        assertFalse(
            InterruptedSessionPolicy.canResume(state, "Midnight City", "M83", 180_000L, 240_000L, tEnded + 60_000L),
        )
        // Different track
        assertFalse(
            InterruptedSessionPolicy.canResume(state, "Outro", "M83", 90_000L, 240_000L, tEnded + 60_000L),
        )
        // Expired (> 24 hours)
        assertFalse(
            InterruptedSessionPolicy.canResume(
                state,
                "Midnight City",
                "M83",
                90_000L,
                240_000L,
                tEnded + InterruptedSessionPolicy.MAX_RESUME_WINDOW_MS + 1_000L,
            ),
        )
    }

    @Test
    fun `resolveResumeCandidatePositionMs distinguishes true mid-song resumes from normal playback from zero`() {
        val t0 = 1_000_000L
        // 1. Genuine restart from 0:00 reaching 10s on first 10s poll must NOT trigger adoption
        val normalProgressCandidate = InterruptedSessionPolicy.resolveResumeCandidatePositionMs(
            hasReceivedInitialPosition = true,
            currentPositionMs = 10_000L,
            playbackStartPositionMs = 0L,
            lastRecordedPositionMs = 0L,
            lastPositionUpdateTimeMs = t0,
            sessionStartTimestampMs = t0,
            currentPlayDurationMs = 0L,
            now = t0 + 10_000L,
        )
        assertEquals(null, normalProgressCandidate)

        // 2. Notification-first genuine restart from 0:00 attaching at 10s after 10s wall-clock yields 0ms
        val notifRestartCandidate = InterruptedSessionPolicy.resolveResumeCandidatePositionMs(
            hasReceivedInitialPosition = false,
            currentPositionMs = 10_000L,
            playbackStartPositionMs = 0L,
            lastRecordedPositionMs = 0L,
            lastPositionUpdateTimeMs = t0,
            sessionStartTimestampMs = t0,
            currentPlayDurationMs = 10_000L,
            now = t0 + 10_000L,
        )
        assertEquals(0L, notifRestartCandidate)

        // 3. Notification-first mid-song resume at 90s attaching 2s later at 92s yields 90s
        val notifResumeCandidate = InterruptedSessionPolicy.resolveResumeCandidatePositionMs(
            hasReceivedInitialPosition = false,
            currentPositionMs = 92_000L,
            playbackStartPositionMs = 0L,
            lastRecordedPositionMs = 0L,
            lastPositionUpdateTimeMs = t0,
            sessionStartTimestampMs = t0,
            currentPlayDurationMs = 2_000L,
            now = t0 + 2_000L,
        )
        assertEquals(90_000L, notifResumeCandidate)

        // 4. Session attached while paused at 90s then transitions to play yields 90s
        val pausedResumeCandidate = InterruptedSessionPolicy.resolveResumeCandidatePositionMs(
            hasReceivedInitialPosition = true,
            currentPositionMs = 90_000L,
            playbackStartPositionMs = 90_000L,
            lastRecordedPositionMs = 90_000L,
            lastPositionUpdateTimeMs = t0,
            sessionStartTimestampMs = t0,
            currentPlayDurationMs = 0L,
            now = t0 + 20_000L,
        )
        assertEquals(90_000L, pausedResumeCandidate)

        // 5. Startup pos=0 jumping to 90s after 300ms yields 90s
        val jumpResumeCandidate = InterruptedSessionPolicy.resolveResumeCandidatePositionMs(
            hasReceivedInitialPosition = true,
            currentPositionMs = 90_000L,
            playbackStartPositionMs = 0L,
            lastRecordedPositionMs = 0L,
            lastPositionUpdateTimeMs = t0,
            sessionStartTimestampMs = t0,
            currentPlayDurationMs = 0L,
            now = t0 + 300L,
        )
        assertEquals(90_000L, jumpResumeCandidate)
    }

    // ---- PlaybackSession adoption & position baseline ----

    @Test
    fun `adoptContinuation preserves session identity, accumulates time, and supports subsequent replay`() {
        val t0 = 1_000_000L
        val tEnd1 = t0 + 100_000L
        val interrupted = InterruptedSessionState(
            sessionId = "orig-sess-1",
            packageName = "com.player",
            trackId = 11L,
            title = "Song",
            artist = "Artist",
            album = "Album",
            startTimestamp = t0,
            endedAtTimestamp = tEnd1,
            playbackStartPositionMs = 0L,
            stopPositionMs = 100_000L,
            accumulatedPlayMs = 100_000L,
            estimatedDurationMs = 200_000L,
            pauseCount = 0,
            totalPauseDurationMs = 0L,
            seekCount = 1,
            positionUpdatesCount = 5,
            wasSaved = true,
            wasReplay = false,
        )

        val tResume = tEnd1 + 300_000L
        val resumed = MusicTrackingService.PlaybackSession(
            packageName = "com.player",
            title = "Song",
            artist = "Artist",
            album = "Album",
            startTimestamp = tResume,
            isPlaying = true,
            estimatedDurationMs = 200_000L,
            playbackStartPosition = 100_000L,
            lastKnownPosition = 100_000L,
            lastRecordedPosition = 100_000L,
            hasReceivedInitialPosition = true,
        )

        resumed.adoptContinuation(interrupted, currentPositionMs = 100_000L, now = tResume)

        assertEquals("orig-sess-1", resumed.sessionId)
        assertEquals(t0, resumed.startTimestamp)
        assertEquals(11L, resumed.trackId)
        assertEquals(100_000L, resumed.calculateCurrentPlayDuration(tResume))
        assertEquals(1, resumed.pauseCount)
        assertEquals(300_000L, resumed.totalPauseDurationMs)
        assertTrue(resumed.isResumedContinuation)

        // Play the rest of the song from 100s -> 195s in 5s steps
        var now = tResume
        var pos = 100_000L
        while (pos < 195_000L) {
            pos += 5_000L
            now += 5_000L
            resumed.updatePosition(pos, isCurrentlyPlaying = true, now = now)
        }
        assertEquals(195_000L, resumed.calculateCurrentPlayDuration(now))
        assertFalse(resumed.pendingReplayDetected)

        // Now loop back to 0:00 — because prior [0, 100s] coverage was restored, full replay triggers
        resumed.updatePosition(500L, isCurrentlyPlaying = true, now = now + 5_000L)
        assertTrue(resumed.pendingReplayDetected)
    }

    @Test
    fun `three-part adoptContinuation keeps playbackStartPosition at zero and backfills Unknown Artist`() {
        val t0 = 1_000_000L
        // Part 1: 0s -> 60s
        val part1 = InterruptedSessionState(
            sessionId = "sess-3part",
            packageName = "com.player",
            trackId = 55L,
            title = "Track",
            artist = "Real Artist",
            album = "Real Album",
            startTimestamp = t0,
            endedAtTimestamp = t0 + 60_000L,
            playbackStartPositionMs = 0L,
            stopPositionMs = 60_000L,
            accumulatedPlayMs = 60_000L,
            estimatedDurationMs = 210_000L,
            pauseCount = 0,
            totalPauseDurationMs = 0L,
            seekCount = 0,
            positionUpdatesCount = 3,
            wasSaved = true,
        )

        // Part 2 starts with placeholder "Unknown Artist" and adopts Part 1, plays 60s -> 120s
        val t2 = t0 + 120_000L
        val part2Session = MusicTrackingService.PlaybackSession(
            packageName = "com.player",
            title = "Track",
            artist = "Unknown Artist",
            album = null,
            startTimestamp = t2,
            isPlaying = true,
            hasReceivedInitialPosition = true,
            playbackStartPosition = 60_000L,
            lastRecordedPosition = 60_000L,
            lastKnownPosition = 60_000L,
        )
        part2Session.adoptContinuation(part1, currentPositionMs = 60_000L, now = t2)
        assertEquals("Real Artist", part2Session.artist)
        assertEquals("Real Album", part2Session.album)
        assertEquals(0L, part2Session.playbackStartPosition)

        // Simulate Part 2 playing 60s -> 120s and stopping again
        val part2Interrupted = InterruptedSessionState(
            sessionId = part2Session.sessionId,
            packageName = part2Session.packageName,
            trackId = part2Session.trackId,
            title = part2Session.title,
            artist = part2Session.artist,
            album = part2Session.album,
            startTimestamp = part2Session.startTimestamp,
            endedAtTimestamp = t2 + 60_000L,
            playbackStartPositionMs = part2Session.playbackStartPosition,
            stopPositionMs = 120_000L,
            accumulatedPlayMs = 120_000L,
            estimatedDurationMs = 210_000L,
            pauseCount = part2Session.pauseCount,
            totalPauseDurationMs = part2Session.totalPauseDurationMs,
            seekCount = 0,
            positionUpdatesCount = 6,
            wasSaved = true,
        )

        // Part 3 resumes at 120s, plays to 200s, and loops to 0:00
        val t3 = t2 + 180_000L
        val part3Session = MusicTrackingService.PlaybackSession(
            packageName = "com.player",
            title = "Track",
            artist = "Real Artist",
            album = "Real Album",
            startTimestamp = t3,
            isPlaying = true,
            estimatedDurationMs = 210_000L,
            hasReceivedInitialPosition = true,
            playbackStartPosition = 120_000L,
            lastRecordedPosition = 120_000L,
            lastKnownPosition = 120_000L,
        )
        part3Session.adoptContinuation(part2Interrupted, currentPositionMs = 120_000L, now = t3)
        assertEquals(0L, part3Session.playbackStartPosition)

        var now = t3
        var pos = 120_000L
        while (pos < 200_000L) {
            pos += 10_000L
            now += 10_000L
            part3Session.updatePosition(pos, isCurrentlyPlaying = true, now = now)
        }
        part3Session.updatePosition(500L, isCurrentlyPlaying = true, now = now + 5_000L)
        assertTrue("3-part resumed listen should detect full replay on loop", part3Session.pendingReplayDetected)
    }

    @Test
    fun `updatePosition updates playbackStartPosition on initial position and early jump from zero`() {
        val t0 = 1_000_000L
        val session = MusicTrackingService.PlaybackSession(
            packageName = "com.player",
            title = "Song",
            artist = "Artist",
            album = null,
            startTimestamp = t0,
            isPlaying = true,
            hasReceivedInitialPosition = false,
        )

        // First position is 0ms (player briefly emits 0 before seeking to saved mid-song position)
        session.updatePosition(0L, isCurrentlyPlaying = true, now = t0)
        assertEquals(0L, session.playbackStartPosition)

        // 500ms later player restores saved position 85_000ms
        session.updatePosition(85_000L, isCurrentlyPlaying = true, now = t0 + 500L)
        assertEquals(85_000L, session.playbackStartPosition)
        assertEquals(0L, session.calculateCurrentPlayDuration(t0 + 500L))
    }

    // ---- MusicTrackingManager in-place continuation updates ----

    private fun replaceAwareRepository(rows: MutableList<ListeningEvent>): ListeningRepository {
        var nextId = 1L
        fun upsertRow(event: ListeningEvent): Long {
            if (event.id > 0L) {
                val idx = rows.indexOfFirst { it.id == event.id }
                if (idx >= 0) {
                    rows[idx] = event
                    return event.id
                }
            }
            val assigned = nextId++
            rows.add(event.copy(id = assigned))
            return assigned
        }

        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(
            ListeningRepository::class.java.classLoader,
            arrayOf(ListeningRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "insertAll" -> (args[0] as List<ListeningEvent>).map { upsertRow(it) }
                "insert" -> upsertRow(args[0] as ListeningEvent)
                "getEventsBySessionId" -> rows.filter { it.sessionId == args[0] }
                "shouldPersist" -> true
                "deleteById" -> 1
                "toString" -> "ReplaceAwareFakeListeningRepository"
                else -> error("Unexpected repository call: ${method.name}")
            }
        } as ListeningRepository
    }

    private fun event(
        sessionId: String = "sess-1",
        trackId: Long = 42L,
        timestamp: Long = 1_700_000_000_000L,
        playDuration: Long = 90_000L,
        completionPercentage: Int = 45,
        wasSkipped: Boolean = false,
        isReplay: Boolean = false,
        tzOffsetMinutes: Int? = 330,
    ) = ListeningEvent(
        track_id = trackId,
        timestamp = timestamp,
        playDuration = playDuration,
        completionPercentage = completionPercentage,
        source = "com.player",
        wasSkipped = wasSkipped,
        isReplay = isReplay,
        sessionId = sessionId,
        tzOffsetMinutes = tzOffsetMinutes,
    )

    @Test
    fun `continuation update for persisted session replaces row in place`() = runTest {
        val rows = mutableListOf<ListeningEvent>()
        val manager = MusicTrackingManager(replaceAwareRepository(rows), backgroundScope)

        assertTrue(
            manager.queueEvent(
                event(playDuration = 90_000L, completionPercentage = 45, isReplay = true, tzOffsetMinutes = 330),
                "sess-1",
                isContinuationUpdate = false,
            ),
        )
        // Simulate second half of the song arriving in another batch
        val existingBefore = event(playDuration = 90_000L)
        assertEquals(existingBefore.sessionId, "sess-1")
        // Flush first batch
        val batch1 = manager.filterSessionDuplicates(
            listOf(PendingEvent(event(playDuration = 90_000L, completionPercentage = 45, isReplay = true, tzOffsetMinutes = 330), "sess-1", 0L, 0, false)),
        )
        assertEquals(1, batch1.size)
        rows.add(batch1.single().event.copy(id = 10L))

        val contBatch = manager.filterSessionDuplicates(
            listOf(
                PendingEvent(
                    event(playDuration = 200_000L, completionPercentage = 100, isReplay = false, tzOffsetMinutes = 0),
                    "sess-1",
                    10L,
                    0,
                    isContinuationUpdate = true,
                ),
            ),
        )
        assertEquals(1, contBatch.size)
        val merged = contBatch.single().event
        assertEquals(10L, merged.id)
        assertEquals(200_000L, merged.playDuration)
        assertEquals(100, merged.completionPercentage)
        assertTrue("Original isReplay flag must be preserved", merged.isReplay)
        assertEquals("Original tzOffsetMinutes must be preserved", 330, merged.tzOffsetMinutes)
    }

    @Test
    fun `three-part stop and resume chain collapses into one database row`() = runTest {
        val rows = mutableListOf<ListeningEvent>()
        val manager = MusicTrackingManager(replaceAwareRepository(rows), backgroundScope)

        assertTrue(manager.queueEvent(event(playDuration = 60_000L, completionPercentage = 30), "sess-chain", isContinuationUpdate = false))
        assertTrue(manager.queueEvent(event(playDuration = 120_000L, completionPercentage = 60), "sess-chain", isContinuationUpdate = true))
        assertTrue(manager.queueEvent(event(playDuration = 210_000L, completionPercentage = 100), "sess-chain", isContinuationUpdate = true))
        manager.flushAll()

        assertEquals(1, rows.size)
        assertEquals(210_000L, rows.single().playDuration)
        assertEquals(100, rows.single().completionPercentage)
    }

    @Test
    fun `saveEventImmediate with isContinuationUpdate updates existing row in place`() = runTest {
        val rows = mutableListOf<ListeningEvent>()
        val manager = MusicTrackingManager(replaceAwareRepository(rows), backgroundScope)

        val first = manager.saveEventImmediate(event(playDuration = 80_000L, completionPercentage = 40), isContinuationUpdate = false)
        assertTrue(first.getOrThrow() > 0L)
        assertEquals(1, rows.size)

        val updated = manager.saveEventImmediate(event(playDuration = 190_000L, completionPercentage = 95), isContinuationUpdate = true)
        assertEquals(first.getOrThrow(), updated.getOrThrow())
        assertEquals(1, rows.size)
        assertEquals(190_000L, rows.single().playDuration)
        assertEquals(95, rows.single().completionPercentage)
    }

    @Test
    fun `out-of-order shorter continuation update never regresses completed row`() = runTest {
        val rows = mutableListOf<ListeningEvent>()
        val manager = MusicTrackingManager(replaceAwareRepository(rows), backgroundScope)

        val completed = event(
            playDuration = 200_000L,
            completionPercentage = 95,
            wasSkipped = false,
        ).copy(endTimestamp = 1_700_000_500_000L)
        val firstId = manager.saveEventImmediate(completed, isContinuationUpdate = false).getOrThrow()
        assertTrue(firstId > 0L)

        // Simulate a stale shorter offline retry arriving after the longer completion
        val staleRetry = event(
            playDuration = 40_000L,
            completionPercentage = 19,
            wasSkipped = true,
        ).copy(endTimestamp = 1_700_000_100_000L)
        val updatedId = manager.saveEventImmediate(staleRetry, isContinuationUpdate = true).getOrThrow()

        assertEquals(firstId, updatedId)
        assertEquals(1, rows.size)
        assertEquals(200_000L, rows.single().playDuration)
        assertEquals(95, rows.single().completionPercentage)
        assertFalse("wasSkipped must not regress to true when longer play already persisted", rows.single().wasSkipped)
        assertEquals(1_700_000_500_000L, rows.single().endTimestamp)
    }
}
