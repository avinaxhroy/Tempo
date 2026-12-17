package me.avinas.tempo.service

import org.junit.Assert.assertEquals
import org.junit.Test

class UnobservedPlaybackRulesTest {
    @Test
    fun `no head credit while Tempo was watching`() {
        assertEquals(
            0L,
            UnobservedPlaybackRules.headCreditMs(
                gapMs = 25_000L,
                previousTailWallMs = 0L,
                replacingPositionMs = 20_000L,
                playbackSpeed = 1f,
            ),
        )
    }

    @Test
    fun `head credit is limited to the gap not already given to the previous track`() {
        // 5 min dark; previous track took 4 min of it; the new track says it is 2 min in.
        assertEquals(
            60_000L,
            UnobservedPlaybackRules.headCreditMs(
                gapMs = 300_000L,
                previousTailWallMs = 240_000L,
                replacingPositionMs = 120_000L,
                playbackSpeed = 1f,
            ),
        )
    }

    @Test
    fun `head credit never exceeds the new track's position`() {
        assertEquals(
            30_000L,
            UnobservedPlaybackRules.headCreditMs(
                gapMs = 600_000L,
                previousTailWallMs = 60_000L,
                replacingPositionMs = 30_000L,
                playbackSpeed = 1f,
            ),
        )
    }

    @Test
    fun `tail credit scales with playback speed and stops at the end`() {
        assertEquals(
            20_000L,
            UnobservedPlaybackRules.tailCreditMs(
                elapsedSinceSampleMs = 10_000L,
                lastPositionMs = 0L,
                durationMs = 200_000L,
                playbackSpeed = 2f,
            ),
        )
        assertEquals(
            5_000L,
            UnobservedPlaybackRules.tailCreditMs(
                elapsedSinceSampleMs = 60_000L,
                lastPositionMs = 195_000L,
                durationMs = 200_000L,
                playbackSpeed = 1f,
            ),
        )
    }

    @Test
    fun `negative elapsed time credits nothing`() {
        assertEquals(
            0L,
            UnobservedPlaybackRules.tailCreditMs(
                elapsedSinceSampleMs = -5_000L,
                lastPositionMs = 0L,
                durationMs = 200_000L,
                playbackSpeed = 1f,
            ),
        )
    }
}
