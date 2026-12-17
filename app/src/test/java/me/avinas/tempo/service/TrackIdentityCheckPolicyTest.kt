package me.avinas.tempo.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackIdentityCheckPolicyTest {
    private fun check(
        positionMs: Long = 62_000L,
        lastRecordedPositionMs: Long = 50_000L,
        durationMs: Long? = 200_000L,
        elapsedSinceSampleMs: Long = 12_000L,
        queueItemId: Long = -1L,
        lastQueueItemId: Long? = -1L,
        sinceLastCheckMs: Long = 12_000L,
    ) = TrackIdentityCheckPolicy.shouldCheck(
        positionMs = positionMs,
        lastRecordedPositionMs = lastRecordedPositionMs,
        hasReceivedInitialPosition = true,
        durationMs = durationMs,
        elapsedSinceSampleMs = elapsedSinceSampleMs,
        playbackSpeed = 1f,
        queueItemId = queueItemId,
        lastQueueItemId = lastQueueItemId,
        sinceLastCheckMs = sinceLastCheckMs,
    )

    @Test
    fun `steady playback does not read metadata`() {
        assertFalse(check())
    }

    @Test
    fun `position jumping back to the start triggers a check`() {
        assertTrue(check(positionMs = 3_000L, lastRecordedPositionMs = 190_000L))
    }

    @Test
    fun `position past the known end triggers a check`() {
        assertTrue(check(positionMs = 230_000L, lastRecordedPositionMs = 195_000L, elapsedSinceSampleMs = 40_000L))
    }

    @Test
    fun `implausible forward jump triggers a check`() {
        assertTrue(check(positionMs = 120_000L, lastRecordedPositionMs = 50_000L, elapsedSinceSampleMs = 12_000L))
    }

    @Test
    fun `queue item change triggers a check`() {
        assertTrue(check(queueItemId = 8L, lastQueueItemId = 7L))
    }

    @Test
    fun `periodic check still runs after a minute`() {
        assertTrue(check(sinceLastCheckMs = TrackIdentityCheckPolicy.PERIODIC_CHECK_MS))
    }
}
