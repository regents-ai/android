package com.regentslabs.mobile.data.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.security.LanHostValidator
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
    val alternateHosts: Set<String> = emptySet(),
) {
    val displayName: String
        get() = txt?.deviceName?.trim()?.takeIf { it.isNotEmpty() }
            ?: serviceName.trim().ifEmpty { "Cloak Desktop" }

    // Discovery identifies the row. Only the scanned invitation supplies pairing data.
    fun matches(invite: RegentUniversalQR.Payload.CloakPairing): Boolean {
        val fingerprint = txt?.fingerprint?.trim()?.takeIf { it.isNotEmpty() }
        val inviteFingerprint = invite.fingerprint?.trim()?.takeIf { it.isNotEmpty() }
        if (fingerprint != null && inviteFingerprint != null) {
            return fingerprint.equals(inviteFingerprint, ignoreCase = true)
        }

        // Older invitations omit the fingerprint. Match Tailscale origin when advertised in TXT,
        // or compare normalized scheme + canonical numeric LAN host + port without DNS lookup.
        val advertisedTailscale = txt?.tailscaleOrigin?.toHttpUrlOrNull()
        if (advertisedTailscale != null) {
            val inviteTailscaleCandidates = listOfNotNull(
                invite.tailscaleUrl?.toHttpUrlOrNull(),
                invite.endpointUrl.toHttpUrlOrNull()?.takeIf { it.scheme.equals("https", ignoreCase = true) },
            )
            if (inviteTailscaleCandidates.any {
                    it.scheme.equals(advertisedTailscale.scheme, ignoreCase = true) &&
                        it.host.equals(advertisedTailscale.host, ignoreCase = true) &&
                        it.port == advertisedTailscale.port
                }
            ) {
                return true
            }
        }

        val inviteEndpoint = invite.endpointUrl.toHttpUrlOrNull() ?: return false
        val serviceEndpoint = endpointUrl.toHttpUrlOrNull() ?: return false
        if (!inviteEndpoint.scheme.equals(serviceEndpoint.scheme, ignoreCase = true)) return false
        if (inviteEndpoint.port != port || serviceEndpoint.port != port) return false

        val candidateHosts = buildSet {
            add(serviceEndpoint.host.lowercase())
            canonicalLanHost(host, port)?.let(::add)
            alternateHosts.forEach { alt -> canonicalLanHost(alt, port)?.let(::add) }
        }
        return inviteEndpoint.host.lowercase() in candidateHosts
    }

    private fun canonicalLanHost(rawHost: String, servicePort: Int): String? {
        val clean = rawHost.substringBefore('%').trim().removeSurrounding("[", "]")
        if (clean.isEmpty()) return null
        val hostPart = if (clean.contains(':')) "[$clean]" else clean
        return "http://$hostPart:$servicePort".toHttpUrlOrNull()?.host?.lowercase()
    }
}

/**
 * mDNS / DNS-SD local LAN browser for `_cloak-handoff._tcp.` with TXT record parsing
 * (`v`, `proto`, `device`, `fp`, `ts`, `caps`) matching iOS Bonjour `NWBrowser` discovery.
 */
class CloakNsdDiscovery(context: Context) {

