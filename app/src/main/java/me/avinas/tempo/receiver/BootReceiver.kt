package me.avinas.tempo.receiver

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import me.avinas.tempo.data.analytics.RecoveryAction
import me.avinas.tempo.data.analytics.RevivedBy
import me.avinas.tempo.di.AnalyticsEntryPoint
import me.avinas.tempo.service.MusicTrackingService
import me.avinas.tempo.service.TrackingServiceHeartbeat
import me.avinas.tempo.worker.ServiceHealthWorker
import me.avinas.tempo.worker.SpotlightUnlockWorker

/**
 * Re-enables MusicTrackingService, requests a listener rebind, and schedules the health worker
 * after boot or app update. Ignores LOCKED_BOOT_COMPLETED to wait for credential decryption.
 */
class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "BootReceiver"

        @Volatile
        private var hasHandledBoot = false
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        Log.i(TAG, "Boot/package broadcast received: ${intent.action}")

        when (intent.action) {
            // Only handle BOOT_COMPLETED (not LOCKED_BOOT_COMPLETED) to avoid duplicate bindings
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            -> {
                handleBootCompleted(context)
            }

            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // Package replacement always runs independent of the boot dedup guard.
                ensureTrackingRestored(context, isPackageReplaced = true)
            }

            Intent.ACTION_LOCKED_BOOT_COMPLETED -> {
                // Skip LOCKED_BOOT_COMPLETED - the system will bind the NotificationListenerService
                // automatically when the user unlocks and we receive BOOT_COMPLETED
                Log.d(TAG, "Ignoring LOCKED_BOOT_COMPLETED, waiting for full BOOT_COMPLETED")
            }
        }
    }

    private fun handleBootCompleted(context: Context) {
        // Prevent handling boot multiple times (BOOT_COMPLETED can be sent multiple times)
        synchronized(BootReceiver::class.java) {
            if (hasHandledBoot) {
                Log.d(TAG, "Boot already handled, ignoring duplicate")
                return
            }
            hasHandledBoot = true
        }
        ensureTrackingRestored(context, isPackageReplaced = false)
    }

    private fun ensureTrackingRestored(context: Context, isPackageReplaced: Boolean) {
        val componentName = ComponentName(context, MusicTrackingService::class.java)

        // Check if notification listener permission is granted
        if (!isNotificationListenerEnabled(context, componentName)) {
            Log.w(TAG, "Notification listener not enabled, skipping service restore")
            return
        }

        Log.i(TAG, "Ensuring MusicTrackingService is enabled and bound (packageReplaced=$isPackageReplaced)")

        try {
            val currentState = context.packageManager.getComponentEnabledSetting(componentName)

            // Re-enable if the component was left disabled (e.g., process killed mid-toggle)
            if (currentState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                context.packageManager.setComponentEnabledSetting(
                    componentName,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP,
                )
                Log.i(TAG, "MusicTrackingService component re-enabled")
                reportRevived(context)
            } else {
                Log.d(TAG, "MusicTrackingService component already enabled (state=$currentState)")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check/enable service", e)
        }

        try {
            NotificationListenerService.requestRebind(componentName)
            TrackingServiceHeartbeat.markRebindRequested(context)
            Log.i(TAG, "Requested NotificationListenerService rebind")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to request listener rebind", e)
        }

        try {
            ServiceHealthWorker.schedule(context)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to schedule ServiceHealthWorker", e)
        }

        try {
            SpotlightUnlockWorker.scheduleDaily(context)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to schedule SpotlightUnlockWorker", e)
        }
    }

    private fun isNotificationListenerEnabled(context: Context, componentName: ComponentName): Boolean {
        val flat =
            Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners",
            ) ?: return false
        val expected = componentName.flattenToString()
        val expectedShort = componentName.flattenToShortString()
        val matchesExact = flat.split(':').any { it == expected || it == expectedShort }
        return matchesExact || flat.contains(context.packageName)
    }

    /**
     * A broadcast receiver has no injection point, so the reporter is resolved through an entry
     * point, and a failure to do so must never break the boot self-heal.
     *
     * Reporting is asynchronous — the once-a-day guard is a DataStore read — so the receiver
     * keeps itself alive with `goAsync()` rather than racing the framework, which is free to
     * kill the process the moment `onReceive` returns.
     */
    private fun reportRevived(context: Context) {
        val pending =
            runCatching { goAsync() }.getOrElse {
                Log.w(TAG, "Could not extend receiver lifetime to report boot revival", it)
                return
            }
        val appContext = context.applicationContext

        Thread {
            try {
                val reporter =
                    EntryPointAccessors
                        .fromApplication(appContext, AnalyticsEntryPoint::class.java)
                        .analyticsHealthReporter()

                runBlocking {
                    reporter.reportIfDue(
                        // The component was found disabled at boot; how long it had been that
                        // way is not knowable from here.
                        gapMillis = null,
                        by = RevivedBy.BOOT,
                        recovery = RecoveryAction.COMPONENT_REENABLE,
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to report boot revival", e)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
