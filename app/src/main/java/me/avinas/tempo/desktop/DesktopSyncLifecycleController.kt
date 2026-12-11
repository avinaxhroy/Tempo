package me.avinas.tempo.desktop

import android.content.Context
import android.util.Log
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.avinas.tempo.data.local.dao.DesktopPairingDao
import me.avinas.tempo.utils.BatteryUtils
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts the local Desktop/Browser receiver automatically on process launch when
 * an active pairing session exists and battery is not critical, so users don't
 * need to open Settings -> Sync with Desktop after a reboot or app restart.
 */
@Singleton
class DesktopSyncLifecycleController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val desktopPairingDao: DesktopPairingDao,
    private val server: Lazy<DesktopSatelliteServer>,
    private val mdnsManager: Lazy<DesktopMdnsManager>,
    private val localNetworkResolver: Lazy<LocalNetworkResolver>,
) {
    companion object {
        private const val TAG = "DesktopSyncLifecycle"
    }

    fun startIfPairedAsync(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            startIfPaired()
        }
    }

    suspend fun startIfPaired() {
        try {
            val active = desktopPairingDao.getActiveSession() ?: return
            localNetworkResolver.get().startMonitoring()
            val satelliteServer = server.get()
            if (BatteryUtils.isCriticalUnplugged(context, forceRefresh = true)) {
                satelliteServer.armBatteryRecoveryWatchdog()
                Log.i(TAG, "Active pairing present (${active.deviceName}), deferring server start until battery recovers")
                return
            }
            if (!satelliteServer.isRunning) {
                satelliteServer.start(DesktopPairingManager.SERVER_PORT)
            }
            mdnsManager.get().register(DesktopPairingManager.SERVER_PORT)
            Log.i(TAG, "Auto-started local sync receiver on port ${DesktopPairingManager.SERVER_PORT}")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to auto-start desktop sync receiver", e)
        }
    }
}
