package me.avinas.tempo.service

import android.content.Context

/**
 * Lightweight process-independent heartbeat for the notification listener.
 *
 * WorkManager cannot ask a NotificationListenerService instance whether it is
 * bound. Persisting these timestamps lets the health worker distinguish
 * "permission is enabled" from "the listener is actually alive".
 */
object TrackingServiceHeartbeat {
    private const val PREFS_NAME = "tempo_tracking_service_heartbeat"

    private const val KEY_LISTENER_CONNECTED = "listener_connected"
    private const val KEY_LAST_SERVICE_CREATED_AT = "last_service_created_at"
    private const val KEY_LAST_SERVICE_ALIVE_AT = "last_service_alive_at"
    private const val KEY_LAST_LISTENER_CONNECTED_AT = "last_listener_connected_at"
    private const val KEY_LAST_LISTENER_DISCONNECTED_AT = "last_listener_disconnected_at"
    private const val KEY_LAST_NOTIFICATION_CALLBACK_AT = "last_notification_callback_at"
    private const val KEY_LAST_MEDIA_SESSION_CALLBACK_AT = "last_media_session_callback_at"
    private const val KEY_LAST_REBIND_REQUESTED_AT = "last_rebind_requested_at"
    private const val KEY_LAST_FORCE_RESTART_AT = "last_force_restart_at"

    const val HEARTBEAT_INTERVAL_MS = 5 * 60 * 1000L
    const val IDLE_HEARTBEAT_INTERVAL_MS = 15 * 60 * 1000L
    const val HEARTBEAT_STALE_MS = 30 * 60 * 1000L
    const val DISCONNECTED_GRACE_MS = 60 * 1000L
    const val FORCE_RESTART_AFTER_REBIND_MS = 10 * 60 * 1000L
    const val IN_PROCESS_BIND_GRACE_MS = 10_000L
    const val FORCE_RESTART_COOLDOWN_MS = 60 * 60 * 1000L
    const val FORCE_RESTART_ON_OPEN_COOLDOWN_MS = 5 * 60 * 1000L

    val processStartedAtMs: Long = System.currentTimeMillis()

    @Volatile
    var isServiceRunningInProcess: Boolean = false
        private set

    @Volatile
    var isListenerConnectedInProcess: Boolean = false
        private set

    /**
     * Media/notification callbacks fire dozens of times per track. Readers only sample these
     * timestamps once per [HEARTBEAT_INTERVAL_MS] and treat them as stale only after
     * [HEARTBEAT_STALE_MS] (30 min), so one write a minute is indistinguishable to them while
     * saving a SharedPreferences file rewrite on every callback (players that republish their
     * state every second used to cause one every 5 s).
     */
    private const val CALLBACK_WRITE_INTERVAL_MS = 60_000L

    @Volatile
    private var lastNotificationCallbackWriteAt = 0L

    @Volatile
    private var lastMediaSessionCallbackWriteAt = 0L

    private fun shouldWriteNotificationCallback(now: Long): Boolean = synchronized(this) {
        val last = lastNotificationCallbackWriteAt
        if (last != 0L && now - last < CALLBACK_WRITE_INTERVAL_MS) {
            false
        } else {
            lastNotificationCallbackWriteAt = now
            true
        }
    }

    private fun shouldWriteMediaSessionCallback(now: Long): Boolean = synchronized(this) {
        val last = lastMediaSessionCallbackWriteAt
        if (last != 0L && now - last < CALLBACK_WRITE_INTERVAL_MS) {
            false
        } else {
            lastMediaSessionCallbackWriteAt = now
            true
        }
    }

    fun markServiceCreated(context: Context, now: Long = System.currentTimeMillis()) {
        isServiceRunningInProcess = true
        prefs(context).edit()
            .putLong(KEY_LAST_SERVICE_CREATED_AT, now)
            .putLong(KEY_LAST_SERVICE_ALIVE_AT, now)
            .apply()
    }

    fun markServiceAlive(context: Context, now: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putLong(KEY_LAST_SERVICE_ALIVE_AT, now)
            .apply()
    }

    fun markListenerConnected(context: Context, now: Long = System.currentTimeMillis()) {
        isServiceRunningInProcess = true
        isListenerConnectedInProcess = true
        prefs(context).edit()
            .putBoolean(KEY_LISTENER_CONNECTED, true)
            .putLong(KEY_LAST_LISTENER_CONNECTED_AT, now)
            .putLong(KEY_LAST_SERVICE_ALIVE_AT, now)
            .apply()
    }

    fun markListenerDisconnected(context: Context, now: Long = System.currentTimeMillis()) {
        isListenerConnectedInProcess = false
        prefs(context).edit()
            .putBoolean(KEY_LISTENER_CONNECTED, false)
            .putLong(KEY_LAST_LISTENER_DISCONNECTED_AT, now)
            .putLong(KEY_LAST_SERVICE_ALIVE_AT, now)
            .apply()
    }

    fun markServiceDestroyed(context: Context, now: Long = System.currentTimeMillis()) {
        isServiceRunningInProcess = false
        isListenerConnectedInProcess = false
        markListenerDisconnected(context, now)
    }

