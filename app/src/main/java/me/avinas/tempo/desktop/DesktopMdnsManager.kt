package me.avinas.tempo.desktop

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DesktopMdnsManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val pairingManager: DesktopPairingManager,
    private val localNetworkResolver: LocalNetworkResolver,
) {
    companion object {
        private const val TAG = "DesktopMdnsManager"
        private const val SERVICE_TYPE = "_tempo._tcp."
        private const val SERVICE_NAME = "Tempo-Phone"
    }

    private val nsdManager: NsdManager by lazy {
        context.getSystemService(Context.NSD_SERVICE) as NsdManager
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var networkWatchJob: Job? = null
    @Volatile
    private var activePort: Int = DesktopPairingManager.SERVER_PORT

    @Volatile
    private var desiredRegistered = false
    @Volatile
    private var lastRegisteredIps: List<String> = emptyList()
    @Volatile
    private var isRegistered = false
    @Volatile
    private var activeListener: NsdManager.RegistrationListener? = null

    private fun createListener(): NsdManager.RegistrationListener =
        object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                if (activeListener === this) {
                    Log.i(TAG, "mDNS service registered: ${serviceInfo.serviceName}")
                    isRegistered = true
                }
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(TAG, "mDNS registration failed (error=$errorCode)")
                if (activeListener === this) {
                    isRegistered = false
                    activeListener = null
                }
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "mDNS service unregistered")
                if (activeListener === this) {
                    isRegistered = false
                }
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(TAG, "mDNS unregistration failed (error=$errorCode)")
            }
        }

    @Synchronized
    private fun unregisterServiceOnly() {
        val listener = activeListener ?: return
        activeListener = null
        isRegistered = false
        try {
            nsdManager.unregisterService(listener)
            Log.i(TAG, "Unregistering mDNS service")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to unregister mDNS service", e)
        }
    }

    @Synchronized
    fun register(
        port: Int = DesktopPairingManager.SERVER_PORT,
        endpointsOverride: List<LocalEndpoint>? = null,
    ) {
        desiredRegistered = true
        activePort = port
        startNetworkWatcher()

        val endpoints = endpointsOverride ?: localNetworkResolver.getCachedOrRefresh()
        val currentIps = endpoints.map { it.ip }
        if (currentIps.isEmpty()) {
            if (isRegistered) {
                unregisterServiceOnly()
            }
            lastRegisteredIps = emptyList()
            Log.d(TAG, "Skipping mDNS registration — no local Wi-Fi/LAN endpoints available")
            return
        }

        if (isRegistered && activePort == port && lastRegisteredIps == currentIps) {
            return
        }

        activeListener?.let { prev ->
            try {
                nsdManager.unregisterService(prev)
            } catch (_: Exception) { /* wasn't registered */ }
            activeListener = null
            isRegistered = false
        }

        val primaryIp = endpoints.firstOrNull()?.ip ?: pairingManager.getLocalIpAddress()

        val serviceInfo = NsdServiceInfo().apply {
            serviceName = SERVICE_NAME
            serviceType = SERVICE_TYPE
            setPort(port)

            if (primaryIp.isNotBlank() && primaryIp != "0.0.0.0") {
                setAttribute("ip", primaryIp)
            }
            setAttribute("ips", endpoints.take(4).joinToString(",") { it.ip })
            setAttribute("ws", "1")
            setAttribute("v", "2")
            setAttribute("device", Build.MODEL)
        }

        val listener = createListener()
        activeListener = listener
        lastRegisteredIps = currentIps
        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
            Log.i(TAG, "Registering mDNS service on port $port with IP $primaryIp")
        } catch (e: Exception) {
            activeListener = null
            lastRegisteredIps = emptyList()
            Log.e(TAG, "Failed to register mDNS service", e)
        }
    }

    @Synchronized
    fun unregister() {
        desiredRegistered = false
        lastRegisteredIps = emptyList()
        networkWatchJob?.cancel()
        networkWatchJob = null
        unregisterServiceOnly()
    }

    private fun startNetworkWatcher() {
        if (networkWatchJob?.isActive == true) return
        networkWatchJob = scope.launch {
            localNetworkResolver.endpoints.drop(1).collectLatest { list ->
                if (!desiredRegistered) return@collectLatest
                if (list.isEmpty()) {
                    if (isRegistered) {
                        unregisterServiceOnly()
                    }
                    lastRegisteredIps = emptyList()
                    return@collectLatest
                }
                delay(1_500L)
                if (!desiredRegistered) return@collectLatest
                Log.d(TAG, "Local network endpoints changed (${list.joinToString { it.ip }}) — refreshing mDNS")
                register(activePort, endpointsOverride = list)
            }
        }
    }
}