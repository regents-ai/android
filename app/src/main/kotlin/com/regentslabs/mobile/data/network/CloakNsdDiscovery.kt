package com.regentslabs.mobile.data.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.qr.LanHostValidator
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class DiscoveredCloakService(
    val serviceName: String,
    val host: String,
    val port: Int,
    val endpointUrl: String,
    val txt: CloakBonjourTxtRecord? = null,
) {
    val displayName: String
        get() = txt?.deviceName?.trim()?.takeIf { it.isNotEmpty() }
            ?: serviceName.trim().ifEmpty { "Cloak Desktop" }

    // Discovery identifies the row. Only the scanned invitation supplies pairing data.
    fun matches(invite: RegentUniversalQR.Payload.CloakPairing): Boolean {
        val fingerprint = txt?.fingerprint
        return if (fingerprint != null && invite.fingerprint != null) {
            fingerprint.equals(invite.fingerprint, ignoreCase = true)
        } else {
            // Older invitations omit the fingerprint. Compare numeric hosts without looking up DNS.
            val endpoint = invite.endpointUrl.toHttpUrlOrNull() ?: return false
            endpoint.port == port && endpoint.host == endpointUrl.toHttpUrlOrNull()?.host
        }
    }
}

/**
 * mDNS / DNS-SD local LAN browser for `_cloak-handoff._tcp.` with TXT record parsing
 * (`v`, `proto`, `device`, `fp`, `ts`, `caps`) matching iOS Bonjour `NWBrowser` discovery.
 */
class CloakNsdDiscovery(context: Context) {

    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val _services = MutableStateFlow<List<DiscoveredCloakService>>(emptyList())
    val services: StateFlow<List<DiscoveredCloakService>> = _services.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val lock = Any()
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val resolved = mutableMapOf<String, DiscoveredCloakService>()
    // Keep the queued service or its current callback. Android can reuse service info across scans.
    private val observations = mutableMapOf<String, Any>()
    private val legacyResolveQueue = ArrayDeque<NsdServiceInfo>()
    private var legacyResolveBusy = false

    fun startDiscovery() {
        val manager = nsdManager ?: return
        synchronized(lock) {
            if (discoveryListener != null) return
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) = Unit

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    synchronized(lock) {
                        if (discoveryListener === this && serviceInfo.serviceName !in observations &&
                            serviceInfo.serviceType.contains("_cloak-handoff")
                        ) {
                            resolveService(manager, serviceInfo)
                        }
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    synchronized(lock) {
                        if (discoveryListener === this) forgetService(serviceInfo.serviceName)
                    }
                }

                override fun onDiscoveryStopped(serviceType: String) = finish()
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = finish()
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = finish()

                private fun finish() {
                    synchronized(lock) {
                        if (discoveryListener === this) clearDiscovery()
                    }
                }
            }
            discoveryListener = listener
            _isScanning.value = true
            runCatching {
                multicastLock = wifiManager?.createMulticastLock("regents_cloak_nsd")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
            runCatching {
                manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure { clearDiscovery() }
        }
    }

    fun stopDiscovery() {
        synchronized(lock) {
            val listener = discoveryListener ?: return
            clearDiscovery()
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
    }

    private fun clearDiscovery() {
        discoveryListener = null
        _isScanning.value = false
        resolved.clear()
        _services.value = emptyList()
        legacyResolveQueue.clear()
        // Android 11–13 cannot cancel an in-flight resolve. Its callback releases the slot.
        val callbacks = observations.values.toList()
        observations.clear()
        callbacks.forEach { unregister(it) }
        runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
        multicastLock = null
    }

    private fun forgetService(name: String) {
        val observation = observations.remove(name)
        if (observation is NsdServiceInfo) legacyResolveQueue.remove(observation)
        unregister(observation)
        if (resolved.remove(name) != null) publishServices()
    }

    private fun unregister(callback: Any?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            callback is NsdManager.ServiceInfoCallback
        ) {
            runCatching { nsdManager?.unregisterServiceInfoCallback(callback) }
        }
    }

    private fun resolveService(manager: NsdManager, info: NsdServiceInfo) {
        val name = info.serviceName
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = remove()
                override fun onServiceInfoCallbackUnregistered() = remove()

                private fun remove() {
                    synchronized(lock) {
                        if (observations.remove(name, this) && resolved.remove(name) != null) publishServices()
                    }
                }

                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    synchronized(lock) {
                        if (observations[name] !== this) return
                        val host = serviceInfo.hostAddresses.mapNotNull { it.hostAddress }
                            .firstOrNull { LanHostValidator.isPrivateLanHost(it.substringBefore('%')) }
                        recordResolved(name, host, serviceInfo)
                    }
                }

                override fun onServiceLost() {
                    synchronized(lock) {
                        if (observations[name] === this) forgetService(name)
                    }
                }
            }
            observations[name] = callback
            runCatching {
                manager.registerServiceInfoCallback(info, appContext.mainExecutor, callback)
            }.onFailure { observations.remove(name, callback) }
        } else {
            observations[name] = info
            legacyResolveQueue.addLast(info)
            if (!legacyResolveBusy) drainLegacyResolveQueue(manager)
        }
    }

    @Suppress("DEPRECATION")
    private fun drainLegacyResolveQueue(manager: NsdManager) {
        legacyResolveBusy = false
        while (legacyResolveQueue.isNotEmpty()) {
            val next = legacyResolveQueue.removeFirst()
            val name = next.serviceName
            val callback = object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = finish(null)
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) = finish(serviceInfo)

                private fun finish(info: NsdServiceInfo?) {
                    synchronized(lock) {
                        if (observations.remove(name, this)) {
                            recordResolved(name, info?.host?.hostAddress, info)
                        }
                        drainLegacyResolveQueue(manager)
                    }
                }
            }
            observations[name] = callback
            legacyResolveBusy = true
            if (runCatching { manager.resolveService(next, callback) }.isSuccess) return
            observations.remove(name)
            legacyResolveBusy = false
        }
    }

    private fun parseTxtAttributes(raw: Map<String, ByteArray?>?): CloakBonjourTxtRecord? {
        if (raw.isNullOrEmpty()) return null
        val mapped = raw.entries.mapNotNull { (k, v) ->
            v?.let { k to it.toString(Charsets.UTF_8) }
        }.toMap()
        return CloakBonjourTxtRecord.parse(mapped)
    }

    private fun recordResolved(name: String, rawHost: String?, info: NsdServiceInfo?) {
        val host = rawHost?.substringBefore('%')?.trim()
        if (info == null || host == null || !LanHostValidator.isPrivateLanHost(host) || info.port !in 1..65535) {
            if (resolved.remove(name) != null) publishServices()
            return
        }
        val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        resolved[name] = DiscoveredCloakService(
            serviceName = name,
            host = host,
            port = info.port,
            endpointUrl = "http://$hostPart:${info.port}",
            txt = parseTxtAttributes(info.attributes),
        )
        publishServices()
    }

    private fun publishServices() {
        _services.value = resolved.values.sortedBy { it.serviceName.lowercase() }
            .distinctBy { it.endpointUrl }
    }

    companion object {
        const val SERVICE_TYPE = "_cloak-handoff._tcp."
    }
}
