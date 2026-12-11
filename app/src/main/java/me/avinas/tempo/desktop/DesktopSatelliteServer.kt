package me.avinas.tempo.desktop

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.util.Base64
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.options
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.readAvailable
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.avinas.tempo.utils.BatteryUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

@Singleton
class DesktopSatelliteServer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val pairingManager: DesktopPairingManager,
    private val ingestionService: DesktopPlayIngestionService,
    private val mdnsManager: DesktopMdnsManager,
    private val localNetworkResolver: LocalNetworkResolver,
) {
    data class BrowserNowPlaying(
        val title: String,
        val artist: String,
        val album: String,
        val sourceApp: String,
        val isPlaying: Boolean,
        val updatedAtMs: Long,
    )

    private data class WsClientSession(
        val id: String,
        val session: DefaultWebSocketServerSession,
        @Volatile var token: String,
    )

    companion object {
        private const val TAG = "DesktopSatelliteServer"
        private const val MAX_BODY_BYTES = 512 * 1024
        private const val MAX_DECOMPRESSED_BODY_BYTES = 2 * 1024 * 1024
        private const val MAX_WS_CLIENTS = 8
        private const val SIGNATURE_HEADER = "x-tempo-signature"
        private const val AUTHORIZATION_HEADER = "authorization"
        private const val BEARER_PREFIX = "Bearer "
        private const val HMAC_SHA256 = "HmacSHA256"
        private const val MIN_TOKEN_LENGTH = 16
        private const val MAX_TOKEN_LENGTH = 128
        private const val MAX_PAIR_CONFIRM_PER_MINUTE = 20
        private const val MAX_PLAYS_PER_MINUTE = 120
        private const val MAX_PLAYS_ARRAY_LENGTH = 100
        private const val MAX_FIELD_LENGTH = 500
        private const val TIMESTAMP_HEADER = "x-tempo-timestamp"
        private const val NONCE_HEADER = "x-tempo-nonce"
        private const val ENCRYPTED_HEADER = "x-tempo-encrypted"
        private const val COMPRESSED_HEADER = "x-tempo-compressed"
        private const val MAX_TIMESTAMP_DRIFT_SECONDS = 60L
        private const val MAX_WS_TIMESTAMP_DRIFT_SECONDS = 120L
        private const val NONCE_TTL_SECONDS = 120L
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH = 128
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val MAX_RATE_LIMIT_ENTRIES = 50
        private const val MAX_NONCE_CACHE_SIZE = 500
        private const val PREFS_NAME = "desktop_satellite_prefs"
        private const val KEY_BATTERY_THRESHOLD = "battery_critical_threshold"
        private const val DEFAULT_BATTERY_THRESHOLD = 20
        private const val PROTOCOL_VERSION = 2
        private const val WS_INACTIVITY_TIMEOUT_MS = 90_000L
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val pairConfirmAttempts = ConcurrentHashMap<String, LongArray>()
    private val playsAttempts = ConcurrentHashMap<String, LongArray>()
    private val nonceCache = ConcurrentHashMap<String, Long>()
    private val wsClients = ConcurrentHashMap<String, WsClientSession>()
    private val secureRandom = SecureRandom()
    private val aesKeyCache = object : LinkedHashMap<String, SecretKeySpec>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SecretKeySpec>?): Boolean = size > 2
    }

    @Volatile
    private var cachedBatteryCritical: Boolean = false
    @Volatile
    private var batteryCacheTime: Long = 0L
    private val BATTERY_CACHE_TTL_MS = 15_000L

    @Volatile
    private var totalPlaysReceived: Long = 0L
    @Volatile
    private var lastSyncTimestamp: Long = 0L
    @Volatile
    private var syncSuccessCount: Long = 0L
    @Volatile
    private var syncFailureCount: Long = 0L

    @Volatile
    private var serverEngine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    @Volatile
    private var activePort: Int = 0

    private var networkPushJob: Job? = null
    private var tokenRotationJob: Job? = null
    private var batteryReceiverRegistered = false

    private val _isRunningFlow = MutableStateFlow(false)
    val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

    private val _connectedClientCount = MutableStateFlow(0)
    val connectedClientCount: StateFlow<Int> = _connectedClientCount.asStateFlow()

    private val _liveNowPlaying = MutableStateFlow<BrowserNowPlaying?>(null)
    val liveNowPlaying: StateFlow<BrowserNowPlaying?> = _liveNowPlaying.asStateFlow()

    val isRunning: Boolean get() = serverEngine != null
    val boundPort: Int get() = activePort

    private fun getBatteryThreshold(): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_BATTERY_THRESHOLD, DEFAULT_BATTERY_THRESHOLD)
    }

    fun setBatteryThreshold(threshold: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_BATTERY_THRESHOLD, threshold.coerceIn(5, 50))
            .apply()
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val isCritical: Boolean =
                when (action) {
                    Intent.ACTION_BATTERY_LOW -> {
                        BatteryUtils.invalidateCache()
                        !BatteryUtils.isCharging(context) &&
                            BatteryUtils.getBatteryLevel(context) <= getBatteryThreshold()
                    }
                    Intent.ACTION_BATTERY_OKAY,
                    Intent.ACTION_POWER_CONNECTED,
                    -> {
                        BatteryUtils.invalidateCache()
                        false
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        BatteryUtils.invalidateCache()
                        BatteryUtils.getBatteryLevel(context, forceRefresh = true) <= getBatteryThreshold()
                    }
                    Intent.ACTION_BATTERY_CHANGED -> {
                        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                        if (level < 0 || scale <= 0) return
                        val pct = (level * 100) / scale
                        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                        val charging =
                            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                                status == BatteryManager.BATTERY_STATUS_FULL
                        !charging && pct <= getBatteryThreshold()
                    }
                    else -> return
                }
            val wasCritical = cachedBatteryCritical
            cachedBatteryCritical = isCritical
            batteryCacheTime = System.currentTimeMillis()
            val needsStop = isCritical && !wasCritical && isRunning
            val needsStart = !isCritical && !isRunning
            if (!needsStop && !needsStart) return
            scope.launch {
                if (needsStop && isRunning) {
                    Log.i(TAG, "Battery critical (broadcast) — stopping server")
                    mdnsManager.unregister()
                    stop(keepRecoveryMonitoring = true)
                } else if (needsStart && !isRunning) {
                    if (pairingManager.getActiveSession() != null) {
                        Log.i(TAG, "Battery recovered (broadcast) — restarting server")
                        start(DesktopPairingManager.SERVER_PORT)
                        mdnsManager.register(DesktopPairingManager.SERVER_PORT)
                    } else {
                        unregisterBatteryReceiverSafe()
                    }
                }
            }
        }
    }

    private fun isBatteryCriticalNow(forceRefresh: Boolean = false): Boolean {
        val level = BatteryUtils.getBatteryLevel(context, forceRefresh)
        val charging = BatteryUtils.isCharging(context)
        return !charging && level <= getBatteryThreshold()
    }

    private fun isBatteryCriticalCached(): Boolean {
        val now = System.currentTimeMillis()
        if (now - batteryCacheTime < BATTERY_CACHE_TTL_MS) return cachedBatteryCritical
        val result = isBatteryCriticalNow(forceRefresh = true)
        cachedBatteryCritical = result
        batteryCacheTime = now
        return result
    }

    fun armBatteryRecoveryWatchdog() {
        cachedBatteryCritical = isBatteryCriticalNow(forceRefresh = true)
        batteryCacheTime = System.currentTimeMillis()
        registerBatteryReceiverSafe()
    }

    @Synchronized
    fun start(port: Int = DesktopPairingManager.SERVER_PORT) {
        if (isRunning) {
            Log.d(TAG, "Server already running on port $activePort")
            return
        }
        try {
            val engine = embeddedServer(
                CIO,
                environment = applicationEnvironment(),
                configure = {
                    connector {
                        this.port = port
                        this.host = "0.0.0.0"
                    }
                    connectionGroupSize = 1
                    workerGroupSize = 2
                    callGroupSize = 2
                    connectionIdleTimeoutSeconds = 30
                },
            ) {
                install(WebSockets) {
                    timeout = 60.seconds
                    maxFrameSize = 64 * 1024L
                    masking = false
                }
                routing {
                    options("/{...}") {
                        handleCorsPreflight(call)
                    }
                    get("/api/ping") {
                        handlePing(call)
                    }
                    get("/api/battery") {
                        handleBattery(call)
                    }
                    get("/api/sync-stats") {
                        handleSyncStats(call)
                    }
                    post("/api/auth/refresh") {
                        handleAuthRefresh(call)
                    }
                    post("/api/pair/confirm") {
                        handlePairConfirm(call)
                    }
                    post("/api/plays") {
                        handlePlays(call)
                    }
                    webSocket("/ws") {
                        handleWebSocket(this)
                    }
                }
            }
            engine.start(wait = false)
            serverEngine = engine
            _isRunningFlow.value = true
            activePort = runCatching {
                runBlocking { engine.engine.resolvedConnectors().firstOrNull()?.port }
            }.getOrNull() ?: port

            localNetworkResolver.startMonitoring()
            startNetworkChangePushLoop()
            startTokenRotationSyncLoop()
            registerBatteryReceiverSafe()
            Log.i(TAG, "Ktor CIO satellite server started on port $activePort")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start Ktor CIO satellite server on port $port", e)
            serverEngine = null
            _isRunningFlow.value = false
            activePort = 0
        }
    }

    @Synchronized
    fun stop(keepRecoveryMonitoring: Boolean = false) {
        val engine = serverEngine
        serverEngine = null
        _isRunningFlow.value = false
        activePort = 0
        networkPushJob?.cancel()
        networkPushJob = null
        tokenRotationJob?.cancel()
        tokenRotationJob = null
        _liveNowPlaying.value = null
        _connectedClientCount.value = 0

        if (wsClients.isNotEmpty()) {
            val sessions = wsClients.values.toList()
            wsClients.clear()
            scope.launch {
                for (client in sessions) {
                    runCatching {
                        client.session.close(CloseReason(CloseReason.Codes.GOING_AWAY, "Server stopping"))
                    }
                }
            }
        }

        try {
            engine?.stop(200, 500)
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping Ktor engine", e)
        }

        if (!keepRecoveryMonitoring) {
            unregisterBatteryReceiverSafe()
            localNetworkResolver.stopMonitoring()
        }
        nonceCache.clear()
        pairConfirmAttempts.clear()
        playsAttempts.clear()
        synchronized(aesKeyCache) { aesKeyCache.clear() }
        Log.i(TAG, "Desktop satellite server stopped")
    }

    suspend fun notifyPairingInvalidated() {
        val clients = wsClients.values.toList()
        if (clients.isEmpty()) return
        val payloadJson = """{"type":"pairing_invalidated"}"""
        for (client in clients) {
            runCatching {
                client.session.send(Frame.Text(buildSignedWsEnvelope(client.token, payloadJson)))
                client.session.close(CloseReason(CloseReason.Codes.NORMAL, "Pairing invalidated"))
            }
        }
        wsClients.clear()
        _connectedClientCount.value = 0
        _liveNowPlaying.value = null
    }

    @Synchronized
    private fun registerBatteryReceiverSafe() {
        if (batteryReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_LOW)
                addAction(Intent.ACTION_BATTERY_OKAY)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_BATTERY_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(batteryReceiver, filter)
            }
            batteryReceiverRegistered = true
        } catch (_: Exception) { /* non-critical in tests */ }
    }

    @Synchronized
    private fun unregisterBatteryReceiverSafe() {
        if (!batteryReceiverRegistered) return
        try {
            context.unregisterReceiver(batteryReceiver)
        } catch (_: Exception) { /* ignore */ }
        batteryReceiverRegistered = false
    }

    private fun startTokenRotationSyncLoop() {
        tokenRotationJob?.cancel()
        tokenRotationJob = scope.launch {
            pairingManager.tokenRotated.collect { newToken ->
                for (client in wsClients.values) {
                    client.token = newToken
                }
            }
        }
    }

    private fun startNetworkChangePushLoop() {
        networkPushJob?.cancel()
        networkPushJob = scope.launch {
            var lastIps: List<String> = localNetworkResolver.endpoints.value.map { it.ip }
            localNetworkResolver.endpoints.drop(1).collectLatest { list ->
                val newIps = list.map { it.ip }
                if (newIps.isEmpty() || newIps == lastIps) return@collectLatest
                lastIps = newIps
                if (wsClients.isEmpty()) return@collectLatest

                val addressesJson = JSONArray(newIps).toString()
                val payloadJson =
                    """{"type":"ip_changed","newIp":${JSONObject.quote(newIps.first())},"addresses":$addressesJson}"""
                for (client in wsClients.values) {
                    runCatching {
                        client.session.send(Frame.Text(buildSignedWsEnvelope(client.token, payloadJson)))
                    }
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // HTTP Handlers
    // -----------------------------------------------------------------------

    private fun isAllowedOrigin(origin: String): Boolean =
        origin.startsWith("chrome-extension://") || origin.startsWith("moz-extension://")

    private fun applySecurityAndCorsHeaders(call: ApplicationCall) {
        call.response.header("X-Content-Type-Options", "nosniff")
        call.response.header("X-Frame-Options", "DENY")
        call.response.header(HttpHeaders.CacheControl, "no-store")
        if (call.response.headers[HttpHeaders.Date] == null) {
            call.response.header(
                HttpHeaders.Date,
                DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.now().atOffset(ZoneOffset.UTC)),
            )
        }
        call.response.header(
            "Access-Control-Expose-Headers",
            "Date, Retry-After, X-Tempo-Encrypted, X-Tempo-Compressed",
        )
        val origin = call.request.headers[HttpHeaders.Origin].orEmpty()
        if (isAllowedOrigin(origin)) {
            call.response.header(HttpHeaders.AccessControlAllowOrigin, origin)
        }
    }

    private suspend fun handleCorsPreflight(call: ApplicationCall) {
        val origin = call.request.headers[HttpHeaders.Origin].orEmpty()
        if (isAllowedOrigin(origin)) {
            call.response.header(HttpHeaders.AccessControlAllowOrigin, origin)
            if (call.request.headers["Access-Control-Request-Private-Network"].equals("true", ignoreCase = true)) {
                call.response.header("Access-Control-Allow-Private-Network", "true")
            }
        }
        call.response.header(HttpHeaders.AccessControlAllowMethods, "GET, POST, OPTIONS")
        call.response.header(
            HttpHeaders.AccessControlAllowHeaders,
            "Authorization, Content-Type, X-Tempo-Signature, X-Tempo-Timestamp, X-Tempo-Nonce, X-Tempo-Encrypted, X-Tempo-Compressed",
        )
        call.response.header(
            HttpHeaders.AccessControlExposeHeaders,
            "Date, Retry-After, X-Tempo-Encrypted, X-Tempo-Compressed",
        )
        call.response.header(HttpHeaders.AccessControlMaxAge, "86400")
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText("", ContentType.Application.Json, HttpStatusCode.OK)
    }

    private suspend fun respondJson(
        call: ApplicationCall,
        status: HttpStatusCode,
        jsonBody: String,
        encryptWithToken: String? = null,
    ) {
        applySecurityAndCorsHeaders(call)
        if (encryptWithToken != null) {
            val compressed = gzipCompress(jsonBody.toByteArray(Charsets.UTF_8))
            val encrypted = String(encryptBody(compressed, encryptWithToken), Charsets.UTF_8)
            call.response.header("X-Tempo-Encrypted", "1")
            call.response.header("X-Tempo-Compressed", "1")
            call.respondText(encrypted, ContentType.Text.Plain, status)
        } else {
            call.respondText(jsonBody, ContentType.Application.Json, status)
        }
    }

    private suspend fun respondError(call: ApplicationCall, status: HttpStatusCode, code: String) {
        val escapedCode = JSONObject.quote(code) ?: "\"error\""
        val serverTime = System.currentTimeMillis() / 1000
        respondJson(call, status, """{"ok":false,"error":$escapedCode,"server_time":$serverTime}""")
    }

    private suspend fun handlePing(call: ApplicationCall) {
        val activeSession = pairingManager.getActiveSession()
        if (activeSession == null) {
            respondError(call, HttpStatusCode.Unauthorized, "not_paired")
            return
        }
        val token = authenticateRequest(call, "{}".toByteArray(Charsets.UTF_8))
        if (token == null) {
            respondError(call, HttpStatusCode.Unauthorized, "unauthorized")
            return
        }
        if (pairingManager.validateToken(token) == null) {
            respondError(call, HttpStatusCode.Unauthorized, "invalid_token")
            return
        }

        if (isBatteryCriticalCached()) {
            respondError(call, HttpStatusCode.ServiceUnavailable, "battery_critical")
            return
        }

        val endpoints = localNetworkResolver.getCachedOrRefresh()
        val addresses = JSONArray(endpoints.map { it.ip })
        val transports = JSONArray(endpoints.map {
            JSONObject().apply {
                put("ip", it.ip)
                put("kind", it.kind.wireName)
                put("iface", it.interfaceName)
            }
        })
        val batteryLevel = runCatching { BatteryUtils.getBatteryLevel(context) }.getOrDefault(-1)

        val payload = JSONObject().apply {
            put("ok", true)
            put("device_name", Build.MODEL)
            put("ws", true)
            put("protocol_version", PROTOCOL_VERSION)
            put("server_time", System.currentTimeMillis() / 1000)
            put("addresses", addresses)
            put("transports", transports)
            if (batteryLevel >= 0) put("battery_level", batteryLevel)
            put("battery_critical", false)
        }.toString()

        val encryptToken = if (call.request.headers["X-Tempo-Encrypted"] == "1") token else null
        respondJson(call, HttpStatusCode.OK, payload, encryptToken)
    }

    private suspend fun handleBattery(call: ApplicationCall) {
        val activeSession = pairingManager.getActiveSession()
        if (activeSession == null) {
            respondError(call, HttpStatusCode.Unauthorized, "not_paired")
            return
        }
        val token = authenticateRequest(call, "{}".toByteArray(Charsets.UTF_8))
        if (token == null) {
            respondError(call, HttpStatusCode.Unauthorized, "unauthorized")
            return
        }
        if (pairingManager.validateToken(token) == null) {
            respondError(call, HttpStatusCode.Unauthorized, "invalid_token")
            return
        }

        val batteryLevel = BatteryUtils.getBatteryLevel(context)
        val isCritical = isBatteryCriticalNow(forceRefresh = false)
        val isLow = BatteryUtils.isLowBattery(context)
        val payload = JSONObject().apply {
            put("level", batteryLevel)
            put("critical", isCritical)
            put("low", isLow)
        }.toString()

        val encryptToken = if (call.request.headers["X-Tempo-Encrypted"] == "1") token else null
        respondJson(call, HttpStatusCode.OK, payload, encryptToken)
    }

    private suspend fun handleSyncStats(call: ApplicationCall) {
        val activeSession = pairingManager.getActiveSession()
        if (activeSession == null) {
            respondError(call, HttpStatusCode.Unauthorized, "not_paired")
            return
        }
        val token = authenticateRequest(call, "{}".toByteArray(Charsets.UTF_8))
        if (token == null) {
            respondError(call, HttpStatusCode.Unauthorized, "unauthorized")
            return
        }
        if (pairingManager.validateToken(token) == null) {
            respondError(call, HttpStatusCode.Unauthorized, "invalid_token")
            return
        }

        val payload = JSONObject().apply {
            put("total_plays_received", totalPlaysReceived)
            put("last_sync_timestamp", lastSyncTimestamp)
            put("sync_success_count", syncSuccessCount)
            put("sync_failure_count", syncFailureCount)
            put("server_running", isRunning)
            put("battery_threshold", getBatteryThreshold())
            put("active_ws_clients", wsClients.size)
        }.toString()

        val encryptToken = if (call.request.headers["X-Tempo-Encrypted"] == "1") token else null
        respondJson(call, HttpStatusCode.OK, payload, encryptToken)
    }

    private suspend fun handleAuthRefresh(call: ApplicationCall) {
        val token = authenticateRequest(call, "{}".toByteArray(Charsets.UTF_8))
        if (token == null) {
            respondError(call, HttpStatusCode.Unauthorized, "unauthorized")
            return
        }
        if (pairingManager.validateToken(token) == null) {
            respondError(call, HttpStatusCode.Unauthorized, "invalid_token")
            return
        }
        val rotated = pairingManager.rotateToken(token) ?: token
        val payload = JSONObject().apply {
            put("ok", true)
            put("next_token", rotated)
        }.toString()
        val encryptToken = if (call.request.headers["X-Tempo-Encrypted"] == "1") token else null
        respondJson(call, HttpStatusCode.OK, payload, encryptToken)
    }

    private suspend fun handlePairConfirm(call: ApplicationCall) {
        if (isBatteryCriticalCached()) {
            Log.w(TAG, "Rejecting pair confirmation: battery level is critical (<= 20%)")
            respondError(call, HttpStatusCode.ServiceUnavailable, "battery_critical")
            return
        }

        val clientIp = call.request.origin.remoteAddress
        if (isRateLimited(clientIp, pairConfirmAttempts, MAX_PAIR_CONFIRM_PER_MINUTE)) {
            Log.w(TAG, "Rate limiting pair confirmation from $clientIp")
            call.response.header(HttpHeaders.RetryAfter, "60")
            respondError(call, HttpStatusCode.TooManyRequests, "rate_limited")
            return
        }

        val rawBytes = try {
            readRawBody(call)
        } catch (e: IllegalStateException) {
            if (e.message == "payload_too_large") {
                respondError(call, HttpStatusCode.PayloadTooLarge, "payload_too_large")
                return
            }
            respondError(call, HttpStatusCode.BadRequest, "parse_error")
            return
        } catch (_: Exception) {
            respondError(call, HttpStatusCode.BadRequest, "parse_error")
            return
        }

        if (rawBytes.isEmpty()) {
            respondError(call, HttpStatusCode.BadRequest, "empty_body")
            return
        }

        val isEncrypted = call.request.headers["X-Tempo-Encrypted"] == "1"
        val isCompressed = call.request.headers["X-Tempo-Compressed"] == "1"

        // Check plaintext JSON first for browser-initiated ECDH v3 pairing (Quick Connect Code).
        if (!isEncrypted) {
            val plainObj = runCatching { JSONObject(String(rawBytes, Charsets.UTF_8)) }.getOrNull()
            val clientPubKey = plainObj?.optString("client_pub_key")?.trim()?.takeIf { it.isNotBlank() }
            if (plainObj != null && clientPubKey != null) {
                val expectedToken = pairingManager.derivePendingOrRecentEcdhToken(clientPubKey)
                val headerToken = extractBearerToken(call)
                if (expectedToken == null || headerToken == null || !constantTimeEquals(expectedToken, headerToken)) {
                    respondError(call, HttpStatusCode.Unauthorized, "invalid_token")
                    return
                }
                val authed = authenticateRequest(call, rawBytes)
                if (authed == null) {
                    respondError(call, HttpStatusCode.Unauthorized, "unauthorized")
                    return
                }
                val deviceName = plainObj.optString("device_name", "Browser Extension").take(MAX_FIELD_LENGTH)
                val completed = pairingManager.completePhoneInitiatedEcdhPairing(
                    clientPubKeyB64 = clientPubKey,
                    deviceName = deviceName,
                    clientIp = clientIp,
                )
                if (completed == null) {
                    respondError(call, HttpStatusCode.BadRequest, "ecdh_pairing_expired")
                    return
                }
                val addresses = JSONArray(localNetworkResolver.refreshNow().map { it.ip })
                val respPayload = JSONObject().apply {
                    put("ok", true)
                    put("device_name", Build.MODEL)
                    put("ws", true)
                    put("addresses", addresses)
                }.toString()
                respondJson(call, HttpStatusCode.OK, respPayload)
                return
            }
        }

        val token = authenticateRequest(call, rawBytes)
        if (token == null) {
            respondError(call, HttpStatusCode.Unauthorized, "unauthorized")
            return
        }

        val decryptedBytes = if (isEncrypted) {
            try {
                if (isCompressed) decryptBodyCompressed(rawBytes, token) else decryptBody(rawBytes, token)
            } catch (e: IllegalStateException) {
                if (e.message == "payload_too_large") {
                    respondError(call, HttpStatusCode.PayloadTooLarge, "payload_too_large")
                    return
                }
                Log.w(TAG, "Failed to decrypt pair-confirm body", e)
                respondError(call, HttpStatusCode.BadRequest, "decryption_failed")
                return
            } catch (e: Exception) {
                Log.w(TAG, "Failed to decrypt pair-confirm body", e)
                respondError(call, HttpStatusCode.BadRequest, "decryption_failed")
                return
            }
        } else {
            rawBytes
        }

        val body = String(decryptedBytes, Charsets.UTF_8)
        try {
            JSONObject(body)
        } catch (_: Exception) {
            respondError(call, HttpStatusCode.BadRequest, "invalid_json")
            return
        }

        if (pairingManager.validateToken(token) == null) {
            respondError(call, HttpStatusCode.Unauthorized, "invalid_token")
            return
        }

        val addresses = JSONArray(localNetworkResolver.refreshNow().map { it.ip })
        val responseBody = JSONObject().apply {
            put("ok", true)
            put("device_name", Build.MODEL)
            put("ws", true)
            put("addresses", addresses)
        }.toString()
        respondJson(call, HttpStatusCode.OK, responseBody, if (isEncrypted) token else null)
    }

    private suspend fun handlePlays(call: ApplicationCall) {
        val clientIp = call.request.origin.remoteAddress

        if (isBatteryCriticalCached()) {
            Log.w(TAG, "Rejecting play sync: battery level is critical (<= 20%)")
            respondError(call, HttpStatusCode.ServiceUnavailable, "battery_critical")
            return
        }

        if (isRateLimited(clientIp, playsAttempts, MAX_PLAYS_PER_MINUTE)) {
            Log.w(TAG, "Rate limiting plays from $clientIp")
            call.response.header(HttpHeaders.RetryAfter, "60")
            respondError(call, HttpStatusCode.TooManyRequests, "rate_limited")
            return
        }

        val rawBytes = try {
            readRawBody(call)
        } catch (e: IllegalStateException) {
            if (e.message == "payload_too_large") {
                respondError(call, HttpStatusCode.PayloadTooLarge, "payload_too_large")
                return
            }
            respondError(call, HttpStatusCode.BadRequest, "parse_error")
            return
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read play batch body", e)
            respondError(call, HttpStatusCode.BadRequest, "parse_error")
            return
        }

        if (rawBytes.isEmpty()) {
            respondError(call, HttpStatusCode.BadRequest, "empty_body")
            return
        }

        val isEncrypted = call.request.headers["X-Tempo-Encrypted"] == "1"
        val isCompressed = call.request.headers["X-Tempo-Compressed"] == "1"
        val token = authenticateRequest(call, rawBytes)
        if (token == null) {
            respondError(call, HttpStatusCode.Unauthorized, "unauthorized")
            return
        }

        val decryptedBytes = if (isEncrypted) {
            try {
                if (isCompressed) decryptBodyCompressed(rawBytes, token) else decryptBody(rawBytes, token)
            } catch (e: IllegalStateException) {
                if (e.message == "payload_too_large") {
                    respondError(call, HttpStatusCode.PayloadTooLarge, "payload_too_large")
                    return
                }
                Log.w(TAG, "Failed to decrypt plays body", e)
                respondError(call, HttpStatusCode.BadRequest, "decryption_failed")
                return
            } catch (e: Exception) {
                Log.w(TAG, "Failed to decrypt plays body", e)
                respondError(call, HttpStatusCode.BadRequest, "decryption_failed")
                return
            }
        } else {
            rawBytes
        }

        val body = String(decryptedBytes, Charsets.UTF_8)
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            respondError(call, HttpStatusCode.BadRequest, "invalid_json")
            return
        }

        val playsArray = try {
            json.getJSONArray("plays")
        } catch (_: Exception) {
            respondError(call, HttpStatusCode.BadRequest, "missing_plays_array")
            return
        }

        if (playsArray.length() > MAX_PLAYS_ARRAY_LENGTH) {
            respondError(call, HttpStatusCode.BadRequest, "too_many_plays")
            return
        }

        for (i in 0 until playsArray.length()) {
            val entry = playsArray.optJSONObject(i) ?: continue
            if (entry.optString("title").length > MAX_FIELD_LENGTH ||
                entry.optString("artist").length > MAX_FIELD_LENGTH ||
                entry.optString("album").length > MAX_FIELD_LENGTH ||
                entry.optString("source_app").length > MAX_FIELD_LENGTH ||
                entry.optString("device_name").length > MAX_FIELD_LENGTH
            ) {
                respondError(call, HttpStatusCode.BadRequest, "field_too_long")
                return
            }
        }

        val deviceName = json.optString("device_name", "")
        if (deviceName.length > MAX_FIELD_LENGTH) {
            respondError(call, HttpStatusCode.BadRequest, "field_too_long")
            return
        }

        data class IngestOutcome(val status: HttpStatusCode, val body: String)

        val outcome = try {
            withTimeoutOrNull(10_000L) {
                val result = ingestionService.ingest(token, json)
                when (result) {
                    is IngestionResult.Success -> {
                        val nextTokenPart = result.nextToken?.let { """"next_token":${JSONObject.quote(it)},""" } ?: ""
                        totalPlaysReceived += result.accepted
                        lastSyncTimestamp = System.currentTimeMillis()
                        syncSuccessCount++
                        IngestOutcome(
                            HttpStatusCode.OK,
                            """{"ok":true,${nextTokenPart}"accepted":${result.accepted},"duplicates":${result.duplicates}}""",
                        )
                    }
                    is IngestionResult.InvalidToken ->
                        IngestOutcome(HttpStatusCode.Unauthorized, """{"ok":false,"error":"invalid_token"}""")
                    is IngestionResult.Error -> {
                        val escaped = JSONObject.quote(result.message)
                        syncFailureCount++
                        IngestOutcome(HttpStatusCode.BadRequest, """{"ok":false,"error":$escaped}""")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Ingest coroutine failed", e)
            null
        }

        if (outcome == null) {
            Log.e(TAG, "Ingest coroutine timed out or failed — returning 500")
        }
        respondJson(
            call,
            outcome?.status ?: HttpStatusCode.InternalServerError,
            outcome?.body ?: """{"ok":false,"error":"processing_timeout"}""",
            if (isEncrypted) token else null,
        )
    }

    // -----------------------------------------------------------------------
    // WebSocket (/ws)
    // -----------------------------------------------------------------------

    private suspend fun handleWebSocket(wsSession: DefaultWebSocketServerSession) {
        val clientId = java.util.UUID.randomUUID().toString()
        var authedToken: String? = null

        try {
            val authFrame = withTimeoutOrNull(10_000L) {
                for (frame in wsSession.incoming) {
                    if (frame is Frame.Text) {
                        return@withTimeoutOrNull frame.readText()
                    }
                }
                null
            }

            if (authFrame == null) {
                wsSession.close(CloseReason(4001, "Auth timeout"))
                return
            }

            val authJson = runCatching { JSONObject(authFrame) }.getOrNull()
            if (authJson == null || authJson.optString("type") != "auth") {
                wsSession.send(Frame.Text("""{"type":"auth_error","error":"expected_auth"}"""))
                wsSession.close(CloseReason(4001, "Expected auth"))
                return
            }

            val token = authJson.optString("token").trim()
            val deviceId = authJson.optString("device_id")
            val sig = authJson.optString("sig")
            val ts = authJson.optLong("ts", -1L)

            val nowSec = System.currentTimeMillis() / 1000
            if (
                !isValidToken(token) ||
                ts <= 0L ||
                kotlin.math.abs(nowSec - ts) > MAX_WS_TIMESTAMP_DRIFT_SECONDS
            ) {
                wsSession.send(Frame.Text("""{"type":"auth_error","error":"invalid_auth_params"}"""))
                wsSession.close(CloseReason(4003, "Invalid auth params"))
                return
            }

            // Match browser-extension websocket.ts: JSON.stringify({ type: 'auth', device_id }) + '\n' + ts
            val canonicalAuth = """{"type":"auth","device_id":${JSONObject.quote(deviceId)}}""" + "\n" + ts
            if (!isValidSignature(token, canonicalAuth.toByteArray(Charsets.UTF_8), sig)) {
                wsSession.send(Frame.Text("""{"type":"auth_error","error":"invalid_signature"}"""))
                wsSession.close(CloseReason(4003, "Invalid signature"))
                return
            }

            if (pairingManager.validateToken(token) == null) {
                wsSession.send(Frame.Text("""{"type":"auth_error","error":"invalid_token"}"""))
                wsSession.close(CloseReason(4003, "Auth rejected"))
                return
            }

            if (wsClients.size >= MAX_WS_CLIENTS) {
                wsSession.close(CloseReason(4008, "Too many clients"))
                return
            }

            authedToken = token
            wsClients[clientId] = WsClientSession(clientId, wsSession, token)
            _connectedClientCount.value = wsClients.size
            wsSession.send(Frame.Text("""{"type":"auth_ok"}"""))

            while (true) {
                val received = withTimeoutOrNull(WS_INACTIVITY_TIMEOUT_MS) {
                    wsSession.incoming.receiveCatching()
                }
                if (received == null) {
                    runCatching { wsSession.close(CloseReason(CloseReason.Codes.GOING_AWAY, "Idle timeout")) }
                    break
                }
                val frame = received.getOrNull() ?: break
                if (frame !is Frame.Text) continue
                val rawText = frame.readText()
                val parsed = runCatching { JSONObject(rawText) }.getOrNull() ?: continue
                val msgSig = parsed.optString("sig")
                val msgTs = parsed.optLong("ts", -1L)
                val payloadObj = parsed.optJSONObject("payload") ?: continue

                if (msgTs <= 0L || kotlin.math.abs((System.currentTimeMillis() / 1000) - msgTs) > MAX_WS_TIMESTAMP_DRIFT_SECONDS) {
                    continue
                }

                // Prefer exact raw payload substring so JS JSON.stringify key order matches byte-for-byte.
                val rawPayloadSlice = extractRawJsonField(rawText, "payload") ?: payloadObj.toString()
                val signedMsgBytes = (rawPayloadSlice + "\n" + msgTs).toByteArray(Charsets.UTF_8)
                var activeToken: String = wsClients[clientId]?.token ?: token
                var validSig = isValidSignature(activeToken, signedMsgBytes, msgSig)
                if (!validSig) {
                    val latestToken = pairingManager.getActiveDecryptedToken()
                    if (latestToken != null && isValidSignature(latestToken, signedMsgBytes, msgSig)) {
                        activeToken = latestToken
                        authedToken = latestToken
                        wsClients[clientId]?.token = latestToken
                        validSig = true
                    }
                }
                if (!validSig) continue

                when (payloadObj.optString("type")) {
                    "ping" -> {
                        val pingTs = payloadObj.optLong("ts", System.currentTimeMillis())
                        val pongPayload = """{"type":"pong","ts":$pingTs}"""
                        wsSession.send(Frame.Text(buildSignedWsEnvelope(activeToken, pongPayload)))
                    }
                    "now_playing" -> {
                        val np = payloadObj.optJSONObject("data") ?: continue
                        val title = np.optString("title").trim()
                        if (title.isNotBlank()) {
                            _liveNowPlaying.value = BrowserNowPlaying(
                                title = title.take(MAX_FIELD_LENGTH),
                                artist = np.optString("artist").trim().take(MAX_FIELD_LENGTH),
                                album = np.optString("album").trim().take(MAX_FIELD_LENGTH),
                                sourceApp = np.optString("sourceApp").ifBlank { np.optString("site") }.trim().take(100),
                                isPlaying = np.optBoolean("isPlaying", false),
                                updatedAtMs = System.currentTimeMillis(),
                            )
                        }
                    }
                    "sync_now" -> {
                        // Acknowledged; client triggers HTTP /api/plays directly.
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "WebSocket session closed ($clientId): ${e.message}")
        } finally {
            wsClients.remove(clientId)
            _connectedClientCount.value = wsClients.size
            if (wsClients.isEmpty()) {
                _liveNowPlaying.value = null
            }
        }
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xff
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0f]
        }
        return String(chars)
    }

    private fun buildSignedWsEnvelope(token: String, payloadJson: String): String {
        val ts = System.currentTimeMillis() / 1000
        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec(token.toByteArray(Charsets.UTF_8), HMAC_SHA256))
        val sigBytes = mac.doFinal((payloadJson + "\n" + ts).toByteArray(Charsets.UTF_8))
        val sigHex = bytesToHex(sigBytes)
        return """{"payload":$payloadJson,"sig":"$sigHex","ts":$ts}"""
    }

    // -----------------------------------------------------------------------
    // Auth, Crypto, and Input Helpers
    // -----------------------------------------------------------------------

    private fun authenticateRequest(call: ApplicationCall, bodyBytes: ByteArray): String? {
        val headerToken = extractBearerToken(call) ?: return null
        if (!isValidToken(headerToken)) return null

        val signature = call.request.headers[SIGNATURE_HEADER].orEmpty()
        if (signature.isBlank()) return null

        val timestamp = call.request.headers[TIMESTAMP_HEADER].orEmpty()
        val nonce = call.request.headers[NONCE_HEADER].orEmpty()

        val suffixBytes = if (timestamp.isNotBlank() && nonce.isNotBlank()) {
            if (!validateTimestamp(timestamp)) return null
            if (!validateNonce(nonce)) return null
            ("\n$timestamp\n$nonce").toByteArray(Charsets.UTF_8)
        } else {
            null
        }

        if (!isValidSignature(headerToken, bodyBytes, suffixBytes, signature)) return null
        return headerToken
    }

    private fun extractBearerToken(call: ApplicationCall): String? {
        val authHeader = call.request.headers[AUTHORIZATION_HEADER] ?: return null
        if (authHeader.startsWith(BEARER_PREFIX, ignoreCase = true)) {
            val token = authHeader.substring(BEARER_PREFIX.length).trim()
            return token.takeIf { it.isNotBlank() }
        }
        return null
    }

    private suspend fun readRawBody(call: ApplicationCall): ByteArray {
        val contentLength = call.request.headers[HttpHeaders.ContentLength]?.toIntOrNull()
        if (contentLength != null && contentLength > MAX_BODY_BYTES) {
            throw IllegalStateException("payload_too_large")
        }
        val channel = call.receiveChannel()
        val out = ByteArrayOutputStream(contentLength?.coerceIn(256, MAX_BODY_BYTES) ?: 4096)
        val buffer = ByteArray(8192)
        while (true) {
            val read = channel.readAvailable(buffer, 0, buffer.size)
            if (read == -1) break
            if (out.size() + read > MAX_BODY_BYTES) {
                throw IllegalStateException("payload_too_large")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun isRateLimited(clientKey: String, attemptsMap: ConcurrentHashMap<String, LongArray>, maxPerMinute: Int): Boolean {
        val now = System.currentTimeMillis()
        if (attemptsMap.size > MAX_RATE_LIMIT_ENTRIES) {
            evictStaleRateLimitEntries(attemptsMap)
        }
        val window = attemptsMap.getOrPut(clientKey) { LongArray(maxPerMinute) }
        return synchronized(window) {
            val cutoff = now - 60_000L
            var count = 0
            var oldestSlot = 0
            var oldestVal = Long.MAX_VALUE
            for (i in window.indices) {
                val t = window[i]
                if (t > cutoff) count++
                if (t < oldestVal) {
                    oldestVal = t
                    oldestSlot = i
                }
            }
            if (count >= maxPerMinute) return@synchronized true
            window[oldestSlot] = now
            false
        }
    }

    private fun evictStaleRateLimitEntries(map: ConcurrentHashMap<String, LongArray>) {
        val cutoff = System.currentTimeMillis() - 120_000L
        val staleKeys = map.entries
            .filter { entry -> entry.value.all { it < cutoff } }
            .map { it.key }
        staleKeys.forEach { map.remove(it) }
        if (map.size > MAX_RATE_LIMIT_ENTRIES) {
            val excess = map.size - MAX_RATE_LIMIT_ENTRIES
            map.keys.take(excess).forEach { map.remove(it) }
        }
    }

    private fun isValidSignature(
        token: String,
        bodyBytes: ByteArray,
        signature: String,
    ): Boolean = isValidSignature(token, bodyBytes, null, signature)

    private fun isValidSignature(
        token: String,
        bodyBytes: ByteArray,
        suffixBytes: ByteArray?,
        signature: String,
    ): Boolean {
        val isHex = signature.length == 64 && signature.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        val isBase64Url = signature.length in 42..44 && signature.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        if (!isHex && !isBase64Url) return false

        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec(token.toByteArray(Charsets.UTF_8), HMAC_SHA256))
        mac.update(bodyBytes)
        if (suffixBytes != null) {
            mac.update(suffixBytes)
        }
        val expected = mac.doFinal()

        return if (isHex) {
            val expectedHex = bytesToHex(expected)
            MessageDigest.isEqual(
                expectedHex.toByteArray(Charsets.US_ASCII),
                signature.lowercase().toByteArray(Charsets.US_ASCII),
            )
        } else {
            val expectedB64 = Base64.encodeToString(expected, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            MessageDigest.isEqual(
                expectedB64.toByteArray(Charsets.US_ASCII),
                signature.toByteArray(Charsets.US_ASCII),
            )
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val maxLen = maxOf(a.length, b.length)
        val aBytes = a.toByteArray(Charsets.UTF_8).copyOf(maxLen)
        val bBytes = b.toByteArray(Charsets.UTF_8).copyOf(maxLen)
        return MessageDigest.isEqual(aBytes, bBytes)
    }

    private fun isValidToken(token: String): Boolean =
        token.length in MIN_TOKEN_LENGTH..MAX_TOKEN_LENGTH

    private fun validateTimestamp(timestampStr: String): Boolean {
        val timestamp = timestampStr.toLongOrNull() ?: return false
        val now = System.currentTimeMillis() / 1000
        return kotlin.math.abs(now - timestamp) <= MAX_TIMESTAMP_DRIFT_SECONDS
    }

    private fun validateNonce(nonce: String): Boolean {
        if (nonce.isBlank() || nonce.length > 64) return false
        val now = System.currentTimeMillis() / 1000
        if (nonceCache.size >= MAX_NONCE_CACHE_SIZE) {
            val cutoff = now - NONCE_TTL_SECONDS
            nonceCache.entries.removeAll { it.value < cutoff }
            if (nonceCache.size >= MAX_NONCE_CACHE_SIZE) {
                val excess = nonceCache.size - MAX_NONCE_CACHE_SIZE + 1
                var removed = 0
                val iter = nonceCache.keys.iterator()
                while (iter.hasNext() && removed < excess) {
                    iter.next()
                    iter.remove()
                    removed++
                }
            }
        }
        val existing = nonceCache.putIfAbsent(nonce, now)
        return existing == null
    }

    private fun getOrDeriveAesKey(token: String): SecretKeySpec {
        synchronized(aesKeyCache) {
            aesKeyCache[token]?.let { return it }
        }
        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec("tempo-body-encrypt-v1".toByteArray(Charsets.UTF_8), HMAC_SHA256))
        val keySpec = SecretKeySpec(mac.doFinal(token.toByteArray(Charsets.UTF_8)), "AES")
        synchronized(aesKeyCache) {
            aesKeyCache[token] = keySpec
        }
        return keySpec
    }

    private fun decryptBody(encryptedBytes: ByteArray, token: String): ByteArray {
        var start = 0
        var end = encryptedBytes.size
        while (start < end && encryptedBytes[start] <= 0x20) start++
        while (end > start && encryptedBytes[end - 1] <= 0x20) end--
        val combined = Base64.decode(
            encryptedBytes,
            start,
            end - start,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        if (combined.size < GCM_IV_LENGTH + 1) throw IllegalStateException("ciphertext too short")
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, getOrDeriveAesKey(token), GCMParameterSpec(GCM_TAG_LENGTH, combined, 0, GCM_IV_LENGTH))
        return cipher.doFinal(combined, GCM_IV_LENGTH, combined.size - GCM_IV_LENGTH)
    }

    private fun encryptBody(plaintext: ByteArray, token: String): ByteArray {
        val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrDeriveAesKey(token), GCMParameterSpec(GCM_TAG_LENGTH, iv))
        val ciphertext = cipher.doFinal(plaintext)
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            .toByteArray(Charsets.UTF_8)
    }

    private fun gzipDecompress(data: ByteArray): ByteArray {
        val bais = ByteArrayInputStream(data)
        val baos = ByteArrayOutputStream(minOf(data.size * 2, MAX_DECOMPRESSED_BODY_BYTES).coerceAtLeast(256))
        GZIPInputStream(bais).use { gis ->
            val buffer = ByteArray(4096)
            var totalRead = 0
            var len: Int
            while (gis.read(buffer).also { len = it } != -1) {
                totalRead += len
                if (totalRead > MAX_DECOMPRESSED_BODY_BYTES) {
                    throw IllegalStateException("payload_too_large")
                }
                baos.write(buffer, 0, len)
            }
        }
        return baos.toByteArray()
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gos -> gos.write(data) }
        return baos.toByteArray()
    }

    private fun decryptBodyCompressed(encryptedBytes: ByteArray, token: String): ByteArray {
        val decrypted = decryptBody(encryptedBytes, token)
        return gzipDecompress(decrypted)
    }

    private fun extractRawJsonField(rawJson: String, fieldName: String): String? {
        val needle = "\"$fieldName\""
        val keyIdx = rawJson.indexOf(needle)
        if (keyIdx == -1) return null
        var i = keyIdx + needle.length
        while (i < rawJson.length && rawJson[i].isWhitespace()) i++
        if (i >= rawJson.length || rawJson[i] != ':') return null
        i++
        while (i < rawJson.length && rawJson[i].isWhitespace()) i++
        if (i >= rawJson.length || rawJson[i] != '{') return null

        val start = i
        var depth = 0
        var inString = false
        var escaped = false
        while (i < rawJson.length) {
            val c = rawJson[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                if (c == '"') {
                    inString = true
                } else if (c == '{') {
                    depth++
                } else if (c == '}') {
                    depth--
                    if (depth == 0) {
                        return rawJson.substring(start, i + 1)
                    }
                }
            }
            i++
        }
        return null
    }
}
