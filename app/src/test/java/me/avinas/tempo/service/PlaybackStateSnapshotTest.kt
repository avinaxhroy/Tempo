package me.avinas.tempo.service

import android.media.session.PlaybackState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStateSnapshotTest {
    private fun playing(
        positionMs: Long,
        updateAt: Long,
        speed: Float = 1f,
        queueItemId: Long = -1L,
    ) = PlaybackStateSnapshot(PlaybackState.STATE_PLAYING, positionMs, updateAt, speed, queueItemId)

    @Test
    fun `progress republish while playing is redundant`() {
        assertTrue(playing(61_000L, 11_000L).isRepublishOf(playing(60_000L, 10_000L)))
    }

    @Test
    fun `track restart is not redundant`() {
        assertFalse(playing(0L, 11_000L).isRepublishOf(playing(199_000L, 10_000L)))
    }

    @Test
    fun `seek is not redundant`() {
        assertFalse(playing(120_000L, 11_000L).isRepublishOf(playing(60_000L, 10_000L)))
    }

    @Test
    fun `pause, speed change and queue change are not redundant`() {
        val before = playing(60_000L, 10_000L)
        assertFalse(
            PlaybackStateSnapshot(PlaybackState.STATE_PAUSED, 61_000L, 11_000L, 1f, -1L).isRepublishOf(before),
        )
        assertFalse(playing(61_000L, 11_000L, speed = 1.5f).isRepublishOf(before))
        assertFalse(playing(61_000L, 11_000L, queueItemId = 4L).isRepublishOf(playing(60_000L, 10_000L, queueItemId = 3L)))
    }

    @Test
    fun `paused republish at the same position is redundant`() {
        val paused = PlaybackStateSnapshot(PlaybackState.STATE_PAUSED, 60_000L, 10_000L, 1f, -1L)
        assertTrue(paused.copy(updateTimeElapsedMs = 50_000L).isRepublishOf(paused))
        assertFalse(paused.copy(positionMs = 90_000L).isRepublishOf(paused))
    }
}