    fun markNotificationCallback(context: Context, now: Long = System.currentTimeMillis()) {
        if (!shouldWriteNotificationCallback(now)) return
        prefs(context).edit()
            .putLong(KEY_LAST_NOTIFICATION_CALLBACK_AT, now)
            .putLong(KEY_LAST_SERVICE_ALIVE_AT, now)
            .apply()
    }

    fun markMediaSessionCallback(context: Context, now: Long = System.currentTimeMillis()) {
        if (!shouldWriteMediaSessionCallback(now)) return
        prefs(context).edit()
            .putLong(KEY_LAST_MEDIA_SESSION_CALLBACK_AT, now)
            .putLong(KEY_LAST_SERVICE_ALIVE_AT, now)
            .apply()
    }

    fun markRebindRequested(context: Context, now: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putLong(KEY_LAST_REBIND_REQUESTED_AT, now)
            .apply()
    }

    fun markForceRestartRequested(context: Context, now: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putLong(KEY_LAST_FORCE_RESTART_AT, now)
            .putLong(KEY_LAST_REBIND_REQUESTED_AT, now)
            .apply()
    }

    fun snapshot(context: Context): Snapshot {
        val prefs = prefs(context)
        return Snapshot(
            listenerConnected = prefs.getBoolean(KEY_LISTENER_CONNECTED, false),
            lastServiceCreatedAt = prefs.getLong(KEY_LAST_SERVICE_CREATED_AT, 0L),
            lastServiceAliveAt = prefs.getLong(KEY_LAST_SERVICE_ALIVE_AT, 0L),
            lastListenerConnectedAt = prefs.getLong(KEY_LAST_LISTENER_CONNECTED_AT, 0L),
            lastListenerDisconnectedAt = prefs.getLong(KEY_LAST_LISTENER_DISCONNECTED_AT, 0L),
            lastNotificationCallbackAt = prefs.getLong(KEY_LAST_NOTIFICATION_CALLBACK_AT, 0L),
            lastMediaSessionCallbackAt = prefs.getLong(KEY_LAST_MEDIA_SESSION_CALLBACK_AT, 0L),
            lastRebindRequestedAt = prefs.getLong(KEY_LAST_REBIND_REQUESTED_AT, 0L),
            lastForceRestartAt = prefs.getLong(KEY_LAST_FORCE_RESTART_AT, 0L)
        )
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class Snapshot(
        val listenerConnected: Boolean,
        val lastServiceCreatedAt: Long,
        val lastServiceAliveAt: Long,
        val lastListenerConnectedAt: Long,
        val lastListenerDisconnectedAt: Long,
        val lastNotificationCallbackAt: Long,
        val lastMediaSessionCallbackAt: Long,
        val lastRebindRequestedAt: Long,
        val lastForceRestartAt: Long = 0L
    ) {
        fun hasEverStarted(): Boolean = lastServiceCreatedAt > 0L || lastServiceAliveAt > 0L

        fun shouldRequestRebind(now: Long = System.currentTimeMillis()): Boolean {
            if (!hasEverStarted()) return true

            val aliveIsFresh = lastServiceAliveAt > 0L && now - lastServiceAliveAt <= HEARTBEAT_STALE_MS
            val lastDisconnectWins = lastListenerDisconnectedAt > lastListenerConnectedAt
            val disconnectedTooLong = lastDisconnectWins &&
                now - lastListenerDisconnectedAt > DISCONNECTED_GRACE_MS

            if (disconnectedTooLong) return true
            if (!listenerConnected && now - lastServiceCreatedAt > DISCONNECTED_GRACE_MS) return true

            return !aliveIsFresh
        }

        fun shouldRequestRebindInProcess(
            now: Long = System.currentTimeMillis(),
            inProcessListenerConnected: Boolean = isListenerConnectedInProcess,
            inProcessServiceRunning: Boolean = isServiceRunningInProcess,
            processUptimeMs: Long = now - processStartedAtMs
        ): Boolean {
            if (inProcessListenerConnected) return false
            if (shouldRequestRebind(now)) return true
            if (!inProcessServiceRunning && hasEverStarted() && processUptimeMs >= 3_000L) return true
            if (processUptimeMs >= IN_PROCESS_BIND_GRACE_MS) return true
            return false
        }

        fun shouldForceRestartAfterRebind(now: Long = System.currentTimeMillis()): Boolean {
            if (lastRebindRequestedAt <= 0L) return false
            if (now - lastRebindRequestedAt < FORCE_RESTART_AFTER_REBIND_MS) return false
            val rebindRecovered = listenerConnected &&
                lastListenerConnectedAt >= lastRebindRequestedAt &&
                lastServiceAliveAt >= lastRebindRequestedAt
            return !rebindRecovered
        }

        fun canAttemptForceRestart(
            now: Long = System.currentTimeMillis(),
            cooldownMs: Long = FORCE_RESTART_COOLDOWN_MS
        ): Boolean = lastForceRestartAt <= 0L || (now - lastForceRestartAt) >= cooldownMs
    }
}
