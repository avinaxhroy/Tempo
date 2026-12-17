package me.avinas.tempo.ui.desktop

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FeatureFirstUsed
import me.avinas.tempo.data.analytics.TempoFeature
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.entities.DesktopPairingSession
import me.avinas.tempo.desktop.DesktopPairingCallbackClient
import me.avinas.tempo.desktop.DesktopMdnsManager
import me.avinas.tempo.desktop.DesktopPairingManager
import me.avinas.tempo.desktop.DesktopQrData
import me.avinas.tempo.desktop.DesktopSatelliteServer
import me.avinas.tempo.desktop.LocalEndpoint
import me.avinas.tempo.desktop.LocalNetworkResolver
import me.avinas.tempo.desktop.ShortPairCode
import me.avinas.tempo.desktop.TokenEncryptor
import me.avinas.tempo.utils.BatteryUtils
import javax.inject.Inject

/** Which step of the pairing lifecycle the screen is currently in. */
enum class PairingPhase {
    /** Checking Room for an existing active session (brief loading state). */
    CHECKING,
    /** No active session. Showing info card and the Scan button. */
    UNPAIRED,
    /** Camera is live and scanning for a desktop QR code. */
    SCANNING,
    /** QR detected, processing the pairing. */
    PROCESSING,
    /** A session is active; the NanoHTTPD receiver is running. */
    PAIRED
}

/**
 * Immutable UI state for [DesktopLinkScreen].
 *
 * `session` is the active [DesktopPairingSession], or null while unpaired;
 * `batteryLevel` is 0-100, or -1 when unavailable; `isBatteryCritical` means the
 * battery is at or below 20% and desktop sync is disabled.
 */
@Immutable
data class DesktopLinkUiState(
    val phase: PairingPhase = PairingPhase.CHECKING,
    val isServerRunning: Boolean = false,
    val phoneIp: String = "",
    val phonePort: Int = DesktopPairingManager.SERVER_PORT,
    val localEndpoints: List<LocalEndpoint> = emptyList(),
    val quickConnectCode: String = "",
    val shortPairCode: String = "",
    val decryptedTokenPreview: String = "",
    val connectedClientsCount: Int = 0,
    val liveBrowserNowPlaying: DesktopSatelliteServer.BrowserNowPlaying? = null,
    val session: DesktopPairingSession? = null,
    val errorMessage: String? = null,
    val desktopStats: DesktopStats? = null,
    val batteryLevel: Int = -1,
    val isBatteryCritical: Boolean = false,
    val scannerKey: Int = 0 // Used to remount scanner for retry
)

/** Aggregated stats for plays received from the desktop satellite. */
@Immutable
data class DesktopStats(
    val totalPlays: Int = 0,
    val totalListeningTimeMs: Long = 0,
    val last7DaysPlays: Int = 0,
    val last7DaysListeningTimeMs: Long = 0,
    val topArtist: String? = null,
    val topTrack: String? = null,
    val topTrackArtist: String? = null,
    val sourceBreakdown: List<ListeningEventDao.SourceCount> = emptyList()
)

