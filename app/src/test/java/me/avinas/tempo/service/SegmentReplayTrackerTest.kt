package me.avinas.tempo.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentReplayTrackerTest {
    @Test
    fun `rewinding to favorite chorus records exact dynamic segment without fixed buckets`() {
        val tracker = SegmentReplayTracker()
        tracker.initializeBaseline(0L)

        // Play cleanly to 1:30
        tracker.recordForwardPlayback(0L, 42_000L)
        tracker.recordForwardPlayback(42_000L, 90_000L)
        assertFalse(tracker.hasSegmentReplays())

        // Rewind to 0:42 and replay 0:42 -> 1:11, then seek forward to 1:35
        tracker.recordBackwardMove(fromMs = 90_000L, toMs = 42_000L)
        tracker.recordForwardPlayback(42_000L, 58_000L)
        tracker.recordForwardPlayback(58_000L, 71_000L)
        tracker.recordForwardSeek(95_000L)

        assertTrue(tracker.hasSegmentReplays())
        val segments = tracker.getReplayedSegments()
        assertEquals(1, segments.size)
        assertEquals(42_000L, segments[0].startMs)
        assertEquals(71_000L, segments[0].endMs)
        assertEquals(1, segments[0].replayCount)
    }

    @Test
    fun `fuzzy IoU clustering merges jittery repeat passes of the same favorite segment`() {
        val tracker = SegmentReplayTracker()
        tracker.initializeBaseline(0L)
        tracker.recordForwardPlayback(0L, 100_000L)

        // Pass 1: 42s -> 71s
        tracker.recordBackwardMove(100_000L, 42_000L)
        tracker.recordForwardPlayback(42_000L, 71_000L)
        // Pass 2: slightly jittered rewind 44s -> 69s
        tracker.recordBackwardMove(71_000L, 44_000L)
        tracker.recordForwardPlayback(44_000L, 69_000L)
        // Finalize via seek
        tracker.recordForwardSeek(105_000L)

        val segments = tracker.getReplayedSegments()
        assertEquals(1, segments.size)
        assertEquals(2, segments[0].replayCount)
        assertEquals(43_000L, segments[0].startMs)
        assertEquals(70_000L, segments[0].endMs)
    }

    @Test
    fun `containment guard prevents short riff from swallowing much longer chorus`() {
        assertFalse(
            SegmentReplayClusterer.shouldMerge(
                aStartMs = 40_000L,
                aEndMs = 45_000L, // 5s riff
                bStartMs = 35_000L,
                bEndMs = 95_000L, // 60s section (12x length ratio > 2.0x)
            ),
        )
        assertTrue(
            SegmentReplayClusterer.shouldMerge(
                aStartMs = 42_000L,
                aEndMs = 70_000L, // 28s
                bStartMs = 44_000L,
                bEndMs = 66_000L, // 22s (length ratio ~1.27x <= 2.0x, containment = 1.0)
            ),
        )
    }

    @Test
    fun `straddling poll boundary merges contiguous ticks cleanly`() {
        val tracker = SegmentReplayTracker()
        tracker.initializeBaseline(0L)
        tracker.recordForwardPlayback(0L, 80_000L)

        // Rewind to 44.2s, advance in small polling steps across arbitrary timestamps
        tracker.recordBackwardMove(80_000L, 44_200L)
        tracker.recordForwardPlayback(44_200L, 49_800L)
        tracker.recordForwardPlayback(49_800L, 55_400L)
        tracker.recordForwardPlayback(55_400L, 62_100L)

        val segments = tracker.getReplayedSegments()
        assertEquals(1, segments.size)
        assertEquals(44_200L, segments[0].startMs)
        assertEquals(62_100L, segments[0].endMs)
    }

    @Test
    fun `short accidental rewind below 4s is ignored while 7s drop is kept`() {
        val tracker = SegmentReplayTracker()
        tracker.initializeBaseline(0L)
        tracker.recordForwardPlayback(0L, 90_000L)

        // Micro-replay of only 2.5s -> ignored
        tracker.recordBackwardMove(90_000L, 50_000L)
        tracker.recordForwardPlayback(50_000L, 52_500L)
        tracker.recordForwardSeek(90_000L)
        assertFalse(tracker.hasSegmentReplays())

        // Short 7s favorite drop -> kept
        tracker.recordBackwardMove(90_000L, 60_000L)
        tracker.recordForwardPlayback(60_000L, 67_000L)
        assertTrue(tracker.hasSegmentReplays())
        val segments = tracker.getReplayedSegments()
        assertEquals(1, segments.size)
        assertEquals(60_000L, segments[0].startMs)
        assertEquals(67_000L, segments[0].endMs)
    }

    @Test
    fun `intro looping is not misclassified as full-song replay whereas 82 percent and 92 percent replay taps are`() {
        val durationMs = 200_000L

        // Intro loop: user plays 0..25s four times (accumulatedPlayMs = 100s > 30s, unique = 25s)
        val introTracker = SegmentReplayTracker()
        introTracker.initializeBaseline(0L)
        introTracker.recordForwardPlayback(0L, 25_000L)
        assertFalse(
            introTracker.isFullSongReplay(
                previousPosMs = 25_000L,
                newPosMs = 1_000L,
                accumulatedPlayMs = 100_000L,
                estimatedDurationMs = durationMs,
            ),
        )

        // Genuine user tapping Replay at 82% (164s) and 92% (184s)
        val fullTracker = SegmentReplayTracker()
        fullTracker.initializeBaseline(0L)
        fullTracker.recordForwardPlayback(0L, 164_000L)
        assertTrue(
            fullTracker.isFullSongReplay(
                previousPosMs = 164_000L,
                newPosMs = 1_500L,
                accumulatedPlayMs = 164_000L,
                estimatedDurationMs = durationMs,
            ),
        )
        assertTrue(
            fullTracker.isFullSongReplay(
                previousPosMs = 184_000L,
                newPosMs = 0L,
                accumulatedPlayMs = 184_000L,
                estimatedDurationMs = durationMs,
            ),
        )
    }

    @Test
    fun `playback session integration keeps single replay count after repeated segment rewinds`() {
        val session =
            MusicTrackingService.PlaybackSession(
                packageName = "com.spotify.music",
                title = "Favorite Drop",
                artist = "Artist",
                album = "Album",
                startTimestamp = 1_000L,
                lastRecordedPosition = 0L,
                lastPositionUpdateTime = 1_000L,
                isPlaying = true,
                estimatedDurationMs = 200_000L,
                hasReceivedInitialPosition = true,
            )

        // Normal playback to 1:30
        session.updatePosition(45_000L, isCurrentlyPlaying = true, now = 46_000L)
        session.updatePosition(90_000L, isCurrentlyPlaying = true, now = 91_000L)

        // Rewind to 45s and replay to 70s
        session.updatePosition(45_000L, isCurrentlyPlaying = true, now = 92_000L)
        session.updatePosition(70_000L, isCurrentlyPlaying = true, now = 117_000L)

        // Rewind to 46s and replay to 71s
        session.updatePosition(46_000L, isCurrentlyPlaying = true, now = 118_000L)
        session.updatePosition(71_000L, isCurrentlyPlaying = true, now = 143_000L)

        assertFalse(session.pendingReplayDetected)
        assertTrue(session.hasSegmentReplays())

        val segments = session.getReplayedSegments()
        assertEquals(1, segments.size)
        assertEquals(2, segments[0].replayCount)
        assertTrue(segments[0].startMs in 45_000L..46_000L)
        assertTrue(segments[0].endMs in 70_000L..71_000L)

        // Exceeding 200s wall play duration via segment rewinds does NOT split mid-song
        assertFalse(
            PlaybackStateClassifier.shouldSplitOnExceededDuration(
                playedMs = 235_000L,
                estimatedDurationMs = 200_000L,
                currentPositionMs = 120_000L,
                hasSegmentReplays = session.hasSegmentReplays(),
            ),
        )
    }
}
