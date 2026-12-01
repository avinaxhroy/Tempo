package me.avinas.tempo.utils

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log

/**
 * Battery level and charging checks, used by Desktop Sync. The cached level is refreshed at
 * most once per [BATTERY_CHECK_INTERVAL_MS].
 */
object BatteryUtils {
    private const val TAG = "BatteryUtils"
    
    // Battery level thresholds
    const val CRITICAL_BATTERY_LEVEL = 20 // Don't sync when battery <= 20%
    const val LOW_BATTERY_LEVEL = 30      // Warn when battery <= 30%
    
    @Volatile
    private var lastBatteryCheckTime = 0L
    @Volatile
    private var cachedBatteryLevel = 100
    @Volatile
    private var cachedIsCharging = false
    private const val BATTERY_CHECK_INTERVAL_MS = 2 * 60 * 1000L // 2 minutes
    
    /**
     * Current battery level as a percentage (0-100), or 100 when it cannot be read. Cached for
     * 2 minutes unless `forceRefresh` is set. Also refreshes [cachedIsCharging] in the same pass.
     */
    fun getBatteryLevel(context: Context, forceRefresh: Boolean = false): Int {
        val now = System.currentTimeMillis()
        if (forceRefresh || now - lastBatteryCheckTime > BATTERY_CHECK_INTERVAL_MS) {
            try {
                val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val propLevel = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val resolvedLevel: Int
                val isChargingNow: Boolean
                if (batteryManager != null && propLevel != null && propLevel in 1..100) {
                    resolvedLevel = propLevel
                    isChargingNow = batteryManager.isCharging
                } else {
                    val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                    resolvedLevel = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else 100
                    val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                    isChargingNow =
                        status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL ||
                        (batteryManager?.isCharging == true)
                }
                cachedIsCharging = isChargingNow
                cachedBatteryLevel = resolvedLevel
                lastBatteryCheckTime = now
                Log.d(TAG, "Battery level: $cachedBatteryLevel% (charging=$cachedIsCharging)")
            } catch (e: Exception) {
                Log.e(TAG, "Error checking battery level", e)
                cachedBatteryLevel = 100 // Assume full battery if unable to check
                cachedIsCharging = false
            }
        }
        return cachedBatteryLevel
    }
    
    /** True at or below [CRITICAL_BATTERY_LEVEL]: Desktop Sync must not run at that level. */
    fun isCriticalBattery(context: Context, forceRefresh: Boolean = false): Boolean {
        return getBatteryLevel(context, forceRefresh) <= CRITICAL_BATTERY_LEVEL
    }

    /** True when battery is critical AND the device is unplugged (not charging). */
    fun isCriticalUnplugged(context: Context, forceRefresh: Boolean = false): Boolean {
        return isCriticalBattery(context, forceRefresh) && !isCharging(context, forceRefresh)
    }
    
    /** True at or below [LOW_BATTERY_LEVEL]; used for warnings and to throttle battery-heavy work. */
    fun isLowBattery(context: Context, forceRefresh: Boolean = false): Boolean {
        return getBatteryLevel(context, forceRefresh) <= LOW_BATTERY_LEVEL
    }
    
    fun isHealthyBattery(context: Context, forceRefresh: Boolean = false): Boolean {
        return getBatteryLevel(context, forceRefresh) > LOW_BATTERY_LEVEL
    }
    
    /** True while charging from any source (AC, USB or wireless). */
    fun isCharging(context: Context, forceRefresh: Boolean = false): Boolean {
        getBatteryLevel(context, forceRefresh)
        return cachedIsCharging
    }
    
    /**
     * Force refresh battery cache (for testing or immediate updates).
     */
    fun invalidateCache() {
        lastBatteryCheckTime = 0
    }
}
