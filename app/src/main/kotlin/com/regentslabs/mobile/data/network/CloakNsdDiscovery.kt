package com.regentslabs.mobile.data.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.qr.LanHostValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

data class DiscoveredCloakService(
    val serviceName: String,
    val host: String,
    val port: Int,
    val endpointUrl: String,
    val txt: CloakBonjourTxtRecord? = null,
    val discoveredAtEpochMs: Long = System.currentTimeMillis(),
)

/**
 * mDNS / DNS-SD local LAN browser for `_cloak-handoff._tcp.` with TXT record parsing
 * (`v`, `proto`, `device`, `fp`, `ts`, `caps`) matching iOS Bonjour `NWBrowser` discovery.
 */
class CloakNsdDiscovery(context: Context) {

    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val executor = Executors.newSingleThreadExecutor()

    private val _services = MutableStateFlow<List<DiscoveredCloakService>>(emptyList())
    val services: StateFlow<List<DiscoveredCloakService>> = _services.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun startDiscovery() {
        val manager = nsdManager ?: return
        if (_isScanning.value) return

        runCatching {
            multicastLock = wifiManager?.createMulticastLock("regents_cloak_nsd")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isScanning.value = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_cloak-handoff")) return
                resolveService(manager, serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _services.update { current ->
                    current.filterNot { it.serviceName == serviceInfo.serviceName }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isScanning.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
                stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
            }
        }

        discoveryListener = listener
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isScanning.value = false
            releaseMulticastLock()
        }
    }

    fun stopDiscovery() {
        val manager = nsdManager
        val listener = discoveryListener
        discoveryListener = null
        _isScanning.value = false
        if (manager != null && listener != null) {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        releaseMulticastLock()
    }

    private fun resolveService(manager: NsdManager, info: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                manager.registerServiceInfoCallback(
                    info,
                    executor,
                    object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit

                        override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                            val host = serviceInfo.hostAddresses.firstOrNull()?.hostAddress ?: return
                            val txt = parseTxtAttributes(serviceInfo.attributes)
                            recordResolved(serviceInfo.serviceName, host, serviceInfo.port, txt)
                            runCatching { manager.unregisterServiceInfoCallback(this) }
                        }

                        override fun onServiceLost() = Unit
                        override fun onServiceInfoCallbackUnregistered() = Unit
                    },
                )
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                manager.resolveService(
                    info,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            val host = serviceInfo.host?.hostAddress ?: return
                            val txt = parseTxtAttributes(serviceInfo.attributes)
                            recordResolved(serviceInfo.serviceName, host, serviceInfo.port, txt)
                        }
                    },
                )
            }
        }
    }

    private fun parseTxtAttributes(raw: Map<String, ByteArray?>?): CloakBonjourTxtRecord? {
        if (raw.isNullOrEmpty()) return null
        val mapped = raw.entries.mapNotNull { (k, v) ->
            v?.let { k to it.toString(Charsets.UTF_8) }
        }.toMap()
        return CloakBonjourTxtRecord.parse(mapped)
    }

    private fun recordResolved(name: String, host: String, port: Int, txt: CloakBonjourTxtRecord?) {
        if (!LanHostValidator.isPrivateLanHost(host)) return
        val effectivePort = if (port in 1..65535) port else 17654
        val endpoint = "http://$host:$effectivePort"
        val item = DiscoveredCloakService(
            serviceName = name,
            host = host,
            port = effectivePort,
            endpointUrl = endpoint,
            txt = txt,
        )
        _services.update { current ->
            (current.filterNot { it.serviceName == name || it.endpointUrl == endpoint } + item)
                .sortedBy { it.serviceName.lowercase() }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            multicastLock?.takeIf { it.isHeld }?.release()
        }
        multicastLock = null
    }

    companion object {
        const val SERVICE_TYPE = "_cloak-handoff._tcp."
    }
}