    private data class DetachedResources(
        val listener: NsdManager.DiscoveryListener? = null,
        val callbacks: List<Any> = emptyList(),
        val multicastLock: WifiManager.MulticastLock? = null,
    )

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
        val listener = synchronized(lock) {
            if (discoveryListener != null) return
            val created = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) = Unit

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!serviceInfo.serviceType.contains("_cloak-handoff")) return
                    resolveService(manager, this, serviceInfo)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    val toUnregister = synchronized(lock) {
                        if (discoveryListener === this) forgetServiceLocked(serviceInfo.serviceName) else null
                    }
                    unregister(toUnregister)
                }

                override fun onDiscoveryStopped(serviceType: String) = finish()
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = finish()
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = finish()

                private fun finish() {
                    val detached = synchronized(lock) {
                        if (discoveryListener === this) clearDiscoveryLocked() else null
                    }
                    releaseDetached(detached)
                }
            }
            discoveryListener = created
            _isScanning.value = true
            created
        }

        // Acquire Wi-Fi multicast lock and start NSD strictly outside `synchronized(lock)` to avoid lock inversion.
        val acquiredLock = runCatching {
            wifiManager?.createMulticastLock("regents_cloak_nsd")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        if (acquiredLock != null) {
            val keepLock = synchronized(lock) {
                if (discoveryListener === listener) {
                    multicastLock = acquiredLock
                    true
                } else {
                    false
                }
            }
            if (!keepLock) {
                runCatching { if (acquiredLock.isHeld) acquiredLock.release() }
            }
        }

        // Avoid registering a stale listener if `stopDiscovery()` already raced while acquiring the multicast lock.
        if (synchronized(lock) { discoveryListener !== listener }) return

        val started = runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }
        if (started.isFailure) {
            val detached = synchronized(lock) {
                if (discoveryListener === listener) clearDiscoveryLocked() else null
            }
            releaseDetached(detached)
            return
        }

        // If `stopDiscovery()` raced before `discoverServices` registered, stop the stale listener now.
        val stoppedWhileStarting = synchronized(lock) { discoveryListener !== listener }
        if (stoppedWhileStarting) {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
    }

    fun stopDiscovery() {
        val detached = synchronized(lock) {
            if (discoveryListener == null) return
            clearDiscoveryLocked()
        }
        releaseDetached(detached)
        detached.listener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
    }

    private fun clearDiscoveryLocked(): DetachedResources {
        val listener = discoveryListener
        discoveryListener = null
        _isScanning.value = false
        resolved.clear()
        _services.value = emptyList()
        legacyResolveQueue.clear()
        // Android 11–13 cannot cancel an in-flight resolve. Its callback releases the slot.
        val callbacks = observations.values.toList()
        observations.clear()
        val mLock = multicastLock
        multicastLock = null
        return DetachedResources(listener = listener, callbacks = callbacks, multicastLock = mLock)
    }

    private fun releaseDetached(detached: DetachedResources?) {
        if (detached == null) return
        detached.callbacks.forEach { unregister(it) }
        runCatching { detached.multicastLock?.takeIf { it.isHeld }?.release() }
    }

    private fun forgetServiceLocked(name: String): Any? {
        val observation = observations.remove(name)
        if (observation is NsdServiceInfo) legacyResolveQueue.remove(observation)
        if (resolved.remove(name) != null) publishServicesLocked()
        return observation
    }

    private fun unregister(callback: Any?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            callback is NsdManager.ServiceInfoCallback
        ) {
            runCatching { nsdManager?.unregisterServiceInfoCallback(callback) }
        }
    }

    private fun resolveService(
        manager: NsdManager,
        owner: NsdManager.DiscoveryListener,
        info: NsdServiceInfo,
    ) {
        val name = info.serviceName
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val callback = synchronized(lock) {
                if (discoveryListener !== owner || name in observations) return
                val created = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = remove()
                    override fun onServiceInfoCallbackUnregistered() = remove()

                    private fun remove() {
                        synchronized(lock) {
                            if (observations.remove(name, this) && resolved.remove(name) != null) {
                                publishServicesLocked()
                            }
                        }
                    }

                    override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                        val validHosts = serviceInfo.hostAddresses
                            .mapNotNull { it.hostAddress?.substringBefore('%')?.trim() }
                            .filter { LanHostValidator.isPrivateLanHost(it) }
                        synchronized(lock) {
                            if (observations[name] !== this) return
                            recordResolvedLocked(name, validHosts, serviceInfo)
                        }
                    }

                    override fun onServiceLost() {
                        val toUnregister = synchronized(lock) {
                            if (observations[name] === this) forgetServiceLocked(name) else null
                        }
                        unregister(toUnregister)
                    }
                }
                observations[name] = created
                created
            }

            val registered = runCatching {
                manager.registerServiceInfoCallback(info, appContext.mainExecutor, callback)
            }
            if (registered.isFailure) {
                synchronized(lock) { observations.remove(name, callback) }
                return
            }

            // If discovery stopped or service was lost while registering, immediately unregister outside `lock`.
            val stillObserved = synchronized(lock) { observations[name] === callback }
            if (!stillObserved) {
                unregister(callback)
            }
        } else {
            val shouldDrain = synchronized(lock) {
                if (discoveryListener !== owner || name in observations) return
                observations[name] = info
                legacyResolveQueue.addLast(info)
                if (legacyResolveBusy) {
                    false
                } else {
                    legacyResolveBusy = true
                    true
                }
            }
            if (shouldDrain) {
                drainLegacyResolveQueue(manager)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun drainLegacyResolveQueue(manager: NsdManager) {
        while (true) {
            val nextPair = synchronized(lock) {
                if (legacyResolveQueue.isEmpty()) {
                    legacyResolveBusy = false
                    return
                }
                val next = legacyResolveQueue.removeFirst()
                val name = next.serviceName
                val callback = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = finish(null)
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) = finish(serviceInfo)

                    private fun finish(info: NsdServiceInfo?) {
                        synchronized(lock) {
                            if (observations.remove(name, this)) {
                                val resolvedHost = info?.host?.hostAddress?.substringBefore('%')?.trim()
                                    ?.takeIf { LanHostValidator.isPrivateLanHost(it) }
                                recordResolvedLocked(name, listOfNotNull(resolvedHost), info)
                            }
                        }
                        drainLegacyResolveQueue(manager)
                    }
                }
                observations[name] = callback
                legacyResolveBusy = true
                Triple(name, next, callback)
            }

            val (name, next, callback) = nextPair
            if (runCatching { manager.resolveService(next, callback) }.isSuccess) return
            synchronized(lock) {
                observations.remove(name, callback)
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

    private fun recordResolvedLocked(name: String, rawHosts: List<String>, info: NsdServiceInfo?) {
        val cleanedHosts = rawHosts
            .map { it.substringBefore('%').trim() }
            .filter { LanHostValidator.isPrivateLanHost(it) }
            .distinct()
        // Prefer IPv4 for display & primary LAN URL when a desktop advertises both IPv4 and IPv6.
        val host = cleanedHosts.firstOrNull { !it.contains(':') } ?: cleanedHosts.firstOrNull()
        if (info == null || host == null || info.port !in 1..65535) {
            if (resolved.remove(name) != null) publishServicesLocked()
            return
        }
        val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        resolved[name] = DiscoveredCloakService(
            serviceName = name,
            host = host,
            port = info.port,
            endpointUrl = "http://$hostPart:${info.port}",
            txt = parseTxtAttributes(info.attributes),
            alternateHosts = cleanedHosts.filterNot { it == host }.toSet(),
        )
        publishServicesLocked()
    }

    private fun publishServicesLocked() {
        _services.value = resolved.values.sortedBy { it.serviceName.lowercase() }
            .distinctBy { it.endpointUrl }
    }

    companion object {
        const val SERVICE_TYPE = "_cloak-handoff._tcp."
    }
}
