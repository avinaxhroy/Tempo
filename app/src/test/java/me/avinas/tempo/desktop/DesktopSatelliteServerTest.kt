package me.avinas.tempo.desktop

import android.content.Context
import android.os.Environment
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import kotlinx.coroutines.runBlocking
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.dao.DesktopPairingDao
import me.avinas.tempo.data.local.entities.DesktopPairingSession
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.RoomEnrichedMetadataRepository
import me.avinas.tempo.data.repository.RoomListeningRepository
import me.avinas.tempo.data.repository.RoomTrackRepository
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowStatFs
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
class DesktopSatelliteServerTest {

    private class FakePairingDao : DesktopPairingDao {
        var active: DesktopPairingSession? = null
        override suspend fun getActiveSession(): DesktopPairingSession? = active?.takeIf { it.isActive }
        override suspend fun insertOrUpdate(session: DesktopPairingSession) { active = session }
        override suspend fun deactivateAll() { active = active?.copy(isActive = false) }
        override suspend fun updateLastSeen(sessionId: String, timestamp: Long, deviceName: String) {
            active = active?.takeIf { it.id == sessionId }?.copy(lastSeenMs = timestamp, deviceName = deviceName)
        }
        override suspend fun updateToken(sessionId: String, newEncryptedToken: String) {
            active = active?.takeIf { it.id == sessionId }?.let {
                it.copy(authToken = newEncryptedToken, tokenVersion = it.tokenVersion + 1)
            }
        }
    }

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var pairingDao: FakePairingDao
    private lateinit var pairingManager: DesktopPairingManager
    private lateinit var server: DesktopSatelliteServer
    private lateinit var client: OkHttpClient
    private var baseUrl = ""

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ShadowStatFs.registerStats(Environment.getDataDirectory(), 1024 * 1024, 512 * 1024, 512 * 1024)
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        pairingDao = FakePairingDao()
        val resolver = LocalNetworkResolver(context)
        pairingManager = DesktopPairingManager(context, pairingDao, resolver)
        val mdns = DesktopMdnsManager(context, pairingManager, resolver)

        val trackRepo = RoomTrackRepository(
            context,
            database.trackDao(),
            database.trackArtistDao(),
            database.manualContentMarkDao(),
            database.enrichedMetadataDao(),
        )
        val listeningRepo = RoomListeningRepository(
            database.listeningEventDao(),
            database.trackDao(),
            database.manualContentMarkDao(),
            database.enrichedMetadataDao(),
            context,
        )
        val enrichedRepo = RoomEnrichedMetadataRepository(database.enrichedMetadataDao())
        val artistLinking = ArtistLinkingService(
            database.trackDao(),
            database.artistDao(),
            database.trackArtistDao(),
            database.artistAliasDao(),
        )
        val ingestion = DesktopPlayIngestionService(
            context = context,
            pairingManager = pairingManager,
            trackRepository = trackRepo,
            listeningRepository = listeningRepo,
            enrichedMetadataRepository = enrichedRepo,
            artistLinkingService = artistLinking,
            refreshCoordinator = RefreshCoordinator(),
            trackAliasDao = database.trackAliasDao(),
        )

