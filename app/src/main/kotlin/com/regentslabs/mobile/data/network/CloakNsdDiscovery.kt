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

    private val lock = Any()
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val activeInfoCallbacks = mutableListOf<Any>()
    private val legacyResolveQueue = ArrayDeque<NsdServiceInfo>()
    private var legacyResolveBusy = false

    fun startDiscovery() {
        val manager = nsdManager ?: return
        val listener: NsdManager.DiscoveryListener
        synchronized(lock) {
            // C13: Prevent duplicate concurrent NSD listeners from leaking on rapid startDiscovery() calls.
            if (discoveryListener != null) return
            _isScanning.value = true
            runCatching {
                multicastLock = wifiManager?.createMulticastLock("regents_cloak_nsd")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
            listener = object : NsdManager.DiscoveryListener {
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
        }
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            synchronized(lock) {
                if (discoveryListener === listener) discoveryListener = null
            }
            _isScanning.value = false
            releaseMulticastLock()
        }
    }

    fun stopDiscovery() {
        val manager = nsdManager
        val listener: NsdManager.DiscoveryListener?
        val callbacks: List<Any>
        synchronized(lock) {
            listener = discoveryListener
            discoveryListener = null
            callbacks = activeInfoCallbacks.toList()
            activeInfoCallbacks.clear()
            legacyResolveQueue.clear()
            legacyResolveBusy = false
        }
        _isScanning.value = false
        if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            callbacks.forEach { cb ->
                if (cb is NsdManager.ServiceInfoCallback) {
                    runCatching { manager.unregisterServiceInfoCallback(cb) }
                }
            }
        }
        if (manager != null && listener != null) {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        releaseMulticastLock()
    }

    private fun resolveService(manager: NsdManager, info: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    synchronized(lock) { activeInfoCallbacks.remove(this) }
                }

                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.hostAddresses.firstOrNull()?.hostAddress ?: return
                    val txt = parseTxtAttributes(serviceInfo.attributes)
                    recordResolved(serviceInfo.serviceName, host, serviceInfo.port, txt)
                    synchronized(lock) { activeInfoCallbacks.remove(this) }
                    runCatching { manager.unregisterServiceInfoCallback(this) }
                }

                override fun onServiceLost() = Unit
                override fun onServiceInfoCallbackUnregistered() {
                    synchronized(lock) { activeInfoCallbacks.remove(this) }
                }
            }
            synchronized(lock) { activeInfoCallbacks.add(cb) }
            runCatching {
                manager.registerServiceInfoCallback(info, executor, cb)
            }.onFailure {
                synchronized(lock) { activeInfoCallbacks.remove(cb) }
            }
        } else {
            // C13: On Android <= 13, NsdManager.resolveService rejects concurrent calls with FAILURE_ALREADY_ACTIVE; serialize via queue.
            synchronized(lock) {
                legacyResolveQueue.addLast(info)
                if (legacyResolveBusy) return
                legacyResolveBusy = true
            }
            drainLegacyResolveQueue(manager)
        }
    }

    private fun drainLegacyResolveQueue(manager: NsdManager) {
        val next = synchronized(lock) {
            if (legacyResolveQueue.isEmpty()) {
                legacyResolveBusy = false
                return
            }
            legacyResolveQueue.removeFirst()
        }
        @Suppress("DEPRECATION")
        runCatching {
            manager.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        drainLegacyResolveQueue(manager)
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val host = serviceInfo.host?.hostAddress
                        if (host != null) {
                            val txt = parseTxtAttributes(serviceInfo.attributes)
                            recordResolved(serviceInfo.serviceName, host, serviceInfo.port, txt)
                        }
                        drainLegacyResolveQueue(manager)
                    }
                },
            )
        }.onFailure {
            drainLegacyResolveQueue(manager)
        }
    }

    private fun parseTxtAttributes(raw: Map<String, ByteArray?>?): CloakBonjourTxtRecord? {
        if (raw.isNullOrEmpty()) return null
        val mapped = raw.entries.mapNotNull { (k, v) ->
            v?.let { k to it.toString(Charsets.UTF_8) }
        }.toMap()
        return CloakBonjourTxtRecord.parse(mapped)
    }

    private fun recordResolved(name: String, rawHost: String, port: Int, txt: CloakBonjourTxtRecord?) {
        // C13: Strip IPv6 zone ID (e.g. %wlan0) and wrap IPv6 literals in brackets for valid RFC 3986 URLs.
        val host = rawHost.substringBefore('%').trim()
        if (!LanHostValidator.isPrivateLanHost(host)) return
        val effectivePort = if (port in 1..65535) port else 17654
        val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        val endpoint = "http://$hostPart:$effectivePort"
        val now = System.currentTimeMillis()
        val item = DiscoveredCloakService(
            serviceName = name,
            host = host,
            port = effectivePort,
            endpointUrl = endpoint,
            txt = txt,
            discoveredAtEpochMs = now,
        )
        _services.update { current ->
            val fresh = current.filter {
                it.serviceName != name &&
                    it.endpointUrl != endpoint &&
                    (now - it.discoveredAtEpochMs) < STALE_SERVICE_TTL_MS
            }
            (fresh + item).sortedBy { it.serviceName.lowercase() }
        }
    }

    private fun releaseMulticastLock() {
        synchronized(lock) {
            runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
            multicastLock = null
        }
    }

    companion object {
        const val SERVICE_TYPE = "_cloak-handoff._tcp."
        private const val STALE_SERVICE_TTL_MS = 5 * 60 * 1_000L
    }
}
