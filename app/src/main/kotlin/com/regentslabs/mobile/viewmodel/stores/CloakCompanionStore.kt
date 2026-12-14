package com.regentslabs.mobile.viewmodel.stores

import android.os.Build
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.CloudSpriteMachine
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.MachineDirectoryPolicy
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.data.network.DiscoveredCloakService
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentApprovalTarget
import com.regentslabs.mobile.viewmodel.RegentsUiEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Owns Cloak Desktop Companion v2: LAN mDNS discovery, pairing, 5-rail HMAC wallet summary,
 * `.cloakvault` Recovery Guardian, bidirectional transcript handoff, remote biometric approvals,
 * and private desktop screenshot search (mirroring iOS `CloakCompanionStore.swift`).
 */
class CloakCompanionStore(
    private val host: RegentsStoreHost,
    private val onPersistImportedThread: suspend (ChatThread) -> Unit,
) {
    private val pairingGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var refreshJob: kotlinx.coroutines.Job? = null
    private var confirmationPollJob: kotlinx.coroutines.Job? = null
    private val inFlightRoamProbes = ConcurrentHashMap.newKeySet<String>()

    private fun formatLockedOrError(device: CloakPairedDevice, err: Throwable, fallback: String): String =
        if (host.state.isCloakLockedToLocalOnly && CloakCompanionClient.isConnectivityFailure(err)) {
            "${device.deviceName} is Locked to Local Only — switch Security Profile on desktop to reconnect."
        } else {
            fallback
        }

    fun startLanDiscovery() {
        host.container.cloakNsdDiscovery.startDiscovery()
    }

    fun stopLanDiscovery() {
        host.container.cloakNsdDiscovery.stopDiscovery()
    }

    fun clearScannerHint() {
        host.updateState { it.copy(pendingPairDesktopHint = null) }
    }

    /**
     * Handles tapping a nearby NSD-discovered Cloak Desktop row:
     * - If already paired (matched by fingerprint), switches to it and runs verified IP roaming.
     * - If unpaired, opens the computer-targeted QR scanner (`ScanCloak`) so `targetComputer.matches(invite)`
     *   enforces pairing to the chosen desktop while also showing its name and LAN endpoint hint.
     */
    fun tapDiscoveredCloakService(service: DiscoveredCloakService) {
        val peerLabel = service.displayName
        val discoveredFp = service.txt?.fingerprint?.trim()?.lowercase(Locale.US)
        val currentDevices = host.state.preferences.pairedCloakDevices
        val existingPaired = discoveredFp?.let { fp ->
            currentDevices.firstOrNull {
                it.fingerprint?.trim()?.lowercase(Locale.US) == fp
            }
        }
        if (existingPaired != null) {
            switchActiveCloakDesktop(existingPaired.deviceId)
            reconcileDiscoveredServices(listOf(service))
            host.postSnackbar("Switched active desktop to ${existingPaired.deviceName}")
            return
        }
        if (currentDevices.size >= CloakPairedDevice.MAX_PAIRED_DEVICES) {
            host.postSnackbar(
                "Maximum of ${CloakPairedDevice.MAX_PAIRED_DEVICES} paired Cloak Desktops reached. Unpair one to add another."
            )
            return
        }
        host.updateState {
            it.copy(
                pendingPairDesktopHint = "Open Pair Mobile on $peerLabel (${service.endpointUrl}) to scan its QR",
                activeModal = ActiveModalSheet.ScanCloak(service),
            )
        }
    }

    /**
     * Cryptographically verifies candidate LAN / Tailscale endpoints from NSD/mDNS broadcasts
     * via `GET /v1/probe` (challenge nonce + key ID prefix + HMAC-SHA256, NEVER sending the bearer
     * token) before adopting any roamed IP/origin into a paired desktop record.
     */
    fun reconcileDiscoveredServices(services: List<DiscoveredCloakService>) {
        if (services.isEmpty()) return
        val pairedList = host.state.preferences.pairedCloakDevices
        if (pairedList.isEmpty()) return
        val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY

        for (svc in services) {
            val discoveredFp = svc.txt?.fingerprint?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: continue
            val matched = pairedList.firstOrNull {
                it.fingerprint?.trim()?.lowercase(Locale.US) == discoveredFp
            } ?: continue

            val candidateLan = svc.endpointUrl.trim().trimEnd('/')
            val currentLan = matched.endpointUrl.trim().trimEnd('/')
            val lanChanged = candidateLan.isNotEmpty() && !candidateLan.equals(currentLan, ignoreCase = true)

            val candidateTs = svc.txt.tailscaleOrigin?.trim()?.trimEnd('/')
            val currentTs = matched.tailscaleUrl?.trim()?.trimEnd('/')
            val tsChanged = allowTailscale &&
                !candidateTs.isNullOrEmpty() &&
                !candidateTs.equals(currentTs, ignoreCase = true)

            if (!lanChanged && !tsChanged) continue

            val probeKey = "${matched.deviceId}|$candidateLan|${candidateTs.orEmpty()}"
            if (!inFlightRoamProbes.add(probeKey)) continue

            host.scope.launch {
                try {
                    val token = host.container.secureVaultStore.getCloakBearerToken(matched.deviceId) ?: return@launch
                    var verifiedLan: String? = null
                    var verifiedTs: String? = null
                    var verifiedName: String? = null
                    var verifiedPlatform: String? = null

                    if (lanChanged) {
                        val probe = host.container.cloakClient.probeCandidateEndpoint(
                            origin = candidateLan,
                            expectedFingerprint = discoveredFp,
                            bearerToken = token,
                            isTailscale = false,
                            allowTailscale = allowTailscale,
                        )
                        if (probe != null) {
                            verifiedLan = candidateLan
                            verifiedName = probe.deviceName.takeIf { it.isNotBlank() }
                            verifiedPlatform = probe.resolvedPlatform.wire.takeIf { it != "unknown" }
                        }
                    }

                    val tsTarget = if (tsChanged) candidateTs else null
                    if (tsTarget != null) {
                        val probe = host.container.cloakClient.probeCandidateEndpoint(
                            origin = tsTarget,
                            expectedFingerprint = discoveredFp,
                            bearerToken = token,
                            isTailscale = true,
                            allowTailscale = true,
                        )
                        if (probe != null) {
                            verifiedTs = tsTarget
                            if (verifiedName == null) verifiedName = probe.deviceName.takeIf { it.isNotBlank() }
                            if (verifiedPlatform == null) verifiedPlatform = probe.resolvedPlatform.wire.takeIf { it != "unknown" }
                        }
                    }

                    if (verifiedLan != null || verifiedTs != null) {
                        val updated = matched.copy(
                            endpointUrl = verifiedLan ?: matched.endpointUrl,
                            tailscaleUrl = verifiedTs ?: matched.tailscaleUrl,
                            deviceName = verifiedName ?: matched.deviceName,
                            platform = verifiedPlatform ?: matched.platform,
                            lastSeenEpochMs = System.currentTimeMillis(),
                            activeTransport = if (verifiedLan != null) "lan" else matched.activeTransport,
                        )
                        host.container.preferencesRepository.upsertPairedCloakDevice(updated, setActive = false)
                        if (host.state.preferences.pairedCloakDevice?.deviceId == updated.deviceId) {
                            refreshCompanionState(updated)
                        }
                    }
                } finally {
                    inFlightRoamProbes.remove(probeKey)
                }
            }
        }
    }

    fun pairCloakDesktop(payload: RegentUniversalQR.Payload.CloakPairing) {
        val currentDevices = host.state.preferences.pairedCloakDevices
        val incomingFp = payload.fingerprint?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
        val isRePairExisting = incomingFp != null && currentDevices.any {
            it.fingerprint?.trim()?.lowercase(Locale.US) == incomingFp
        }
        if (currentDevices.size >= CloakPairedDevice.MAX_PAIRED_DEVICES && !isRePairExisting) {
            host.postSnackbar(
                "Maximum of ${CloakPairedDevice.MAX_PAIRED_DEVICES} paired Cloak Desktops reached. Unpair one to add another."
            )
            return
        }

        host.scope.launch {
            host.updateState { it.copy(pendingPairDesktopHint = null) }
            host.beginAction()
            try {
                runCatching {
                    // C2: Export Android Keystore ECDSA P-256 public key during pairing so desktop can verify approvals.
                    val pubKeySpkiB64 = host.container.secureVaultStore.getCloakApprovalPublicKeySpkiB64()
                    host.container.cloakClient.pairDevice(
                        endpointUrl = payload.endpointUrl,
                        tailscaleUrl = payload.tailscaleUrl,
                        inviteToken = payload.pairingCode,
                        fallbackDeviceName = payload.deviceName ?: "Cloak Desktop",
                        fingerprint = payload.fingerprint,
                        platform = payload.platform,
                        mobileDeviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                        devicePublicKeySpkiB64 = pubKeySpkiB64,
                    )
                }.onSuccess { result ->
                    pairingGeneration.incrementAndGet()
                    val roster = host.container.preferencesRepository.upsertPairedCloakDevice(
                        device = result.device,
                        setActive = true,
                    )
                    val persistedDevice = roster.activeDevice ?: result.device
                    host.container.secureVaultStore.putCloakBearerToken(persistedDevice.deviceId, result.bearerToken)
                    host.updateState { it.copy(cloakLockdownState = null, cloakLockdownNote = null) }
                    host.postSnackbar(
                        if (persistedDevice.confirmed) "Paired Cloak Desktop (${persistedDevice.deviceName})"
                        else "Approve pairing on ${persistedDevice.deviceName} to complete"
                    )
                    if (!persistedDevice.confirmed) {
                        startConfirmationPolling(persistedDevice)
                    } else {
                        refreshCompanionState(persistedDevice)
                    }
                }.onFailure { err ->
                    host.postSnackbar(
                        CloakCompanionClient.formatPairingError(
                            error = err,
                            deviceName = payload.deviceName ?: "Cloak Desktop",
                        )
                    )
                }
            } finally {
                host.endAction()
            }
        }
    }

    fun switchActiveCloakDesktop(deviceId: String) {
        val target = host.state.preferences.pairedCloakDevices.firstOrNull { it.deviceId == deviceId } ?: return
        val wasActive = host.state.preferences.pairedCloakDevice?.deviceId == deviceId
        host.scope.launch {
            if (!wasActive) {
                pairingGeneration.incrementAndGet()
                refreshJob?.cancel()
                refreshJob = null
                confirmationPollJob?.cancel()
                confirmationPollJob = null
                host.container.preferencesRepository.setActiveCloakDeviceId(deviceId)
                host.updateState {
                    it.copy(
                        cloakWallets = null,
                        cloakControlStatus = null,
                        cloakLockdownState = null,
                        cloakLockdownNote = null,
                        cloakMeshModels = emptyList(),
                        availableModels = it.availableModels.filter { m ->
                            m.route != InferenceRoute.CLOAK_DESKTOP || m.id == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
                        },
                        incomingCloakTranscripts = emptyList(),
                    )
                }
            }
            refreshCompanionState(target)
        }
    }

    private fun startConfirmationPolling(device: CloakPairedDevice) {
        confirmationPollJob?.cancel()
        val gen = pairingGeneration.get()
        confirmationPollJob = host.scope.launch {
            // C7: Poll desktop pairing confirmation every 4s for up to 2 minutes until confirmed or unpaired.
            repeat(30) {
                kotlinx.coroutines.delay(4_000L)
                if (pairingGeneration.get() != gen) return@launch
                val current = host.state.preferences.pairedCloakDevice ?: return@launch
                if (current.deviceId != device.deviceId) return@launch
                if (current.confirmed) return@launch
                val token = host.container.secureVaultStore.getCloakBearerToken(current.deviceId) ?: return@launch
                val probe = runCatching { host.container.cloakClient.confirmDeviceStatus(current, token) }
                val probeErr = probe.exceptionOrNull()
                if (probeErr != null && CloakCompanionClient.isDeviceNotPaired(probeErr)) {
                    if (pairingGeneration.get() == gen) {
                        host.postSnackbar(
                            CloakCompanionClient.formatPairingError(probeErr, current.deviceName)
                        )
                    }
                    return@launch
                }
                val updated = probe.getOrNull()
                if (updated != null && updated.confirmed && pairingGeneration.get() == gen) {
                    host.container.preferencesRepository.upsertPairedCloakDevice(updated, setActive = false)
                    host.postSnackbar("Cloak Desktop pairing confirmed (${updated.deviceName})")
                    refreshCompanionState(updated)
                    return@launch
                }
            }
        }
    }

    fun refreshCompanionState(device: CloakPairedDevice) {
        refreshJob?.cancel()
        val gen = pairingGeneration.get()
        refreshJob = host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            var active = device
            if (!device.confirmed) {
                runCatching { host.container.cloakClient.confirmDeviceStatus(device, token) }
                    .onSuccess { updated ->
                        if (pairingGeneration.get() != gen || host.state.preferences.pairedCloakDevice?.deviceId != device.deviceId) {
                            return@launch
                        }
                        active = updated
                        host.container.preferencesRepository.upsertPairedCloakDevice(updated, setActive = false)
                    }
                    .onFailure { err ->
                        if (pairingGeneration.get() == gen && CloakCompanionClient.isDeviceNotPaired(err)) {
                            host.postSnackbar(CloakCompanionClient.formatPairingError(err, device.deviceName))
                            return@launch
                        }
                    }
            }
            if (!active.confirmed) {
                startConfirmationPolling(active)
                return@launch
            }
            val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
            runCatching { host.container.cloakClient.getWalletsSummary(active, token) }
                .onSuccess { summary ->
                    if (pairingGeneration.get() == gen) host.updateState { it.copy(cloakWallets = summary) }
                }
            runCatching { host.container.cloakClient.getControlStatus(active, token) }
                .onSuccess { control ->
                    if (pairingGeneration.get() == gen) applyControlStatus(active, control, gen)
                }
            runCatching { host.container.cloakClient.fetchRemoteModels(active, token, allowTailscale = allowTailscale) }
                .onSuccess { models ->
                    if (pairingGeneration.get() == gen) applyCloakMeshModels(models)
                }
            runCatching { host.container.cloakClient.fetchIncomingTranscripts(active, token) }
                .onSuccess { list ->
                    if (pairingGeneration.get() == gen) host.updateState { it.copy(incomingCloakTranscripts = list) }
                }

            refreshPendingApprovalsAcrossDesktops(active, gen)
        }
    }

    private suspend fun refreshPendingApprovalsAcrossDesktops(primary: CloakPairedDevice, expectedGen: Long) {
        val allConfirmed = (listOf(primary) + host.state.preferences.pairedCloakDevices)
            .distinctBy { it.deviceId }
            .filter { it.confirmed }
        val collected = mutableListOf<CloakPendingApproval>()
        var anySucceeded = false
        for (desktop in allConfirmed) {
            if (pairingGeneration.get() != expectedGen) return
            val tok = host.container.secureVaultStore.getCloakBearerToken(desktop.deviceId) ?: continue
            runCatching { host.container.cloakClient.getPendingApprovals(desktop, tok) }
                .onSuccess { list ->
                    anySucceeded = true
                    collected += list.map { app -> app.copy(deviceId = desktop.deviceId) }
                }
        }
        if (anySucceeded && pairingGeneration.get() == expectedGen) {
            val deduped = collected.distinctBy { it.id.lowercase(Locale.US) }
            host.updateState { it.copy(cloakApprovals = deduped) }
        }
    }

    /**
     * Read-only Privy Machine Directory refresh (`GET /mobile/directory`).
     * Enforces the Trio never-wake rule: NEVER calls `/pass` on sleeping Cloud Sprites.
     */
    fun refreshMachineDirectory() {
        if (host.state.isPreviewSession || !host.state.isSignedIn) return
        if (host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) return
        if (!host.state.networkStatus.isOnline) return
        host.scope.launch {
            runCatching { host.container.apiClient.fetchMachineDirectory() }
                .onSuccess { dir -> host.updateState { it.copy(machineDirectory = dir) } }
        }
    }

    /**
     * Explicit user-initiated machine pass request (`POST /mobile/directory/machines/:id/pass`
     * with `backgroundPoll = false`). Shows "Waking…" while in-flight and opens verified HTTPS endpoint.
     */
    fun openCloudSprite(sprite: CloudSpriteMachine) {
        requestMachinePass(
            machineId = sprite.id,
            targetKind = MachineDirectoryPolicy.TARGET_CLOUD_SPRITE,
            machineLabel = sprite.displayName,
        )
    }

    fun requestMachinePass(
        machineId: String,
        targetKind: String,
        machineLabel: String,
    ) {
        if (host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) {
            host.postSnackbar("Remote cloud machines are blocked while Local-Only mode is enabled.")
            return
        }
        if (host.state.isPreviewSession || !host.state.isSignedIn) {
            host.postSnackbar("Sign in with Privy to connect to $machineLabel.")
            return
        }
        if (host.state.wakingMachineId != null) return
        host.scope.launch {
            host.updateState { it.copy(wakingMachineId = machineId) }
            try {
                val pass = host.container.apiClient.mintMachinePass(
                    machineId = machineId,
                    targetKind = targetKind,
                    backgroundPoll = false,
                )
                val url = pass.endpointUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
                if (url != null) {
                    host.emitEffect(RegentsUiEffect.OpenCustomTab(url))
                    host.postSnackbar("Connected to $machineLabel (pass valid ${pass.ttlSeconds}s)")
                } else {
                    host.postSnackbar("Issued ${pass.ttlSeconds}s signed pass for $machineLabel")
                }
                refreshMachineDirectory()
            } catch (err: Exception) {
                host.postSnackbar("Could not open $machineLabel: ${err.message}")
            } finally {
                host.updateState { it.copy(wakingMachineId = null) }
            }
        }
    }

    fun refreshCloakModels() {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
            runCatching { host.container.cloakClient.fetchRemoteModels(device, token, allowTailscale = allowTailscale) }
                .onSuccess { models ->
                    applyCloakMeshModels(models)
                    host.postSnackbar("Loaded ${models.size} Cloak Mesh model(s) from ${device.deviceName}")
                }
                .onFailure { err ->
                    host.postSnackbar(formatLockedOrError(device, err, "Remote models sync failed: ${err.message}"))
                }
        }
    }

    fun selectCloakMeshModel(modelId: String?) {
        val resolvedId = modelId?.trim()?.takeIf { it.isNotEmpty() } ?: DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
        host.scope.launch {
            host.container.preferencesRepository.setActiveRouteAndModel(InferenceRoute.CLOAK_DESKTOP, resolvedId)
        }
    }

    private fun applyCloakMeshModels(models: List<CloakMeshModel>) {
        val descriptors = models.map { it.toModelDescriptor() }
        host.updateState { state ->
            val nonRemoteCloak = state.availableModels.filter {
                it.route != InferenceRoute.CLOAK_DESKTOP || it.id == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
            }
            val cloakAuto = nonRemoteCloak.filter { it.route == InferenceRoute.CLOAK_DESKTOP }
            val otherRoutes = nonRemoteCloak.filter { it.route != InferenceRoute.CLOAK_DESKTOP }
            state.copy(
                cloakMeshModels = models,
                availableModels = (cloakAuto + descriptors + otherRoutes).distinctBy { "${it.route}_${it.id}" },
            )
        }
    }

    private suspend fun applyControlStatus(
        device: CloakPairedDevice,
        status: CloakRemoteControlStatus,
        expectedGen: Long = pairingGeneration.get(),
    ) {
        if (pairingGeneration.get() != expectedGen) return
        val currentPaired = host.state.preferences.pairedCloakDevice
        if (currentPaired == null || currentPaired.deviceId != device.deviceId) return
        host.updateState { state ->
            val locked = status.isLocalOnly
            state.copy(
                cloakControlStatus = status,
                cloakLockdownState = if (locked) CloakRemoteCommandDeliveryState.EXECUTED else null,
                cloakLockdownNote = if (locked) {
                    "Locked to Local Only — ${device.deviceName} stopped companion sync."
                } else {
                    null
                },
            )
        }
        val resolved = status.resolvedPlatform.wire
        if (resolved != "unknown" && currentPaired.platform != resolved) {
            host.container.preferencesRepository.upsertPairedCloakDevice(currentPaired.copy(platform = resolved), setActive = false)
        }
    }

    fun setCloakAppsPaused(paused: Boolean) {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        val gen = pairingGeneration.get()
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId)
                ?: return@launch host.postSnackbar("Cloak token missing — re-pair Cloak Desktop.")
            host.beginAction()
            try {
                runCatching { host.container.cloakClient.setAppsPaused(device, token, paused) }
                    .onSuccess { status ->
                        applyControlStatus(device, status, gen)
                        // C6: Verify desktop actually applied the requested pause state before reporting success.
                        if (status.appsPaused == paused) {
                            host.postSnackbar(if (paused) "Paused Cloak Incognito apps on ${device.deviceName}" else "Resumed Cloak Incognito apps on ${device.deviceName}")
                        } else {
                            host.postSnackbar("Cloak Desktop did not confirm apps ${if (paused) "pause" else "resume"} — check desktop.")
                        }
                    }
                    .onFailure { err ->
                        host.postSnackbar(formatLockedOrError(device, err, "Could not update Cloak Incognito: ${err.message}"))
                    }
            } finally {
                host.endAction()
            }
        }
    }

    fun setCloakEarnServing(provider: String, start: Boolean) {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        val gen = pairingGeneration.get()
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId)
                ?: return@launch host.postSnackbar("Cloak token missing — re-pair Cloak Desktop.")
            host.beginAction()
            try {
                runCatching { host.container.cloakClient.setEarnServing(device, token, provider, start) }
                    .onSuccess { status ->
                        applyControlStatus(device, status, gen)
                        val providerMatches = status.earn.providers.firstOrNull {
                            it.id.equals(provider, ignoreCase = true)
                        }?.isServing == start
                        if (providerMatches) {
                            host.postSnackbar(if (start) "Started $provider idle earn" else "Stopped $provider idle earn")
                        } else {
                            host.postSnackbar("Desktop did not confirm $provider idle earn ${if (start) "start" else "stop"}.")
                        }
                    }
                    .onFailure { err ->
                        host.postSnackbar(formatLockedOrError(device, err, "Idle earn update failed: ${err.message}"))
                    }
            } finally {
                host.endAction()
            }
        }
    }

    fun lockCloakDesktopToLocalOnly() {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        val gen = pairingGeneration.get()
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId)
                ?: return@launch host.postSnackbar("Cloak token missing — re-pair Cloak Desktop.")
            host.beginAction()
            try {
                val result = host.container.cloakClient.lockDesktopToLocalOnlyTracked(device, token)
                if (pairingGeneration.get() != gen) return@launch
                val confirmedStatus = result.status
                if (confirmedStatus != null) {
                    applyControlStatus(device, confirmedStatus, gen)
                }
                when {
                    result.deliveryState == CloakRemoteCommandDeliveryState.EXECUTED &&
                        confirmedStatus?.isLocalOnly == true -> {
                        host.updateState {
                            it.copy(
                                cloakLockdownState = CloakRemoteCommandDeliveryState.EXECUTED,
                                cloakLockdownNote = "Locked to Local Only — ${device.deviceName} stopped companion sync.",
                            )
                        }
                        host.postSnackbar("Locked ${device.deviceName} strictly to Local Only")
                    }
                    confirmedStatus != null -> {
                        host.updateState {
                            it.copy(
                                cloakLockdownState = result.deliveryState,
                                cloakLockdownNote = result.note,
                            )
                        }
                        host.postSnackbar(result.note)
                    }
                    host.state.isCloakLockedToLocalOnly -> {
                        // Preserve confirmed Locked to Local Only state after desktop stops cloak-handoff.
                        host.postSnackbar("${device.deviceName} is already Locked to Local Only")
                    }
                    else -> {
                        host.updateState {
                            it.copy(
                                cloakLockdownState = result.deliveryState,
                                cloakLockdownNote = result.note,
                            )
                        }
                        host.postSnackbar(result.note)
                    }
                }
            } finally {
                host.endAction()
            }
        }
    }

    fun syncCloakWallets() {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            runCatching { host.container.cloakClient.getWalletsSummary(device, token) }
                .onSuccess { summary ->
                    host.updateState { it.copy(cloakWallets = summary) }
                    host.postSnackbar("Cloak 5-rail wallets verified via HMAC-SHA256")
                }
                .onFailure { err ->
                    host.postSnackbar(formatLockedOrError(device, err, "Cloak wallet sync failed: ${err.message}"))
                }
        }
    }

    fun syncCloakGuardianVault(activity: FragmentActivity? = null) {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            host.updateState { it.copy(cloakGuardianStatus = "Syncing & verifying HMAC…") }
            host.beginAction()
            try {
                val bundle = runCatching { host.container.cloakClient.getGuardianBundle(device, token) }.getOrElse { err ->
                    host.updateState { it.copy(cloakGuardianStatus = err.message) }
                    host.postSnackbar("Guardian sync failed: ${err.message}")
                    return@launch
                }
                val encodedJson = withContext(Dispatchers.Default) { host.json.encodeToString(bundle) }

                // Prefer hardware biometric CryptoObject sealing via Keystore AES-256-GCM key.
                val encryptCipher = host.container.secureVaultStore.createGuardianBiometricCipher(iv = null)
                var sealedWithHardwareBiometric = false
                val sealedOk = if (encryptCipher != null && activity != null) {
                    when (
                        val res = BiometricGate.authenticateWithCrypto(
                            activity = activity,
                            title = "Seal Guardian Vault",
                            subtitle = "Confirm hardware biometrics to encrypt .cloakvault on disk",
                            cryptoObject = BiometricPrompt.CryptoObject(encryptCipher),
                        )
                    ) {
                        is BiometricGate.CryptoResult.Authenticated -> {
                            val unlockedCipher = res.cryptoObject.cipher
                            if (unlockedCipher != null) {
                                host.container.secureVaultStore.saveGuardianBundleWithCipher(encodedJson, unlockedCipher).also {
                                    sealedWithHardwareBiometric = it
                                }
                            } else {
                                false
                            }
                        }
                        is BiometricGate.CryptoResult.Unavailable -> {
                            val fallback = BiometricGate.authenticate(
                                activity = activity,
                                title = "Seal Guardian Vault",
                                subtitle = "Confirm device lock to seal .cloakvault in Android Keystore",
                            )
                            if (fallback is BiometricGate.Result.Authenticated) {
                                host.container.secureVaultStore.saveGuardianBundleJson(encodedJson)
                            } else {
                                false
                            }
                        }
                        BiometricGate.CryptoResult.Cancelled,
                        is BiometricGate.CryptoResult.Failed,
                        -> false
                    }
                } else {
                    val fallback = BiometricGate.authenticate(
                        activity = activity,
                        title = "Seal Guardian Vault",
                        subtitle = "Confirm identity to seal .cloakvault in Android Keystore",
                    )
                    if (fallback is BiometricGate.Result.Authenticated) {
                        host.container.secureVaultStore.saveGuardianBundleJson(encodedJson)
                    } else {
                        false
                    }
                }

                if (!sealedOk) {
                    host.updateState {
                        it.copy(cloakGuardianStatus = "Biometric confirmation required to seal Guardian backup")
                    }
                    host.postSnackbar("Guardian sync cancelled — biometric sealing did not complete")
                    return@launch
                }

                // C12: Report accurately whether hardware biometric CryptoObject or device-lock fallback sealed the backup.
                host.updateState {
                    it.copy(
                        cloakGuardianBundle = bundle,
                        hasSealedGuardianBackup = true,
                        cloakGuardianStatus = if (sealedWithHardwareBiometric) {
                            "Verified & sealed with hardware biometric Android Keystore"
                        } else {
                            "Verified & sealed with device-lock Keystore fallback"
                        },
                    )
                }
                host.postSnackbar("Cloak Guardian vault synced & sealed")
            } finally {
                host.endAction()
            }
        }
    }

    fun verifyGuardianBiometric(activity: FragmentActivity?) {
        host.scope.launch {
            if (!host.container.secureVaultStore.hasGuardianBundle()) {
                host.postSnackbar("No sealed Guardian vault found on disk.")
                return@launch
            }
            val biometricIv = host.container.secureVaultStore.peekGuardianBundleIv()
            val decryptedJson: String? = if (biometricIv != null) {
                val decryptCipher = host.container.secureVaultStore.createGuardianBiometricCipher(iv = biometricIv)
                if (decryptCipher == null) {
                    host.updateState {
                        it.copy(cloakGuardianStatus = "Biometric Keystore key invalidated or unavailable — re-sync from Cloak Desktop")
                    }
                    host.postSnackbar("Biometric key unavailable — re-sync Guardian vault")
                    return@launch
                }
                when (
                    val res = BiometricGate.authenticateWithCrypto(
                        activity = activity,
                        title = "Verify Guardian Vault",
                        subtitle = "Decrypt & verify sealed .cloakvault from disk",
                        cryptoObject = BiometricPrompt.CryptoObject(decryptCipher),
                    )
                ) {
                    is BiometricGate.CryptoResult.Authenticated -> {
                        val unlockedCipher = res.cryptoObject.cipher
                        unlockedCipher?.let { host.container.secureVaultStore.loadGuardianBundleWithCipher(it) }
                    }
                    BiometricGate.CryptoResult.Cancelled -> {
                        host.postSnackbar("Biometric verification cancelled")
                        return@launch
                    }
                    is BiometricGate.CryptoResult.Unavailable -> {
                        host.postSnackbar("Strong biometrics unavailable: ${res.reason}")
                        return@launch
                    }
                    is BiometricGate.CryptoResult.Failed -> {
                        host.postSnackbar("Biometric verification failed: ${res.message}")
                        return@launch
                    }
                }
            } else {
                when (
                    val res = BiometricGate.authenticate(
                        activity = activity,
                        title = "Verify Guardian Vault",
                        subtitle = "Confirm identity to decrypt & verify .cloakvault on disk",
                    )
                ) {
                    BiometricGate.Result.Authenticated -> host.container.secureVaultStore.loadGuardianBundleJson()
                    BiometricGate.Result.Cancelled -> {
                        host.postSnackbar("Biometric verification cancelled")
                        return@launch
                    }
                    is BiometricGate.Result.Unavailable -> {
                        host.postSnackbar("Device authentication unavailable: ${res.reason}")
                        return@launch
                    }
                    is BiometricGate.Result.Failed -> {
                        host.postSnackbar("Biometric verification failed: ${res.message}")
                        return@launch
                    }
                }
            }

            if (decryptedJson == null) {
                host.updateState { it.copy(cloakGuardianStatus = "Decryption failed — sealed Guardian file unreadable") }
                host.postSnackbar("Could not decrypt Guardian vault on disk")
                return@launch
            }

            val parsed = withContext(Dispatchers.Default) {
                runCatching { host.json.decodeFromString<CloakVaultGuardianBundle>(decryptedJson) }.getOrNull()
            }
            if (parsed == null) {
                host.updateState { it.copy(cloakGuardianStatus = "Integrity check failed — corrupted Guardian payload") }
                host.postSnackbar("Guardian vault payload is corrupted")
                return@launch
            }

            when (val check = parsed.verify()) {
                CloakVaultGuardianBundle.VerificationResult.Valid -> {
                    host.updateState {
                        it.copy(
                            cloakGuardianBundle = parsed,
                            hasSealedGuardianBackup = true,
                            cloakGuardianStatus = "Biometric decryption & SHA-256 integrity confirmed",
                        )
                    }
                    host.postSnackbar("Guardian vault decrypted & verified")
                }
                is CloakVaultGuardianBundle.VerificationResult.Invalid -> {
                    host.updateState { it.copy(cloakGuardianStatus = "Integrity check failed: ${check.reason}") }
                    host.postSnackbar("Guardian verification failed: ${check.reason}")
                }
            }
        }
    }

    fun deleteGuardianBackup() {
        host.scope.launch {
            host.container.secureVaultStore.deleteGuardianBundle()
            host.updateState {
                it.copy(
                    cloakGuardianBundle = null,
                    hasSealedGuardianBackup = false,
                    cloakGuardianStatus = "Local backup deleted",
                )
            }
        }
    }

    fun pushActiveThreadToCloakDesktop() {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        val thread = host.state.activeThread ?: return
        val transcript = CloakTranscript.fromChatThread(thread)
        if (!transcript.validate()) {
            host.postSnackbar("Active thread has no completed messages to hand off.")
            return
        }
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            runCatching { host.container.cloakClient.sendTranscript(device, token, transcript) }
                .onSuccess { host.postSnackbar("Pushed '${transcript.title}' to ${device.deviceName}") }
                .onFailure { host.postSnackbar("Thread handoff failed: ${it.message}") }
        }
    }

    fun pullCloakTranscript(transcript: CloakTranscript) {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val imported = transcript.toLocalChatThread()
            onPersistImportedThread(imported)
            host.updateState { state ->
                state.copy(
                    activeThreadId = imported.id,
                    incomingCloakTranscripts = state.incomingCloakTranscripts.filterNot { it.id == transcript.id },
                )
            }
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId)
            if (token != null) {
                runCatching { host.container.cloakClient.acknowledgeTransfer(device, token, transcript.id) }
            }
            host.postSnackbar("Imported '${transcript.title}' from Cloak Desktop")
        }
    }

    fun submitCloakApprovalDecision(activity: FragmentActivity?, approval: CloakPendingApproval, approved: Boolean) {
        val device = approval.deviceId?.let { id ->
            host.state.preferences.pairedCloakDevices.firstOrNull { it.deviceId == id }
        } ?: host.state.preferences.pairedCloakDevice ?: return
        val nonce = approval.challengeNonce.trim()
        if (nonce.isEmpty()) {
            host.postSnackbar("Blocked: desktop approval is missing a required challenge nonce.")
            return
        }
        if (approved && approval.safetyBlockReason != null) {
            host.postSnackbar(approval.safetyBlockReason ?: "Blocked by Pillar 3 private-money safety guardrail.")
            return
        }
        host.scope.launch {
            host.beginAction()
            try {
                var biometricVerified = false
                if (approved) {
                    val amountNote = approval.displayAmountText?.let { " · $it" }.orEmpty()
                    val promptTitle = when {
                        approval.isPrivateMoneyRail -> "Co-Sign Private Money Intent"
                        approval.resolvedKind.isSecurityPrompt -> "Confirm Security Override"
                        else -> "Approve Desktop Action"
                    }
                    val bio = BiometricGate.authenticate(
                        activity,
                        promptTitle,
                        "${approval.title}$amountNote on ${approval.deviceName}",
                    )
                    if (bio !is BiometricGate.Result.Authenticated) {
                        val reason = when (bio) {
                            is BiometricGate.Result.Unavailable -> "Biometric authentication unavailable: ${bio.reason}"
                            is BiometricGate.Result.Failed -> "Authentication failed: ${bio.message}"
                            else -> "Approval cancelled"
                        }
                        host.postSnackbar(reason)
                        return@launch
                    }
                    // C9: Re-check expiry AFTER biometric prompt completes.
                    if (approval.isExpired()) {
                        host.postSnackbar("Approval expired before confirmation could be sent.")
                        return@launch
                    }
                    biometricVerified = true
                }
                val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId)
                if (token.isNullOrBlank()) {
                    // C15: Surface clear error when bearer token is missing instead of silently returning.
                    host.postSnackbar("Cloak Desktop session token missing — re-pair Cloak Desktop.")
                    return@launch
                }
                val decisionStr = if (approved) "approved" else "rejected"
                val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Regents Android" }
                val decisionBody = if (approval.isBindingV3) {
                    val binding = approval.toApprovalBindingV3(approvingDeviceId = deviceLabel)
                    if (binding == null) {
                        host.postSnackbar("Blocked: approval is missing required ApprovalBindingV3 verification fields — refresh from desktop.")
                        return@launch
                    }
                    val deviceSignature = host.container.secureVaultStore.signCloakApprovalBindingV3(
                        binding = binding,
                        decision = decisionStr,
                    )
                    if (deviceSignature == null) {
                        host.postSnackbar("Android Keystore could not sign this approval — request aborted.")
                        return@launch
                    }
                    CloakRemoteApprovalDecisionRequest(
                        decision = decisionStr,
                        challengeNonce = nonce,
                        biometricVerified = biometricVerified,
                        decidedByDevice = deviceLabel,
                        signature = deviceSignature,
                        signaturePayloadVersion = 3,
                        approvingDeviceId = deviceLabel,
                        expectedPolicyEpoch = binding.policyEpoch.takeIf { it > 0L },
                    )
                } else {
                    val deviceSignature = host.container.secureVaultStore.signCloakApprovalDecision(
                        approvalId = approval.id,
                        challengeNonce = nonce,
                        decision = decisionStr,
                    )
                    if (deviceSignature == null) {
                        host.postSnackbar("Android Keystore could not sign this approval — request aborted.")
                        return@launch
                    }
                    CloakRemoteApprovalDecisionRequest(
                        decision = decisionStr,
                        challengeNonce = nonce,
                        biometricVerified = biometricVerified,
                        decidedByDevice = deviceLabel,
                        signature = deviceSignature,
                        signaturePayloadVersion = 1,
                    )
                }
                runCatching { host.container.cloakClient.submitApprovalDecision(device, token, approval.id, decisionBody) }
                    .onSuccess {
                        // Best-effort sync of any matching unified inbox item on the server.
                        val matchingInbox = host.state.unifiedInbox.firstOrNull { item ->
                            item.externalId.equals(approval.id, ignoreCase = true) ||
                                item.id.equals(approval.id, ignoreCase = true)
                        }
                        if (matchingInbox != null && !host.state.isPreviewSession && host.state.isSignedIn) {
                            runCatching { host.container.apiClient.ackInboxItem(matchingInbox.id, decisionStr) }
                        }
                        host.updateState { state ->
                            state.copy(
                                activeModal = null,
                                cloakApprovals = state.cloakApprovals.filterNot { it.id == approval.id },
                                unifiedInbox = state.unifiedInbox.map { item ->
                                    if (matchingInbox != null && item.id == matchingInbox.id) {
                                        item.copy(status = decisionStr)
                                    } else {
                                        item
                                    }
                                },
                                settlementBurstKey = if (approved) System.currentTimeMillis() else state.settlementBurstKey,
                            )
                        }
                        host.syncHomeScreenWidget()
                        host.postSnackbar(if (approved) "Approved on ${approval.deviceName}" else "Rejected on ${approval.deviceName}")
                    }
                    .onFailure { err ->
                        if (CloakCompanionClient.isPolicyEpochDrift(err)) {
                            host.updateState { state ->
                                val isShowingThisApproval = (state.activeModal as? ActiveModalSheet.Approval)
                                    ?.target
                                    ?.let { it is RegentApprovalTarget.CloakRemote && it.approval.id == approval.id } == true
                                state.copy(
                                    activeModal = if (isShowingThisApproval) null else state.activeModal,
                                    cloakApprovals = state.cloakApprovals.filterNot { it.id == approval.id },
                                )
                            }
                            host.syncHomeScreenWidget()
                            host.postSnackbar(CloakCompanionClient.POLICY_EPOCH_DRIFT_MESSAGE)
                        } else if (CloakCompanionClient.isDeviceNotPaired(err)) {
                            host.postSnackbar(CloakCompanionClient.formatPairingError(err, device.deviceName))
                        } else {
                            host.postSnackbar("Decision failed: ${err.message}")
                        }
                    }
            } finally {
                host.endAction()
            }
        }
    }

    fun unpairCloakDesktop(deviceId: String? = null) {
        val device = if (deviceId != null) {
            host.state.preferences.pairedCloakDevices.firstOrNull { it.deviceId == deviceId }
        } else {
            host.state.preferences.pairedCloakDevice
        } ?: return
        // C14: Bump generation and cancel active refresh/polling BEFORE unpairing so stale refreshes never restore device.
        pairingGeneration.incrementAndGet()
        refreshJob?.cancel()
        refreshJob = null
        confirmationPollJob?.cancel()
        confirmationPollJob = null
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId)
            if (token != null) runCatching { host.container.cloakClient.unpairDevice(device, token) }
            host.container.secureVaultStore.removeCloakBearerToken(device.deviceId)
            val remainingRoster = host.container.preferencesRepository.removePairedCloakDevice(device.deviceId)
            val nextActive = remainingRoster.activeDevice
            host.updateState {
                it.copy(
                    cloakWallets = null,
                    cloakControlStatus = null,
                    cloakLockdownState = null,
                    cloakLockdownNote = null,
                    cloakMeshModels = emptyList(),
                    availableModels = it.availableModels.filter { m ->
                        m.route != InferenceRoute.CLOAK_DESKTOP || m.id == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
                    },
                    cloakApprovals = it.cloakApprovals.filterNot { app -> app.deviceId == device.deviceId },
                    incomingCloakTranscripts = emptyList(),
                )
            }
            if (nextActive != null) {
                host.postSnackbar("Unpaired ${device.deviceName} · switched to ${nextActive.deviceName}")
                refreshCompanionState(nextActive)
            } else {
                host.postSnackbar("Unpaired ${device.deviceName}")
            }
        }
    }

    fun refreshScreenshotFolders() {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            runCatching { host.container.cloakClient.listScreenshotFolders(device, token) }
                .onSuccess { folders -> host.updateState { it.copy(screenshotFolders = folders) } }
                .onFailure { host.postSnackbar("Failed to load screenshot folders: ${it.message}") }
        }
    }

    fun searchScreenshots(query: String, folderId: String?) {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            host.beginAction()
            try {
                runCatching { host.container.cloakClient.startScreenshotSearch(device, token, query, folderId) }
                    .onSuccess { session -> host.updateState { it.copy(screenshotSearchSession = session) } }
                    .onFailure { err ->
                        host.postSnackbar("Screenshot search failed: ${err.message}")
                    }
            } finally {
                host.endAction()
            }
        }
    }

    fun loadScreenshotPreview(searchId: String, resultId: String) {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            runCatching { host.container.cloakClient.fetchScreenshotResultBytes(device, token, searchId, resultId) }
                .onSuccess { bytes -> host.updateState { it.copy(screenshotPreviews = it.screenshotPreviews + (resultId to bytes)) } }
                .onFailure { host.postSnackbar("Preview failed: ${it.message}") }
        }
    }

    fun clearScreenshotSearch(searchId: String) {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val token = host.container.secureVaultStore.getCloakBearerToken(device.deviceId) ?: return@launch
            runCatching { host.container.cloakClient.deleteScreenshotSearch(device, token, searchId) }
            host.updateState { it.copy(screenshotSearchSession = null, screenshotPreviews = emptyMap()) }
        }
    }
}