        server = DesktopSatelliteServer(context, pairingManager, ingestion, mdns, resolver)
        server.start(port = 0)
        assertTrue("Ktor CIO server failed to bind", server.isRunning && server.boundPort > 0)
        assertTrue("isRunningFlow should emit true after start", server.isRunningFlow.value)
        baseUrl = "http://127.0.0.1:${server.boundPort}"
        client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        server.stop()
        database.close()
        ShadowStatFs.reset()
    }

    @Test
    fun `ping returns enriched fields, auth refresh rotates token, and plays round-trips encrypted gzip`() = runBlocking {
        val initialToken = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        pairingDao.insertOrUpdate(
            DesktopPairingSession(
                id = "s1",
                authToken = initialToken,
                deviceName = "Test Browser",
                pairedAtMs = System.currentTimeMillis(),
                isActive = true,
            ),
        )

        // 1. Signed GET /api/ping
        val pingHeaders = signHeaders(initialToken, "{}")
        val pingReq = Request.Builder().url("$baseUrl/api/ping").get().apply {
            pingHeaders.forEach { (k, v) -> header(k, v) }
        }.build()
        val pingResp = client.newCall(pingReq).execute()
        assertEquals(200, pingResp.code)
        val pingJson = JSONObject(pingResp.body!!.string())
        assertTrue(pingJson.getBoolean("ok"))
        assertTrue(pingJson.getBoolean("ws"))
        assertEquals(2, pingJson.getInt("protocol_version"))
        assertTrue(pingJson.has("server_time"))
        assertTrue(pingJson.has("addresses"))

        // 2. Signed POST /api/auth/refresh
        val refreshHeaders = signHeaders(initialToken, "{}")
        val refreshReq = Request.Builder()
            .url("$baseUrl/api/auth/refresh")
            .post("{}".toRequestBody("application/json".toMediaType()))
            .apply { refreshHeaders.forEach { (k, v) -> header(k, v) } }
            .build()
        val refreshResp = client.newCall(refreshReq).execute()
        assertEquals(200, refreshResp.code)
        val refreshJson = JSONObject(refreshResp.body!!.string())
        assertTrue(refreshJson.getBoolean("ok"))
        val rotatedToken = refreshJson.getString("next_token")
        assertTrue(rotatedToken != initialToken && rotatedToken.length == 64)

        // 3. Encrypted + gzipped POST /api/plays + encrypted response verification
        val playPayload = JSONObject().apply {
            put("auth_token", rotatedToken)
            put("device_name", "Tempo Stats (Browser)")
            put(
                "plays",
                JSONArray().put(
                    JSONObject().apply {
                        put("title", " Midnight City ")
                        put("artist", "M83")
                        put("album", "Hurry Up, We're Dreaming")
                        put("timestamp_utc", System.currentTimeMillis())
                        put("duration_ms", 243_000L)
                        put("listened_ms", 240_000L)
                        put("source_app", "YouTube Music")
                    },
                ),
            )
        }.toString()

        val encryptedBody = encryptGzipBody(playPayload, rotatedToken)
        val playHeaders = signHeaders(rotatedToken, encryptedBody)
        val playReq = Request.Builder()
            .url("$baseUrl/api/plays")
            .post(encryptedBody.toRequestBody("application/json".toMediaType()))
            .header("X-Tempo-Encrypted", "1")
            .header("X-Tempo-Compressed", "1")
            .apply { playHeaders.forEach { (k, v) -> header(k, v) } }
            .build()
        val playResp = client.newCall(playReq).execute()
        val playRespBody = playResp.body!!.string()
        assertEquals("Unexpected /api/plays response: $playRespBody", 200, playResp.code)
        assertEquals("1", playResp.header("X-Tempo-Encrypted"))
        assertEquals("1", playResp.header("X-Tempo-Compressed"))
        val decryptedResp = decryptGzipBody(playRespBody, rotatedToken)
        val respJson = JSONObject(decryptedResp)
        assertTrue(respJson.getBoolean("ok"))
        assertEquals(1, respJson.getInt("accepted"))
        val events = database.listeningEventDao().getEventsInRange(0L, Long.MAX_VALUE)
        assertEquals(1, events.size)
        assertEquals("desktop:YouTube Music", events[0].source)
    }

    @Test
    fun `ECDH v3 Quick Connect confirm and WebSocket auth + signed ping + now_playing work end-to-end`() {
        // 1. Phone generates Quick Connect v3
        val code = pairingManager.buildQuickConnectCodeV3(port = server.boundPort)
        val payloadJson = String(
            Base64.decode(code.removePrefix("tempo-v3:"), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
            Charsets.UTF_8,
        )
        val phonePubB64 = JSONObject(payloadJson).getString("pub")

        // 2. Browser derives token and POSTs /api/pair/confirm
        val browserKp = EcdhKeyExchange.generateKeyPair()
        val browserPubB64 = EcdhKeyExchange.publicKeyToBase64(browserKp.public)
        val authToken = EcdhKeyExchange.deriveAuthToken(
            EcdhKeyExchange.deriveSharedSecret(browserKp.private, EcdhKeyExchange.base64ToPublicKey(phonePubB64)!!),
        )

        val confirmBody = JSONObject().apply {
            put("client_pub_key", browserPubB64)
            put("device_name", "Firefox Test")
        }.toString()
        val confirmHeaders = signHeaders(authToken, confirmBody)
        val confirmReq = Request.Builder()
            .url("$baseUrl/api/pair/confirm")
            .post(confirmBody.toRequestBody("application/json".toMediaType()))
            .apply { confirmHeaders.forEach { (k, v) -> header(k, v) } }
            .build()
        val confirmResp = client.newCall(confirmReq).execute()
        assertEquals(200, confirmResp.code)
        assertTrue(JSONObject(confirmResp.body!!.string()).getBoolean("ok"))

        // 3. Connect WebSocket /ws, send signed auth, ping -> expect signed pong, send now_playing
        val authOkLatch = CountDownLatch(1)
        val pongLatch = CountDownLatch(1)
        var pongValid = false

        val wsReq = Request.Builder().url("ws://127.0.0.1:${server.boundPort}/ws").build()
        val ws = client.newWebSocket(
            wsReq,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val ts = System.currentTimeMillis() / 1000
                    val authPayload = """{"type":"auth","device_id":"Firefox Test"}"""
                    val sig = hmacHex(authToken, "$authPayload\n$ts")
                    val authMsg = JSONObject().apply {
                        put("type", "auth")
                        put("token", authToken)
                        put("device_id", "Firefox Test")
                        put("sig", sig)
                        put("ts", ts)
                    }.toString()
                    webSocket.send(authMsg)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val obj = JSONObject(text)
                    if (obj.optString("type") == "auth_ok") {
                        authOkLatch.countDown()
                        val ts = System.currentTimeMillis() / 1000
                        val pingPayload = """{"type":"ping","ts":123456}"""
                        val pingSig = hmacHex(authToken, "$pingPayload\n$ts")
                        webSocket.send("""{"payload":$pingPayload,"sig":"$pingSig","ts":$ts}""")

                        val npPayload = """{"type":"now_playing","data":{"title":"Time","artist":"Pink Floyd","album":"DSOTM","sourceApp":"YouTube Music","isPlaying":true}}"""
                        val npSig = hmacHex(authToken, "$npPayload\n$ts")
                        webSocket.send("""{"payload":$npPayload,"sig":"$npSig","ts":$ts}""")
                        return
                    }
                    val payload = obj.optJSONObject("payload")
                    if (payload?.optString("type") == "pong" && payload.optLong("ts") == 123456L) {
                        pongValid = obj.optString("sig").length == 64
                        pongLatch.countDown()
                    }
                }
            },
        )

        assertTrue("Timed out waiting for WS auth_ok", authOkLatch.await(5, TimeUnit.SECONDS))
        assertTrue("Timed out waiting for signed WS pong", pongLatch.await(5, TimeUnit.SECONDS))
        assertTrue(pongValid)

        // Wait briefly for now_playing StateFlow update
        Thread.sleep(150)
        val np = server.liveNowPlaying.value
        assertNotNull(np)
        assertEquals("Time", np!!.title)
        assertEquals("Pink Floyd", np.artist)
        assertTrue(np.isPlaying)
        ws.close(1000, "done")
    }

    @Test
    fun `unpaired server rejects ping battery and sync-stats with not_paired and includes PNA preflight header`() = runBlocking {
        // Ensure no active pairing session exists
        assertEquals(null, pairingManager.getActiveSession())

        for (path in listOf("/api/ping", "/api/battery", "/api/sync-stats")) {
            val req = Request.Builder().url("$baseUrl$path").get().build()
            val resp = client.newCall(req).execute()
            val body = resp.body!!.string()
            assertEquals("Expected 401 for unpaired $path, got ${resp.code}: $body", 401, resp.code)
            val json = JSONObject(body)
            assertEquals("not_paired", json.getString("error"))
            assertTrue("Expected server_time in $body", json.has("server_time"))
        }

        // OPTIONS CORS + Private Network Access preflight
        val preflightReq = Request.Builder()
            .url("$baseUrl/api/ping")
            .method("OPTIONS", null)
            .header("Origin", "chrome-extension://abcdefghijklmnop")
            .header("Access-Control-Request-Private-Network", "true")
            .build()
        val preflightResp = client.newCall(preflightReq).execute()
        assertEquals(200, preflightResp.code)
        assertEquals("chrome-extension://abcdefghijklmnop", preflightResp.header("Access-Control-Allow-Origin"))
        assertEquals("true", preflightResp.header("Access-Control-Allow-Private-Network"))
    }

    @Test
    fun `WebSocket accepts messages with rotated token after auth refresh and Quick Connect confirm is idempotent`() {
        // 1. Concurrent Quick Connect v3 confirm calls with same client_pub_key both succeed
        val code = pairingManager.buildQuickConnectCodeV3(port = server.boundPort)
        val payloadJson = String(
            Base64.decode(code.removePrefix("tempo-v3:"), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
            Charsets.UTF_8,
        )
        val phonePubB64 = JSONObject(payloadJson).getString("pub")
        val browserKp = EcdhKeyExchange.generateKeyPair()
        val browserPubB64 = EcdhKeyExchange.publicKeyToBase64(browserKp.public)
        val authToken = EcdhKeyExchange.deriveAuthToken(
            EcdhKeyExchange.deriveSharedSecret(browserKp.private, EcdhKeyExchange.base64ToPublicKey(phonePubB64)!!),
        )
        val confirmBody = JSONObject().apply {
            put("client_pub_key", browserPubB64)
            put("device_name", "Chrome Dual")
        }.toString()

        val resp1 = client.newCall(
            Request.Builder()
                .url("$baseUrl/api/pair/confirm")
                .post(confirmBody.toRequestBody("application/json".toMediaType()))
                .apply { signHeaders(authToken, confirmBody).forEach { (k, v) -> header(k, v) } }
                .build(),
        ).execute()
        assertEquals(200, resp1.code)

        // Second confirm (simulating concurrent race on 2nd IP of same phone) succeeds cleanly
        val resp2 = client.newCall(
            Request.Builder()
                .url("$baseUrl/api/pair/confirm")
                .post(confirmBody.toRequestBody("application/json".toMediaType()))
                .apply { signHeaders(authToken, confirmBody).forEach { (k, v) -> header(k, v) } }
                .build(),
        ).execute()
        assertEquals(200, resp2.code)

        // 2. Connect WS with initial token, rotate token via HTTP /api/auth/refresh, then send signed WS ping with NEW token
        val authOkLatch = CountDownLatch(1)
        val pongWithNewTokenLatch = CountDownLatch(1)
        var pongSignedWithNewToken = false
        var activeWs: WebSocket? = null
        var rotatedToken = ""

        val wsReq = Request.Builder().url("ws://127.0.0.1:${server.boundPort}/ws").build()
        activeWs = client.newWebSocket(
            wsReq,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val ts = System.currentTimeMillis() / 1000
                    val authPayload = """{"type":"auth","device_id":"Chrome Dual"}"""
                    val sig = hmacHex(authToken, "$authPayload\n$ts")
                    val authMsg = JSONObject().apply {
                        put("type", "auth")
                        put("token", authToken)
                        put("device_id", "Chrome Dual")
                        put("sig", sig)
                        put("ts", ts)
                    }.toString()
                    webSocket.send(authMsg)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val obj = JSONObject(text)
                    if (obj.optString("type") == "auth_ok") {
                        authOkLatch.countDown()
                        return
                    }
                    val payload = obj.optJSONObject("payload")
                    if (payload?.optString("type") == "pong" && payload.optLong("ts") == 987654L) {
                        val sig = obj.optString("sig")
                        val pTs = obj.optLong("ts")
                        val rawPong = """{"type":"pong","ts":987654}"""
                        val expectedSig = hmacHex(rotatedToken, "$rawPong\n$pTs")
                        pongSignedWithNewToken = sig == expectedSig
                        pongWithNewTokenLatch.countDown()
                    }
                }
            },
        )

        assertTrue("Timed out waiting for WS auth_ok", authOkLatch.await(5, TimeUnit.SECONDS))

        val refreshResp = client.newCall(
            Request.Builder()
                .url("$baseUrl/api/auth/refresh")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .apply { signHeaders(authToken, "{}").forEach { (k, v) -> header(k, v) } }
                .build(),
        ).execute()
        assertEquals(200, refreshResp.code)
        rotatedToken = JSONObject(refreshResp.body!!.string()).getString("next_token")
        assertTrue(rotatedToken != authToken && rotatedToken.length == 64)

        // Allow tokenRotationJob to propagate, then send WS ping signed with the NEW rotatedToken
        Thread.sleep(100)
        val ts = System.currentTimeMillis() / 1000
        val pingPayload = """{"type":"ping","ts":987654}"""
        val pingSig = hmacHex(rotatedToken, "$pingPayload\n$ts")
        activeWs.send("""{"payload":$pingPayload,"sig":"$pingSig","ts":$ts}""")

        assertTrue("Timed out waiting for WS pong with rotated token", pongWithNewTokenLatch.await(5, TimeUnit.SECONDS))
        assertTrue("Expected server pong to be signed with rotated token", pongSignedWithNewToken)
        activeWs.close(1000, "done")
    }

    @Test
    fun `isRunningFlow reflects stop and mdns skips empty endpoints cleanly`() {
        val resolver = LocalNetworkResolver(context)
        resolver.startMonitoring()
        val first = resolver.getCachedOrRefresh()
        val second = resolver.getCachedOrRefresh()
        assertEquals(first, second)

        val mdns = DesktopMdnsManager(context, pairingManager, resolver)
        mdns.register(port = server.boundPort, endpointsOverride = emptyList())
        mdns.unregister()
        resolver.stopMonitoring()

        server.stop()
        assertTrue("isRunningFlow should emit false after stop", !server.isRunningFlow.value)
    }

    @Test
    fun `rejects encrypted gzip bomb exceeding decompressed limit with 413 payload_too_large`() = runBlocking {
        val authToken = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"
        pairingDao.insertOrUpdate(
            DesktopPairingSession(
                id = "s-bomb",
                authToken = authToken,
                deviceName = "Bomb Test Browser",
                pairedAtMs = System.currentTimeMillis(),
                isActive = true,
            ),
        )
        val bombPayload = """{"plays":[{"title":"${"A".repeat(2_200_000)}","artist":"B"}]}"""
        val encryptedBomb = encryptGzipBody(bombPayload, authToken)
        assertTrue("Expected compressed body under 512 KB, was ${encryptedBomb.length}", encryptedBomb.length < 512 * 1024)

        val headers = signHeaders(authToken, encryptedBomb)
        val req = Request.Builder()
            .url("$baseUrl/api/plays")
            .post(encryptedBomb.toRequestBody("application/json".toMediaType()))
            .header("X-Tempo-Encrypted", "1")
            .header("X-Tempo-Compressed", "1")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()

        val resp = client.newCall(req).execute()
        val respBody = resp.body!!.string()
        assertEquals("Expected HTTP 413 for gzip bomb, got ${resp.code}: $respBody", 413, resp.code)
        assertEquals("payload_too_large", JSONObject(respBody).getString("error"))
    }

    // -----------------------------------------------------------------------
    // Crypto & Proxy Helpers
    // -----------------------------------------------------------------------

    private fun hmacHex(token: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(token.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun signHeaders(token: String, body: String): Map<String, String> {
        val ts = (System.currentTimeMillis() / 1000).toString()
        val nonce = UUID.randomUUID().toString()
        val sig = hmacHex(token, "$body\n$ts\n$nonce")
        return mapOf(
            "Authorization" to "Bearer $token",
            "X-Tempo-Signature" to sig,
            "X-Tempo-Timestamp" to ts,
            "X-Tempo-Nonce" to nonce,
        )
    }

    private fun deriveAesKey(token: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec("tempo-body-encrypt-v1".toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(token.toByteArray(Charsets.UTF_8))
    }

    private fun encryptGzipBody(plaintext: String, token: String): String {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(plaintext.toByteArray(Charsets.UTF_8)) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(deriveAesKey(token), "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(baos.toByteArray())
        val combined = iv + ct
        return Base64.encodeToString(combined, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun decryptGzipBody(encoded: String, token: String): String {
        val combined = Base64.decode(encoded.trim(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val iv = combined.copyOfRange(0, 12)
        val ct = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(deriveAesKey(token), "AES"), GCMParameterSpec(128, iv))
        val gz = cipher.doFinal(ct)
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(gz)).use { it.copyTo(out) }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
