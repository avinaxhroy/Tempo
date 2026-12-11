package me.avinas.tempo.desktop

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface
import javax.inject.Inject
import javax.inject.Singleton

enum class LocalTransportKind(val label: String, val wireName: String) {
    WIFI("Wi-Fi", "wifi"),
    HOTSPOT("Hotspot", "hotspot"),
    USB_TETHER("USB", "usb"),
    ETHERNET("LAN", "ethernet"),
    OTHER_LAN("LAN", "lan"),
    VPN_LAN("VPN", "vpn"),
}

data class LocalEndpoint(
    val ip: String,
    val interfaceName: String,
    val kind: LocalTransportKind,
    val priority: Int,
)

internal data class RawInterfaceAddress(
    val interfaceName: String,
    val ip: String,
    val isUp: Boolean,
    val isLoopback: Boolean,
)

@Singleton
class LocalNetworkResolver @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    companion object {
        private const val TAG = "LocalNetworkResolver"

        private val EXCLUDED_PREFIXES = listOf(
            "rmnet", "ccmni", "pdp", "wwan", "clat", "v4-rmnet", "dummy", "lo", "sit", "ip6tnl",
        )
        private val HOTSPOT_PREFIXES = listOf("ap", "swlan", "softap", "uap")
        private val WIFI_PREFIXES = listOf("wlan", "wifi")
        private val USB_PREFIXES = listOf("rndis", "usb", "ncm")
        private val ETHERNET_PREFIXES = listOf("eth", "en")
        private val VPN_PREFIXES = listOf("tun", "tap", "wg", "ppp", "tailscale")

        /**
         * Pure classification function so unit tests can verify Wi-Fi, Android 11+ randomized
         * hotspots (`ap*`/`swlan*`/`wlan1`), USB tethering (`rndis0`/`usb0`), Ethernet (`eth0`),
         * and cellular interface exclusion without Android framework mocks.
         */
        internal fun classifyInterfaces(raw: List<RawInterfaceAddress>): List<LocalEndpoint> {
            val byIp = LinkedHashMap<String, LocalEndpoint>()

            for (entry in raw) {
                if (!entry.isUp || entry.isLoopback) continue
                val iface = entry.interfaceName.trim().lowercase()
                if (iface.isBlank()) continue
                if (EXCLUDED_PREFIXES.any { iface.startsWith(it) }) continue

                val ip = entry.ip.trim()
                if (!isRoutableLocalIpv4(ip)) continue

                val (kind, priority) = classifyKind(iface)
                val existing = byIp[ip]
                if (existing == null || priority < existing.priority) {
                    byIp[ip] = LocalEndpoint(
                        ip = ip,
                        interfaceName = entry.interfaceName,
                        kind = kind,
                        priority = priority,
                    )
                }
            }

            return byIp.values.sortedWith(
                compareBy<LocalEndpoint>({ it.priority }, { it.interfaceName }, { it.ip }),
            )
        }

        private fun classifyKind(ifaceLower: String): Pair<LocalTransportKind, Int> {
            // Secondary Wi-Fi interfaces like wlan1/wlan2 on Android are typically SoftAP hotspots.
            if (ifaceLower == "wlan1" || ifaceLower == "wlan2" || HOTSPOT_PREFIXES.any { ifaceLower.startsWith(it) }) {
                return LocalTransportKind.HOTSPOT to 2
            }
            if (WIFI_PREFIXES.any { ifaceLower.startsWith(it) }) {
                return LocalTransportKind.WIFI to 1
            }
            if (USB_PREFIXES.any { ifaceLower.startsWith(it) }) {
                return LocalTransportKind.USB_TETHER to 3
            }
            if (ETHERNET_PREFIXES.any { ifaceLower.startsWith(it) }) {
                return LocalTransportKind.ETHERNET to 4
            }
            if (VPN_PREFIXES.any { ifaceLower.startsWith(it) }) {
                return LocalTransportKind.VPN_LAN to 6
            }
            return LocalTransportKind.OTHER_LAN to 5
        }

