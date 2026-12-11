package me.avinas.tempo.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkResolverTest {

    @Test
    fun `excludes cellular, loopback, link-local, and down interfaces`() {
        val raw = listOf(
            RawInterfaceAddress("rmnet_data0", "10.123.45.67", isUp = true, isLoopback = false),
            RawInterfaceAddress("ccmni1", "10.200.1.2", isUp = true, isLoopback = false),
            RawInterfaceAddress("lo", "127.0.0.1", isUp = true, isLoopback = true),
            RawInterfaceAddress("wlan0", "169.254.10.20", isUp = true, isLoopback = false),
            RawInterfaceAddress("eth0", "192.168.1.99", isUp = false, isLoopback = false),
            RawInterfaceAddress("wlan0", "192.168.1.42", isUp = true, isLoopback = false),
        )

        val endpoints = LocalNetworkResolver.classifyInterfaces(raw)
        assertEquals(1, endpoints.size)
        assertEquals("192.168.1.42", endpoints[0].ip)
        assertEquals(LocalTransportKind.WIFI, endpoints[0].kind)
    }

    @Test
    fun `classifies wifi, randomized Android 11 hotspot, USB tether, ethernet, and VPN in priority order`() {
        val raw = listOf(
            RawInterfaceAddress("tun0", "100.64.12.5", isUp = true, isLoopback = false),
            RawInterfaceAddress("eth0", "192.168.1.10", isUp = true, isLoopback = false),
            RawInterfaceAddress("rndis0", "192.168.42.129", isUp = true, isLoopback = false),
            RawInterfaceAddress("ap0", "192.168.187.1", isUp = true, isLoopback = false),
            RawInterfaceAddress("wlan0", "192.168.1.42", isUp = true, isLoopback = false),
        )

        val endpoints = LocalNetworkResolver.classifyInterfaces(raw)
        assertEquals(
            listOf(
                LocalTransportKind.WIFI,
                LocalTransportKind.HOTSPOT,
                LocalTransportKind.USB_TETHER,
                LocalTransportKind.ETHERNET,
                LocalTransportKind.VPN_LAN,
            ),
            endpoints.map { it.kind },
        )
        assertEquals("192.168.187.1", endpoints[1].ip)
        assertEquals("192.168.42.129", endpoints[2].ip)
    }

    @Test
    fun `detects swlan0 and wlan1 as hotspot when wlan0 is absent`() {
        val raw = listOf(
            RawInterfaceAddress("swlan0", "192.168.214.1", isUp = true, isLoopback = false),
            RawInterfaceAddress("wlan1", "192.168.43.1", isUp = true, isLoopback = false),
        )

        val endpoints = LocalNetworkResolver.classifyInterfaces(raw)
        assertEquals(2, endpoints.size)
        assertTrue(endpoints.all { it.kind == LocalTransportKind.HOTSPOT })
    }

    @Test
    fun `isRoutableLocalIpv4 validates private and CGNAT ranges only`() {
        assertTrue(LocalNetworkResolver.isRoutableLocalIpv4("192.168.1.42"))
        assertTrue(LocalNetworkResolver.isRoutableLocalIpv4("10.0.0.5"))
        assertTrue(LocalNetworkResolver.isRoutableLocalIpv4("172.20.10.1"))
        assertTrue(LocalNetworkResolver.isRoutableLocalIpv4("100.100.5.5"))
        assertFalse(LocalNetworkResolver.isRoutableLocalIpv4("127.0.0.1"))
        assertFalse(LocalNetworkResolver.isRoutableLocalIpv4("169.254.1.2"))
        assertFalse(LocalNetworkResolver.isRoutableLocalIpv4("8.8.8.8"))
        assertFalse(LocalNetworkResolver.isRoutableLocalIpv4("0.0.0.0"))
    }
}
