package me.avinas.tempo.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortPairCodeTest {

    @Test
    fun `192_168_1_42 encodes to exact cross-platform vector 02-AMV and decodes back`() {
        val code = ShortPairCode.encode("192.168.1.42")
        assertEquals("02-AMV", code)
        assertEquals("192.168.1.42", ShortPairCode.decode("02-AMV"))
    }

    @Test
    fun `non-192_168 private and CGNAT IPs round-trip as 8-char codes`() {
        val ips = listOf("10.0.5.99", "172.20.10.1", "100.64.12.34", "192.168.187.1")
        for (ip in ips) {
            val encoded = ShortPairCode.encode(ip)
            assertNotNull("Expected code for $ip", encoded)
            assertEquals(ip, ShortPairCode.decode(encoded!!))
        }
        assertTrue(ShortPairCode.encode("10.0.5.99")!!.matches(Regex("[0-9A-Z]{4}-[0-9A-Z]{4}")))
    }

    @Test
    fun `decode tolerates case, whitespace, missing hyphen, and Crockford O I L aliases`() {
        assertEquals("192.168.1.42", ShortPairCode.decode("o2amv"))
        assertEquals("192.168.1.42", ShortPairCode.decode(" 02 amv "))

        val codeOne = ShortPairCode.encode("192.168.1.1")!!
        val aliased = codeOne.replace('1', 'i').lowercase()
        assertEquals("192.168.1.1", ShortPairCode.decode(aliased))
    }

    @Test
    fun `decode rejects single-char typo via checksum`() {
        assertNull(ShortPairCode.decode("02-AMW"))
        assertNull(ShortPairCode.decode("12-AMV"))
        assertNull(ShortPairCode.decode("02-AM"))
    }

    @Test
    fun `encode rejects public, loopback, and invalid IPs`() {
        assertNull(ShortPairCode.encode("8.8.8.8"))
        assertNull(ShortPairCode.encode("127.0.0.1"))
        assertNull(ShortPairCode.encode("169.254.1.5"))
        assertNull(ShortPairCode.encode("192.168.1.256"))
        assertNull(ShortPairCode.encode("not-an-ip"))
    }
}