@HiltViewModel
class DesktopLinkViewModel @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val pairingManager: DesktopPairingManager,
    private val server: DesktopSatelliteServer,
    private val mdnsManager: DesktopMdnsManager,
    private val localNetworkResolver: LocalNetworkResolver,
    private val listeningEventDao: ListeningEventDao,
    private val pairingCallbackClient: DesktopPairingCallbackClient,
    private val tracker: AnalyticsTracker
) : ViewModel() {

    companion object {
        private const val TAG = "DesktopLinkVM"
    }

    private val _uiState = MutableStateFlow(DesktopLinkUiState())
    val uiState: StateFlow<DesktopLinkUiState> = _uiState.asStateFlow()

    private var batteryReceiverRegistered = false
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level < 0 || scale <= 0) return
                    val pct = (level * 100) / scale
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val charging =
                        status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL
                    val isCritical = !charging && pct <= BatteryUtils.CRITICAL_BATTERY_LEVEL
                    applyBatteryUiState(pct, isCritical)
                }
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED,
                -> {
                    viewModelScope.launch { refreshBatteryStateOnce() }
                }
            }
        }
    }

    init {
        registerBatteryReceiver()

        viewModelScope.launch {
            server.isRunningFlow.collect { running ->
                _uiState.update { it.copy(isServerRunning = running) }
            }
        }

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                localNetworkResolver.startMonitoring()
            }
            localNetworkResolver.endpoints.collect { list ->
                val primary = list.firstOrNull()?.ip ?: withContext(Dispatchers.IO) {
                    pairingManager.getLocalIpAddress()
                }
                val currentSession = _uiState.value.session
                val hadQuickCode = _uiState.value.quickConnectCode.isNotBlank()
                val refreshedCode = if (currentSession != null) {
                    withContext(Dispatchers.Default) {
                        pairingManager.buildReconnectCodeV2(currentSession, endpointsOverride = list)
                    }
                } else if (hadQuickCode) {
                    withContext(Dispatchers.Default) {
                        pairingManager.buildQuickConnectCodeV3(endpointsOverride = list)
                    }
                } else {
                    ""
                }
                _uiState.update { state ->
                    state.copy(
                        localEndpoints = list,
                        phoneIp = primary,
                        shortPairCode = ShortPairCode.encode(primary).orEmpty(),
                        quickConnectCode = refreshedCode.ifBlank { state.quickConnectCode },
                    )
                }
            }
        }

        viewModelScope.launch {
            server.connectedClientCount.collect { count ->
                _uiState.update { it.copy(connectedClientsCount = count) }
            }
        }

        viewModelScope.launch {
            server.liveNowPlaying.collect { np ->
                _uiState.update { it.copy(liveBrowserNowPlaying = np) }
            }
        }

        viewModelScope.launch {
            pairingManager.pairingCompleted.collect { newSession ->
                val (decrypted, reconnectCode, fallbackIp) = withContext(Dispatchers.IO) {
                    Triple(
                        pairingManager.getDecryptedAuthToken(newSession),
                        pairingManager.buildReconnectCodeV2(newSession),
                        pairingManager.getLocalIpAddress(),
                    )
                }
                _uiState.update {
                    val effectiveIp = it.phoneIp.ifBlank { fallbackIp }
                    it.copy(
                        phase = PairingPhase.PAIRED,
                        isServerRunning = server.isRunning,
                        phoneIp = effectiveIp,
                        shortPairCode = ShortPairCode.encode(effectiveIp).orEmpty(),
                        session = newSession,
                        decryptedTokenPreview = decrypted,
                        quickConnectCode = reconnectCode,
                        errorMessage = null,
                    )
                }
                loadDesktopStats()
                tracker.track(FeatureFirstUsed(TempoFeature.DESKTOP_LINK))
            }
        }

        viewModelScope.launch {
            val existing = pairingManager.getActiveSession()
            val (endpoints, phoneIp) = withContext(Dispatchers.IO) {
                localNetworkResolver.startMonitoring()
                val eps = localNetworkResolver.refreshNow()
                val ip = eps.firstOrNull()?.ip ?: pairingManager.getLocalIpAddress()
                eps to ip
            }

            if (existing != null) {
                val (canRunServer, isRunningNow, decrypted, reconnectCode) = withContext(Dispatchers.IO) {
                    val canRun = !BatteryUtils.isCriticalUnplugged(appContext, forceRefresh = true)
                    if (canRun && !server.isRunning) {
                        server.start(DesktopPairingManager.SERVER_PORT)
                    } else if (!canRun) {
                        server.armBatteryRecoveryWatchdog()
                    }
                    if (canRun) {
                        mdnsManager.register(DesktopPairingManager.SERVER_PORT, endpointsOverride = endpoints)
                    }
                    Quad(
                        canRun,
                        server.isRunning,
                        pairingManager.getDecryptedAuthToken(existing),
                        pairingManager.buildReconnectCodeV2(existing, endpointsOverride = endpoints),
                    )
                }
                _uiState.update {
                    it.copy(
                        phase = PairingPhase.PAIRED,
                        isServerRunning = isRunningNow,
                        phoneIp = phoneIp,
                        localEndpoints = endpoints,
                        shortPairCode = ShortPairCode.encode(phoneIp).orEmpty(),
                        decryptedTokenPreview = decrypted,
                        quickConnectCode = reconnectCode,
                        session = existing,
                        errorMessage = if (!canRunServer)
                            "Desktop sync is paused while battery is 20% or below and unplugged."
                        else null
                    )
                }
                loadDesktopStats()
            } else {
                val (canRunServer, isRunningNow) = withContext(Dispatchers.IO) {
                    val canRun = !BatteryUtils.isCriticalUnplugged(appContext, forceRefresh = true)
                    if (canRun && !server.isRunning) {
                        server.start(DesktopPairingManager.SERVER_PORT)
                    } else if (!canRun) {
                        server.armBatteryRecoveryWatchdog()
                    }
                    if (canRun) {
                        mdnsManager.register(DesktopPairingManager.SERVER_PORT, endpointsOverride = endpoints)
                    }
                    canRun to server.isRunning
                }
                _uiState.update {
                    it.copy(
                        phase = PairingPhase.UNPAIRED,
                        isServerRunning = isRunningNow,
                        phoneIp = phoneIp,
                        localEndpoints = endpoints,
                        shortPairCode = ShortPairCode.encode(phoneIp).orEmpty(),
                        errorMessage = if (!canRunServer)
                            "Desktop sync is paused while battery is 20% or below and unplugged."
                        else null,
                    )
                }
            }
        }
    }


    fun startScanning() {
        _uiState.update { it.copy(phase = PairingPhase.SCANNING, errorMessage = null, scannerKey = it.scannerKey + 1) }
    }

    fun cancelScanning() {
        _uiState.update { it.copy(phase = PairingPhase.UNPAIRED, scannerKey = it.scannerKey + 1) }
    }

    /**
     * Called by [QrScannerView] with a decoded QR payload.
     *
     * An invalid Tempo Desktop code shows an error and keeps the scanner running
     * so the user can try again.
     */
    fun onQrScanned(rawText: String) {
        val currentPhase = _uiState.value.phase
        if (currentPhase == PairingPhase.PROCESSING || currentPhase == PairingPhase.PAIRED) {
            return
        }
        viewModelScope.launch {
            Log.d(TAG, "QR scanned: $rawText")
            
            val qrData = pairingManager.parseDesktopQrPayload(rawText)
            if (qrData == null) {
                Log.w(TAG, "Invalid QR payload: $rawText")
                _uiState.update {
                    it.copy(
                        phase = PairingPhase.SCANNING,
                        errorMessage = "That QR code is not valid. Scan the QR code shown in the Tempo Stats browser extension.",
                        scannerKey = it.scannerKey + 1 // Remount scanner for retry
                    )
                }
                return@launch
            }
            
            Log.d(TAG, "QR parsed successfully: version=${qrData.version}, token=${qrData.token?.take(8)}..., ip=${qrData.ip}, port=${qrData.port}")
            completePairing(qrData)
        }
    }

    fun connectManually(ip: String, port: String, token: String) {
        val portInt = port.trim().toIntOrNull()
        if (ip.isBlank() || portInt == null || portInt <= 0 || token.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter a valid IP address, port, and token.") }
            return
        }
        viewModelScope.launch {
            completePairing(
                DesktopQrData(
                    token = token.trim(),
                    ip = ip.trim(),
                    port = portInt
                )
            )
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    fun prepareQuickConnectCode(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val isCriticalUnplugged = withContext(Dispatchers.IO) {
                BatteryUtils.isCriticalUnplugged(appContext, forceRefresh = true)
            }
            if (isCriticalUnplugged) {
                _uiState.update {
                    it.copy(errorMessage = "Desktop sync is unavailable while battery is 20% or below and unplugged. Plug in or charge your phone.")
                }
                return@launch
            }

            val currentSession = _uiState.value.session
            if (currentSession != null) {
                val (endpoints, running, code) = withContext(Dispatchers.IO) {
                    localNetworkResolver.startMonitoring()
                    val eps = localNetworkResolver.refreshNow()
                    if (!server.isRunning) {
                        server.start(DesktopPairingManager.SERVER_PORT)
                        mdnsManager.register(DesktopPairingManager.SERVER_PORT, endpointsOverride = eps)
                    }
                    Triple(
                        eps,
                        server.isRunning,
                        pairingManager.buildReconnectCodeV2(currentSession, endpointsOverride = eps),
                    )
                }
                _uiState.update {
                    it.copy(
                        isServerRunning = running,
                        localEndpoints = endpoints,
                        phoneIp = endpoints.firstOrNull()?.ip ?: it.phoneIp,
                        quickConnectCode = code,
                        errorMessage = null,
                    )
                }
                onReady(code)
                return@launch
            }

            val (endpoints, running, code) = withContext(Dispatchers.IO) {
                localNetworkResolver.startMonitoring()
                val eps = localNetworkResolver.refreshNow()
                if (!server.isRunning) {
                    server.start(DesktopPairingManager.SERVER_PORT)
                }
                mdnsManager.register(DesktopPairingManager.SERVER_PORT, endpointsOverride = eps)
                Triple(
                    eps,
                    server.isRunning,
                    pairingManager.buildQuickConnectCodeV3(forceNewKey = false, endpointsOverride = eps),
                )
            }
            _uiState.update {
                it.copy(
                    isServerRunning = running,
                    localEndpoints = endpoints,
                    phoneIp = endpoints.firstOrNull()?.ip ?: it.phoneIp,
                    quickConnectCode = code,
                    errorMessage = null,
                )
            }
            onReady(code)
        }
    }

    fun unpair() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { server.notifyPairingInvalidated() }
                mdnsManager.unregister()
                server.stop(keepRecoveryMonitoring = false)
                localNetworkResolver.stopMonitoring()
                pairingManager.deactivate()
            }
            _uiState.update {
                it.copy(
                    phase = PairingPhase.UNPAIRED,
                    isServerRunning = false,
                    session = null,
                    quickConnectCode = "",
                    shortPairCode = "",
                    decryptedTokenPreview = "",
                    connectedClientsCount = 0,
                    liveBrowserNowPlaying = null,
                    errorMessage = null
                )
            }
        }
    }

    // Internal

    private suspend fun completePairing(qrData: DesktopQrData) {
        completePairingInternal(qrData)
        // Only a genuinely completed pairing counts as having used desktop sync; a failed QR
        // scan or a refused desktop callback must not.
        if (_uiState.value.phase == PairingPhase.PAIRED) {
            tracker.track(FeatureFirstUsed(TempoFeature.DESKTOP_LINK))
        }
    }

    private suspend fun completePairingInternal(qrData: DesktopQrData) {
        // So the user sees an attempt is in flight while the callback runs.
        _uiState.update { it.copy(phase = PairingPhase.PROCESSING, errorMessage = null) }

        try {
            val isCritical = withContext(Dispatchers.IO) {
                BatteryUtils.isCriticalUnplugged(appContext, forceRefresh = true)
            }
            if (isCritical) {
                _uiState.update {
                    it.copy(
                        phase = PairingPhase.SCANNING,
                        errorMessage = "Desktop sync is unavailable while battery is 20% or below and unplugged. Plug in or charge your phone."
                    )
                }
                return
            }

            Log.d(TAG, "Starting pairing process...")
            val (session, phoneIp, decrypted, reconnectCode, endpoints) = withContext(Dispatchers.IO) {
                val createdSession = pairingManager.completePairingFromDesktopQr(qrData)
                Log.d(TAG, "Session created, starting server...")

                val eps = localNetworkResolver.refreshNow()
                if (!server.isRunning) {
                    server.start(DesktopPairingManager.SERVER_PORT)
                }
                mdnsManager.register(DesktopPairingManager.SERVER_PORT, endpointsOverride = eps)
                val resolvedIp = eps.firstOrNull()?.ip ?: pairingManager.getLocalIpAddress()

                if (qrData.ip != null && qrData.port != null) {
                    Log.d(TAG, "Attempting desktop callback...")
                    val authToken = TokenEncryptor.decrypt(createdSession.authToken) ?: createdSession.authToken
                    val callbackSuccess = pairingCallbackClient.confirmDesktopPairing(
                        qrData = qrData,
                        phoneIp = resolvedIp,
                        phonePort = DesktopPairingManager.SERVER_PORT,
                        authToken = authToken
                    )
                    if (!callbackSuccess) {
                        Log.w(TAG, "Desktop pairing callback failed — desktop may not have confirmed this session")
                    } else {
                        Log.d(TAG, "Desktop callback successful")
                    }
                } else {
                    Log.d(TAG, "No desktop IP/port in QR, skipping callback (browser extension pairing)")
                }

                val dec = TokenEncryptor.decrypt(createdSession.authToken) ?: createdSession.authToken
                val rc = pairingManager.buildReconnectCodeV2(createdSession, endpointsOverride = eps)
                PairingPrepareResult(createdSession, resolvedIp, dec, rc, eps)
            }

            _uiState.update {
                it.copy(
                    phase = PairingPhase.PAIRED,
                    isServerRunning = server.isRunning,
                    phoneIp = phoneIp,
                    localEndpoints = endpoints,
                    shortPairCode = ShortPairCode.encode(phoneIp).orEmpty(),
                    session = session,
                    decryptedTokenPreview = decrypted,
                    quickConnectCode = reconnectCode,
                    errorMessage = if (!server.isRunning)
                        "Connected, but the sync receiver could not start. Go back and open this screen again."
                    else null
                )
            }
            Log.d(TAG, "Pairing complete!")
        } catch (e: Exception) {
            Log.e(TAG, "Pairing failed", e)
            _uiState.update {
                it.copy(
                    phase = PairingPhase.SCANNING,
                    errorMessage = "Could not connect: ${e.localizedMessage}",
                    scannerKey = it.scannerKey + 1 // Remount scanner for retry
                )
            }
        }
    }

    private data class PairingPrepareResult(
        val session: DesktopPairingSession,
        val phoneIp: String,
        val decrypted: String,
        val reconnectCode: String,
        val endpoints: List<LocalEndpoint>,
    )

    private fun loadDesktopStats() {
        viewModelScope.launch {
            try {
                val totalPlays = listeningEventDao.getDesktopPlayCount()
                val totalTime = listeningEventDao.getDesktopListeningTimeMs()
                val now = System.currentTimeMillis()
                val sevenDaysAgo = now - 7 * 24 * 60 * 60 * 1000L
                val last7Days = listeningEventDao.getDesktopPlayCountInRange(sevenDaysAgo, now)
                val last7DaysTime = listeningEventDao.getDesktopListeningTimeMsInRange(sevenDaysAgo, now)
                val topArtist = listeningEventDao.getDesktopTopArtist()
                val topTrack = listeningEventDao.getDesktopTopTrack()
                val sourceBreakdown = listeningEventDao.getDesktopSourceBreakdown()

                _uiState.update {
                    it.copy(
                        desktopStats = DesktopStats(
                            totalPlays = totalPlays,
                            totalListeningTimeMs = totalTime,
                            last7DaysPlays = last7Days,
                            last7DaysListeningTimeMs = last7DaysTime,
                            topArtist = topArtist?.artist,
                            topTrack = topTrack?.title,
                            topTrackArtist = topTrack?.artist,
                            sourceBreakdown = sourceBreakdown
                        )
                    )
                }
            } catch (_: Exception) {
                // Stats are non-critical — show paired UI even if stats fail to load
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (batteryReceiverRegistered) {
            try {
                appContext.unregisterReceiver(batteryReceiver)
            } catch (_: Exception) { /* ignore */ }
            batteryReceiverRegistered = false
        }
        // Only stop unpaired Quick Connect server/mDNS/network monitoring on exit;
        // paired sessions keep running so the browser/desktop can push plays in background.
        if (_uiState.value.session == null) {
            CoroutineScope(Dispatchers.IO).launch {
                if (pairingManager.getActiveSession() == null) {
                    mdnsManager.unregister()
                    server.stop(keepRecoveryMonitoring = false)
                    localNetworkResolver.stopMonitoring()
                }
            }
        }
    }

    // Battery Monitoring (event-driven via BroadcastReceiver; zero polling loop)

    private fun registerBatteryReceiver() {
        if (batteryReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appContext.registerReceiver(batteryReceiver, filter)
            }
            batteryReceiverRegistered = true
            if (sticky != null) {
                batteryReceiver.onReceive(appContext, sticky)
            } else {
                viewModelScope.launch { refreshBatteryStateOnce() }
            }
        } catch (_: Exception) {
            viewModelScope.launch { refreshBatteryStateOnce() }
        }
    }

    private suspend fun refreshBatteryStateOnce() {
        try {
            val (isCritical, batteryLevel) = withContext(Dispatchers.IO) {
                val crit = BatteryUtils.isCriticalUnplugged(appContext, forceRefresh = true)
                val lvl = BatteryUtils.getBatteryLevel(appContext)
                crit to lvl
            }
            applyBatteryUiState(batteryLevel, isCritical)
        } catch (_: Exception) {
            // Silently ignore battery check errors
        }
    }

    private fun applyBatteryUiState(batteryLevel: Int, isCritical: Boolean) {
        _uiState.update {
            it.copy(
                batteryLevel = batteryLevel,
                isBatteryCritical = isCritical,
                isServerRunning = server.isRunning,
                errorMessage = if (isCritical && it.phase == PairingPhase.PAIRED) {
                    "Desktop sync is paused while battery is 20% or below and unplugged."
                } else if (!isCritical && it.errorMessage?.contains("battery", ignoreCase = true) == true) {
                    null
                } else {
                    it.errorMessage
                },
            )
        }
    }
}
