package me.avinas.tempo.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingServiceHeartbeatTest {

    @Test
    fun `shouldForceRestartAfterRebind escalates when listener stays disconnected even if heartbeat ticks`() {
        val rebindAt = 1_000_000L
        val checkAt = rebindAt + TrackingServiceHeartbeat.FORCE_RESTART_AFTER_REBIND_MS + 1_000L

        val snapshot = TrackingServiceHeartbeat.Snapshot(
            listenerConnected = false,
            lastServiceCreatedAt = 500_000L,
            // Service heartbeat ticked AFTER rebind was requested, while listener remained disconnected!
            lastServiceAliveAt = checkAt - 5_000L,
            lastListenerConnectedAt = 500_000L,
            lastListenerDisconnectedAt = rebindAt - 60_000L,
            lastNotificationCallbackAt = 0L,
            lastMediaSessionCallbackAt = 0L,
            lastRebindRequestedAt = rebindAt,
        )

        assertTrue(snapshot.shouldForceRestartAfterRebind(checkAt))
    }

    @Test
    fun `shouldForceRestartAfterRebind does not escalate once listener reconnects after rebind`() {
        val rebindAt = 1_000_000L
        val checkAt = rebindAt + TrackingServiceHeartbeat.FORCE_RESTART_AFTER_REBIND_MS + 1_000L

        val snapshot = TrackingServiceHeartbeat.Snapshot(
            listenerConnected = true,
            lastServiceCreatedAt = 500_000L,
            lastServiceAliveAt = rebindAt + 5_000L,
            lastListenerConnectedAt = rebindAt + 2_000L,
            lastListenerDisconnectedAt = rebindAt - 60_000L,
            lastNotificationCallbackAt = 0L,
            lastMediaSessionCallbackAt = 0L,
            lastRebindRequestedAt = rebindAt,
        )

        assertFalse(snapshot.shouldForceRestartAfterRebind(checkAt))
    }

    @Test
    fun `shouldRequestRebindInProcess detects OEM kill immediately even while disk heartbeat looks fresh`() {
        val now = 2_000_000L
        val snapshot = TrackingServiceHeartbeat.Snapshot(
            listenerConnected = true,
            lastServiceCreatedAt = now - 120_000L,
            lastServiceAliveAt = now - 60_000L, // Fresh on disk (< 30 min)
            lastListenerConnectedAt = now - 120_000L,
            lastListenerDisconnectedAt = 0L,
            lastNotificationCallbackAt = 0L,
            lastMediaSessionCallbackAt = 0L,
            lastRebindRequestedAt = 0L,
        )

        // Fresh process spawned after SIGKILL: in-process service/listener flags are false.
        assertTrue(
            snapshot.shouldRequestRebindInProcess(
                now = now,
                inProcessListenerConnected = false,
                inProcessServiceRunning = false,
                processUptimeMs = 4_000L,
            ),
        )
    }

    @Test
    fun `shouldRequestRebindInProcess returns false when listener is live in process`() {
        val now = 2_000_000L
        val snapshot = TrackingServiceHeartbeat.Snapshot(
            listenerConnected = false,
            lastServiceCreatedAt = 0L,
            lastServiceAliveAt = 0L,
            lastListenerConnectedAt = 0L,
            lastListenerDisconnectedAt = 0L,
            lastNotificationCallbackAt = 0L,
            lastMediaSessionCallbackAt = 0L,
            lastRebindRequestedAt = 0L,
        )

        assertFalse(
            snapshot.shouldRequestRebindInProcess(
                now = now,
                inProcessListenerConnected = true,
                inProcessServiceRunning = true,
                processUptimeMs = 20_000L,
            ),
        )
    }

    @Test
    fun `canAttemptForceRestart enforces cooldown and resets once elapsed`() {
        val restartAt = 1_000_000L
        val snapshot = TrackingServiceHeartbeat.Snapshot(
            listenerConnected = false,
            lastServiceCreatedAt = 500_000L,
            lastServiceAliveAt = 500_000L,
            lastListenerConnectedAt = 500_000L,
            lastListenerDisconnectedAt = 900_000L,
            lastNotificationCallbackAt = 0L,
            lastMediaSessionCallbackAt = 0L,
            lastRebindRequestedAt = restartAt,
            lastForceRestartAt = restartAt,
        )

        assertFalse(snapshot.canAttemptForceRestart(now = restartAt + 60_000L))
        assertTrue(
            snapshot.canAttemptForceRestart(
                now = restartAt + TrackingServiceHeartbeat.FORCE_RESTART_COOLDOWN_MS,
            ),
        )
    }
}