        internal fun isRoutableLocalIpv4(ip: String): Boolean {
            val parts = ip.split('.')
            if (parts.size != 4) return false
            val octets = IntArray(4)
            for (i in 0..3) {
                val n = parts[i].toIntOrNull() ?: return false
                if (n < 0 || n > 255) return false
                octets[i] = n
            }
            // Reject unspecified, loopback, link-local (169.254.x.x), multicast/reserved
            if (octets[0] == 0 || octets[0] == 127 || octets[0] >= 224) return false
            if (octets[0] == 169 && octets[1] == 254) return false

            val isRfc1918 =
                octets[0] == 10 ||
                    (octets[0] == 172 && octets[1] in 16..31) ||
                    (octets[0] == 192 && octets[1] == 168)
            // CGNAT 100.64.0.0/10 (used by Tailscale / mesh VPNs & some tethers)
            val isCgnat = octets[0] == 100 && octets[1] in 64..127
            return isRfc1918 || isCgnat
        }
    }

    private val _endpoints = MutableStateFlow<List<LocalEndpoint>>(emptyList())
    val endpoints: StateFlow<List<LocalEndpoint>> = _endpoints.asStateFlow()

    @Volatile
    private var monitoring = false
    @Volatile
    private var hasRefreshedOnce = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var tetherReceiver: BroadcastReceiver? = null

    fun getCachedOrRefresh(): List<LocalEndpoint> {
        if (monitoring && hasRefreshedOnce) {
            return _endpoints.value
        }
        return refreshNow()
    }

    private fun isPureCellular(cm: ConnectivityManager, network: Network): Boolean {
        val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    fun refreshNow(): List<LocalEndpoint> {
        val raw = mutableListOf<RawInterfaceAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val isUp = runCatching { iface.isUp }.getOrDefault(false)
                val isLoopback = runCatching { iface.isLoopback }.getOrDefault(false)
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        raw.add(
                            RawInterfaceAddress(
                                interfaceName = iface.name.orEmpty(),
                                ip = host,
                                isUp = isUp,
                                isLoopback = isLoopback,
                            ),
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to enumerate network interfaces", e)
        }

        val classified = classifyInterfaces(raw)
        hasRefreshedOnce = true
        if (classified != _endpoints.value) {
            _endpoints.value = classified
        }
        return classified
    }

    @Synchronized
    fun startMonitoring() {
        refreshNow()
        if (monitoring) return
        monitoring = true

        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                val cb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (!isPureCellular(cm, network)) {
                            refreshNow()
                        }
                    }

                    override fun onLost(network: Network) {
                        refreshNow()
                    }

                    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                        if (!isPureCellular(cm, network)) {
                            refreshNow()
                        }
                    }
                }
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                    .build()
                cm.registerNetworkCallback(request, cb)
                networkCallback = cb
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not register ConnectivityManager callback", e)
        }

        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    refreshNow()
                }
            }
            val filter = IntentFilter().apply {
                addAction("android.net.wifi.WIFI_AP_STATE_CHANGED")
                addAction("android.net.conn.TETHER_STATE_CHANGED")
                addAction("android.hardware.usb.action.USB_STATE")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            tetherReceiver = receiver
        } catch (e: Exception) {
            Log.w(TAG, "Could not register tether state receiver", e)
        }
    }

    @Synchronized
    fun stopMonitoring() {
        if (!monitoring) return
        monitoring = false
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            networkCallback?.let { cm?.unregisterNetworkCallback(it) }
        } catch (_: Exception) { /* ignore */ }
        networkCallback = null

        try {
            tetherReceiver?.let { context.unregisterReceiver(it) }
        } catch (_: Exception) { /* ignore */ }
        tetherReceiver = null
    }
}
