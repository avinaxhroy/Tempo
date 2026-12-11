package me.avinas.tempo.desktop

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.dao.DesktopPairingDao
import me.avinas.tempo.data.local.entities.DesktopPairingSession
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DesktopQuickConnectAndEcdhTest {

    private class FakePairingDao : DesktopPairingDao {
        var active: DesktopPairingSession? = null

        override suspend fun getActiveSession(): DesktopPairingSession? = active?.takeIf { it.isActive }

        override suspend fun insertOrUpdate(session: DesktopPairingSession) {
            active = session
        }

        override suspend fun deactivateAll() {
            active = active?.copy(isActive = false)
        }

        override suspend fun updateLastSeen(sessionId: String, timestamp: Long, deviceName: String) {
            active = active?.takeIf { it.id == sessionId }?.copy(lastSeenMs = timestamp, deviceName = deviceName)
        }

        override suspend fun updateToken(sessionId: String, newEncryptedToken: String) {
            active = active?.takeIf { it.id == sessionId }?.let {
                it.copy(authToken = newEncryptedToken, tokenVersion = it.tokenVersion + 1)
            }
        }
    }

    @Test
    fun `ECDH P-256 key exchange derives identical 64-hex auth token on both sides`() {
        val alice = EcdhKeyExchange.generateKeyPair()
        val bob = EcdhKeyExchange.generateKeyPair()

        val alicePubB64 = EcdhKeyExchange.publicKeyToBase64(alice.public)
        val bobPubB64 = EcdhKeyExchange.publicKeyToBase64(bob.public)

        val aliceParsedBob = EcdhKeyExchange.base64ToPublicKey(bobPubB64)!!
        val bobParsedAlice = EcdhKeyExchange.base64ToPublicKey(alicePubB64)!!

        val aliceSecret = EcdhKeyExchange.deriveSharedSecret(alice.private, aliceParsedBob)
        val bobSecret = EcdhKeyExchange.deriveSharedSecret(bob.private, bobParsedAlice)

        val aliceToken = EcdhKeyExchange.deriveAuthToken(aliceSecret)
        val bobToken = EcdhKeyExchange.deriveAuthToken(bobSecret)

        assertEquals(64, aliceToken.length)
        assertEquals(aliceToken, bobToken)
    }

    @Test
    fun `phone-initiated ECDH Quick Connect v3 completes pairing and generates v2 reconnect code`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dao = FakePairingDao()
        val resolver = LocalNetworkResolver(context)
        val manager = DesktopPairingManager(context, dao, resolver)

        val codeV3 = manager.buildQuickConnectCodeV3(port = 8765)
        assertTrue(codeV3.startsWith("tempo-v3:"))

        val decodedJson = String(
            Base64.decode(codeV3.removePrefix("tempo-v3:"), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
            Charsets.UTF_8,
        )
        val obj = JSONObject(decodedJson)
        assertEquals(3, obj.getInt("v"))
        assertEquals(8765, obj.getInt("port"))
        val phonePubB64 = obj.getString("pub")
        assertTrue(phonePubB64.isNotBlank())

        // Browser side generates its own P-256 keypair and derives the shared auth token
        val browserKp = EcdhKeyExchange.generateKeyPair()
        val browserPubB64 = EcdhKeyExchange.publicKeyToBase64(browserKp.public)
        val expectedToken = EcdhKeyExchange.deriveAuthToken(
            EcdhKeyExchange.deriveSharedSecret(
                browserKp.private,
                EcdhKeyExchange.base64ToPublicKey(phonePubB64)!!,
            ),
        )

        assertEquals(expectedToken, manager.derivePendingEcdhToken(browserPubB64))

        val completed = manager.completePhoneInitiatedEcdhPairing(browserPubB64, "Chrome Linux", "192.168.1.50")
        assertNotNull(completed)
        assertEquals(expectedToken, completed!!.second)
        assertNotNull(dao.getActiveSession())

        // Pending ECDH key is single-use once consumed
        assertNull(manager.derivePendingEcdhToken(browserPubB64))

        // Paired reconnect code v2 carries decrypted token
        val codeV2 = manager.buildReconnectCodeV2(completed.first)
        assertTrue(codeV2.startsWith("tempo-v2:"))
        val v2Obj = JSONObject(
            String(
                Base64.decode(codeV2.removePrefix("tempo-v2:"), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
                Charsets.UTF_8,
            ),
        )
        assertEquals(expectedToken, v2Obj.getString("token"))
    }
}
