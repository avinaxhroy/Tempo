package me.avinas.tempo.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import me.avinas.tempo.service.MusicTrackingService
import me.avinas.tempo.utils.BatteryUtils

/**
 * Listens for battery state changes and notifies [MusicTrackingService] to resume tracking when
 * battery recovers above the low-battery threshold. Handles both [Intent.ACTION_BATTERY_OKAY] and
 * [Intent.ACTION_BATTERY_CHANGED], acting only on upward threshold crossings so a fine-grained
 * level update cannot cause constant wake-ups.
 *
 * Registered dynamically inside [MusicTrackingService], so it is only active while the service
 * runs and needs no manifest entry.
 *
 * [Intent.ACTION_BATTERY_CHANGED] is sticky: [Context.registerReceiver] delivers it *immediately*
 * with the last known status, even when the level has not changed. Without a guard that fires a
 * spurious "battery recovered" dispatch on every service start, so the [markReady] call (made by
 * [MusicTrackingService] right after registration) signals that the initial delivery has been
 * absorbed and later deliveries are genuine level changes.
 */
class BatteryStateReceiver(
    private val onBatteryRecovered: (() -> Unit)? = null,
    private val onBatteryCritical: (() -> Unit)? = null,
) : BroadcastReceiver() {

    companion object {
        private const val TAG = "BatteryStateReceiver"
    }

    /**
     * Tracks whether the last seen level was at or below [BatteryUtils.CRITICAL_BATTERY_LEVEL].
     * Starts `null` so the initial sticky [Intent.ACTION_BATTERY_CHANGED] delivery on
     * registration seeds the baseline without triggering a spurious recovery.
     */
    @Volatile
    private var lastKnownCritical: Boolean? = null

    @Deprecated("No-op: sticky baseline is absorbed automatically on first delivery.")
    fun markReady() {
        // Retained only if external callers still invoke it; baseline is tracked via lastKnownCritical.
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BATTERY_OKAY -> {
                Log.i(TAG, "ACTION_BATTERY_OKAY received — instructing service to resume tracking scan")
                lastKnownCritical = false
                BatteryUtils.invalidateCache()
                dispatchRecovery(context)
            }
            Intent.ACTION_POWER_CONNECTED -> {
                Log.i(TAG, "ACTION_POWER_CONNECTED received — resuming tracking if paused")
                val previous = lastKnownCritical
                lastKnownCritical = false
                BatteryUtils.invalidateCache()
                if (previous != false) {
                    dispatchRecovery(context)
                }
            }
            Intent.ACTION_POWER_DISCONNECTED -> {
                BatteryUtils.invalidateCache()
                val isNowCritical = BatteryUtils.isCriticalUnplugged(context, forceRefresh = true)
                val previous = lastKnownCritical
                lastKnownCritical = isNowCritical
                if (isNowCritical && previous != true) {
                    Log.i(TAG, "Power disconnected at critical battery — pausing tracking")
                    onBatteryCritical?.invoke()
                } else if (!isNowCritical && previous == true) {
                    dispatchRecovery(context)
                }
            }
            Intent.ACTION_BATTERY_LOW -> {
                BatteryUtils.invalidateCache()
                val isNowCritical = BatteryUtils.isCriticalUnplugged(context, forceRefresh = true)
                val previous = lastKnownCritical
                lastKnownCritical = isNowCritical
                if (isNowCritical && previous != true) {
                    Log.i(TAG, "ACTION_BATTERY_LOW received while unplugged — pausing tracking")
                    onBatteryCritical?.invoke()
                }
            }
            Intent.ACTION_BATTERY_CHANGED -> {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level < 0 || scale <= 0) return

                val pct = level * 100 / scale
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val isCharging =
                    status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val isNowCritical = (pct <= BatteryUtils.CRITICAL_BATTERY_LEVEL) && !isCharging
                val previous = lastKnownCritical
                lastKnownCritical = isNowCritical

                if (previous == null) {
                    Log.d(TAG, "Absorbed initial sticky ACTION_BATTERY_CHANGED ($pct%, charging=$isCharging, critical=$isNowCritical)")
                    return
                }

                if (previous && !isNowCritical) {
                    BatteryUtils.invalidateCache()
                    Log.i(TAG, "Battery recovered ($pct%, charging=$isCharging) — instructing service to resume tracking scan")
                    dispatchRecovery(context)
                } else if (!previous && isNowCritical) {
                    // Invalidate cache immediately so low-battery pause takes effect without waiting for TTL.
                    BatteryUtils.invalidateCache()
                    Log.i(TAG, "Battery dropped to critical unplugged ($pct%) — invalidated battery cache")
                    onBatteryCritical?.invoke()
                }
            }
        }
    }

    private fun dispatchRecovery(context: Context) {
        if (onBatteryRecovered != null) {
            onBatteryRecovered.invoke()
        } else {
            notifyService(context, MusicTrackingService.ACTION_BATTERY_RECOVERED)
        }
    }

    /**
     * The service is already running in the foreground, so this delivers the action intent rather
     * than starting anything from the background.
     */
    private fun notifyService(context: Context, action: String) {
        val intent = Intent(context, MusicTrackingService::class.java).apply {
            this.action = action
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (e: Exception) {
            // Service may not be running; that's fine — it will check battery on next wake
            Log.w(TAG, "Could not deliver $action to MusicTrackingService: ${e.message}")
        }
    }
}
