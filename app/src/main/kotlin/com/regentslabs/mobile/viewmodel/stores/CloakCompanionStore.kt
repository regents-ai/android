package com.regentslabs.mobile.viewmodel.stores

import android.os.Build
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.AztecCreateHandoffRequest
import com.regentslabs.mobile.core.model.AztecFiatCurrency
import com.regentslabs.mobile.core.model.AztecHandoffAction
import com.regentslabs.mobile.core.model.AztecHandoffStatus
import com.regentslabs.mobile.core.model.AztecLocalProofVerifier
import com.regentslabs.mobile.core.model.AztecNetworkKind
import com.regentslabs.mobile.core.model.AztecTargetAsset
import com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession
import com.regentslabs.mobile.core.model.AztecZkTlsScheme
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakApprovalAztecZkTlsMetadata
import com.regentslabs.mobile.core.model.CloakApprovalStage
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.model.CloakRemoteApprovalKind
import com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.OpenFaceDiscoverModel
import com.regentslabs.mobile.core.model.OpenFaceDiscoverQuantOption
import com.regentslabs.mobile.core.model.OpenFaceStageRequest
import com.regentslabs.mobile.core.model.ZkMoneyHandleCodec
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentApprovalTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.time.Instant
import java.util.Locale
import java.util.UUID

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
    private val aztecHandoffGen = java.util.concurrent.atomic.AtomicLong(0L)
    private var refreshJob: kotlinx.coroutines.Job? = null
    private var confirmationPollJob: kotlinx.coroutines.Job? = null
    private var openFaceDiscoverJob: kotlinx.coroutines.Job? = null
    private var aztecJob: kotlinx.coroutines.Job? = null

    /**
     * Unconditional teardown when transitioning into `LOCAL_ONLY` mode: cancels all in-flight
     * remote companion / OpenFace / Aztec handoff jobs, clears transient remote handoff state,
     * drops remote desktop approvals, and dismisses any open remote approval modal.
     */
    fun teardownForLocalOnly() {
        aztecHandoffGen.incrementAndGet()
        refreshJob?.cancel()
        refreshJob = null
        openFaceDiscoverJob?.cancel()
        openFaceDiscoverJob = null
        aztecJob?.cancel()
        aztecJob = null
        host.updateState { state ->
            val retainedSimulations = state.aztecHandoffs.filter { it.isLocalSimulation }
            val retainedSimIds = retainedSimulations.map { it.sessionId }.toSet()
            val retainedSimApprovalIds = retainedSimulations.mapNotNull { it.approvalId }.toSet()
            val retainedVerified = state.aztecVerifiedProof?.takeIf { it.submission.sessionId in retainedSimIds }
            val retainedApprovals = state.cloakApprovals.filter { approval ->
                approval.deviceName == SANDBOX_PREVIEW_DEVICE_NAME &&
                    approval.isAztecZkTlsAction &&
                    approval.id in retainedSimApprovalIds
            }
            val shouldDismissModal = (state.activeModal as? ActiveModalSheet.Approval)
                ?.target
                ?.let { target ->
                    target is RegentApprovalTarget.CloakRemote &&
                        retainedApprovals.none { it.id == target.approval.id }
                } == true
            state.copy(
                openFaceDiscoverLoading = false,
                openFaceDiscoverError = CloakCompanionClient.OPENFACE_LOCAL_ONLY_BLOCKED_MESSAGE,
                aztecHandoffLoading = false,
                aztecProofBusy = false,
                aztecHandoffError = CloakCompanionClient.AZTEC_LOCAL_ONLY_BLOCKED_MESSAGE,
                aztecHandoffs = retainedSimulations,
                activeAztecHandoff = state.activeAztecHandoff?.takeIf { it.isLocalSimulation },
                aztecVerifiedProof = retainedVerified,
                aztecProofErrors = emptyList(),
                cloakApprovals = retainedApprovals,
                activeModal = if (shouldDismissModal) null else state.activeModal,
            )
        }
    }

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

    fun pairCloakDesktop(payload: RegentUniversalQR.Payload.CloakPairing) {
        host.scope.launch {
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
                    host.container.secureVaultStore.putSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN, result.bearerToken)
                    host.updateState { it.copy(cloakLockdownState = null, cloakLockdownNote = null) }
                    // C14: Updating preferences triggers observePreferences() to run a single companion refresh.
                    host.container.preferencesRepository.setPairedCloakDevice(result.device)
                    host.postSnackbar(
                        if (result.device.confirmed) "Paired Cloak Desktop (${result.device.deviceName})"
                        else "Approve pairing on ${result.device.deviceName} to complete"
                    )
                    if (!result.device.confirmed) {
                        startConfirmationPolling(result.device)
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
                val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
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
                    host.container.preferencesRepository.setPairedCloakDevice(updated)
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
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            var active = device
            if (!device.confirmed) {
                runCatching { host.container.cloakClient.confirmDeviceStatus(device, token) }
                    .onSuccess { updated ->
                        if (pairingGeneration.get() != gen || host.state.preferences.pairedCloakDevice?.deviceId != device.deviceId) {
                            return@launch
                        }
                        active = updated
                        host.container.preferencesRepository.setPairedCloakDevice(updated)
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
            runCatching { host.container.cloakClient.getPendingApprovals(active, token) }
                .onSuccess { approvals ->
                    if (pairingGeneration.get() == gen) host.updateState { it.copy(cloakApprovals = approvals) }
                }
            runCatching { host.container.cloakClient.fetchIncomingTranscripts(active, token) }
                .onSuccess { list ->
                    if (pairingGeneration.get() == gen) host.updateState { it.copy(incomingCloakTranscripts = list) }
                }
        }
    }

    fun refreshCloakModels() {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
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
        val nextPlatform = if (resolved != "unknown") resolved else currentPaired.platform
        val nextCaps = status.capabilities.ifEmpty { currentPaired.capabilities }
        if (nextPlatform != currentPaired.platform || nextCaps != currentPaired.capabilities) {
            host.container.preferencesRepository.setPairedCloakDevice(
                currentPaired.copy(platform = nextPlatform, capabilities = nextCaps)
            )
        }
    }

    fun discoverOpenFaceModels(query: String = "", verifiedOnly: Boolean = true) {
        val device = host.state.preferences.pairedCloakDevice
        if (device == null || !device.confirmed) {
            host.updateState {
                it.copy(
                    openFaceDiscoverLoading = false,
                    openFaceDiscoverError = "Pair and confirm Cloak Desktop first to browse OpenFace.",
                )
            }
            return
        }
        if (host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) {
            host.updateState {
                it.copy(
                    openFaceDiscoverLoading = false,
                    openFaceDiscoverUnsupported = false,
                    openFaceDiscoverError = CloakCompanionClient.OPENFACE_LOCAL_ONLY_BLOCKED_MESSAGE,
                )
            }
            return
        }
        openFaceDiscoverJob?.cancel()
        val gen = pairingGeneration.get()
        openFaceDiscoverJob = host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token.isNullOrBlank()) {
                host.updateState {
                    it.copy(
                        openFaceDiscoverLoading = false,
                        openFaceDiscoverError = "Cloak Desktop session token missing — re-pair Cloak Desktop.",
                    )
                }
                return@launch
            }
            host.updateState {
                it.copy(
                    openFaceDiscoverLoading = true,
                    openFaceDiscoverError = null,
                    openFaceDiscoverUnsupported = false,
                    openFaceNeedsRebrowse = false,
                )
            }
            val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
            runCatching {
                host.container.cloakClient.discoverOpenFaceModels(
                    device = device,
                    bearerToken = token,
                    query = query,
                    verifiedOnly = verifiedOnly,
                    allowTailscale = allowTailscale,
                )
            }.onSuccess { response ->
                if (pairingGeneration.get() != gen) return@launch
                host.updateState {
                    it.copy(
                        openFaceDiscoverResponse = response,
                        openFaceDiscoverLoading = false,
                        openFaceDiscoverError = null,
                        openFaceDiscoverUnsupported = false,
                        openFaceNeedsRebrowse = false,
                    )
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (pairingGeneration.get() != gen) return@launch
                val apiErr = err as? RegentsApiException
                val unsupported = apiErr?.statusCode == 404
                val errorMessage = when {
                    unsupported -> "Update Cloak Desktop to browse OpenFace models from Android."
                    CloakCompanionClient.isEmergencyLocalLockActive(err) ->
                        "${device.deviceName} is Locked to Local Only — switch Security Profile on desktop to browse OpenFace."
                    apiErr?.errorCode == "local_only_blocked" ->
                        CloakCompanionClient.OPENFACE_LOCAL_ONLY_BLOCKED_MESSAGE
                    else -> formatLockedOrError(
                        device,
                        err,
                        "Could not browse OpenFace via ${device.deviceName}: ${err.message ?: "unreachable"}",
                    )
                }
                host.updateState {
                    it.copy(
                        openFaceDiscoverLoading = false,
                        openFaceDiscoverUnsupported = unsupported,
                        openFaceDiscoverError = errorMessage,
                    )
                }
            }
        }
    }

    fun stageOpenFaceModel(
        model: OpenFaceDiscoverModel,
        quantOption: OpenFaceDiscoverQuantOption? = null,
    ) {
        val device = host.state.preferences.pairedCloakDevice
        if (device == null || !device.confirmed) {
            host.postSnackbar("Pair and confirm Cloak Desktop first.")
            return
        }
        if (model.id in host.state.openFaceStagingModelIds) return
        if (host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) {
            host.postSnackbar(CloakCompanionClient.OPENFACE_STAGE_LOCAL_ONLY_BLOCKED_MESSAGE)
            return
        }
        val gen = pairingGeneration.get()
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token.isNullOrBlank()) {
                host.postSnackbar("Cloak Desktop session token missing — re-pair Cloak Desktop.")
                return@launch
            }
            host.updateState { it.copy(openFaceStagingModelIds = it.openFaceStagingModelIds + model.id) }
            try {
                val mirrorHost = host.state.openFaceDiscoverResponse?.mirrorHost
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: model.openface.mirrorHost.trim().ifEmpty { "openface.co" }
                val request = OpenFaceStageRequest(
                    sourceHost = mirrorHost,
                    repoId = model.repoId,
                    revision = model.revision,
                    manifestDigest = model.manifestDigest,
                    quant = quantOption?.quant ?: model.recommendedQuant,
                    includePattern = quantOption?.includePattern,
                )
                val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
                runCatching {
                    host.container.cloakClient.stageOpenFaceModel(
                        device = device,
                        bearerToken = token,
                        request = request,
                        allowTailscale = allowTailscale,
                    )
                }.onSuccess { response ->
                    if (pairingGeneration.get() != gen) return@launch
                    when (response.normalizedStatus) {
                        "staged_for_review" -> {
                            val msg = response.message?.takeIf { it.isNotBlank() }
                                ?: "Staged on ${device.deviceName} — open Cloak Desktop to review & download."
                            host.updateState {
                                it.copy(
                                    openFaceStagedMessages = it.openFaceStagedMessages + (model.id to msg),
                                    openFaceNeedsRebrowse = false,
                                )
                            }
                            host.postSnackbar(msg)
                        }
                        "already_installed" -> {
                            val msg = response.message?.takeIf { it.isNotBlank() }
                                ?: "Already installed on ${device.deviceName}."
                            host.updateState {
                                it.copy(openFaceStagedMessages = it.openFaceStagedMessages + (model.id to msg))
                            }
                            host.postSnackbar(msg)
                        }
                        "listing_changed_rebrowse" -> {
                            host.updateState { it.copy(openFaceNeedsRebrowse = true) }
                            host.postSnackbar(
                                response.message?.takeIf { it.isNotBlank() }
                                    ?: "Listing changed on OpenFace — refresh to stage the latest revision."
                            )
                        }
                        "blocked_local_lock" -> {
                            host.postSnackbar(
                                response.message?.takeIf { it.isNotBlank() }
                                    ?: "${device.deviceName} is Locked to Local Only — switch Security Profile on desktop first."
                            )
                        }
                        else -> {
                            host.postSnackbar(
                                response.message?.takeIf { it.isNotBlank() }
                                    ?: "Cloak Desktop declined staging (${response.status})."
                            )
                        }
                    }
                }.onFailure { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    if (pairingGeneration.get() != gen) return@launch
                    when {
                        CloakCompanionClient.isListingChangedRebrowse(err) -> {
                            host.updateState { it.copy(openFaceNeedsRebrowse = true) }
                            host.postSnackbar("Listing changed on OpenFace — refresh to stage the latest revision.")
                        }
                        CloakCompanionClient.isEmergencyLocalLockActive(err) -> {
                            host.postSnackbar("${device.deviceName} is Locked to Local Only — switch Security Profile on desktop first.")
                        }
                        (err as? RegentsApiException)?.statusCode == 404 -> {
                            host.updateState { it.copy(openFaceDiscoverUnsupported = true) }
                            host.postSnackbar("Update Cloak Desktop to stage OpenFace models remotely.")
                        }
                        else -> {
                            host.postSnackbar(
                                formatLockedOrError(
                                    device,
                                    err,
                                    "Could not stage on ${device.deviceName}: ${err.message ?: "error"}",
                                )
                            )
                        }
                    }
                }
            } finally {
                host.updateState { it.copy(openFaceStagingModelIds = it.openFaceStagingModelIds - model.id) }
            }
        }
    }

    // --- Priority #7: Aztec / zk.money + Revolut zkTLS Handoff State Machine ---

    fun handleAztecHandoffQr(payload: RegentUniversalQR.Payload.AztecHandoff) {
        val device = host.state.preferences.pairedCloakDevice
        if (device != null && payload.fingerprint != null &&
            device.fingerprint != null &&
            !device.fingerprint.equals(payload.fingerprint, ignoreCase = true)
        ) {
            host.postSnackbar("Blocked: Aztec handoff QR fingerprint does not match paired ${device.deviceName}.")
            return
        }
        host.openModal(ActiveModalSheet.AztecZkMoney)
        if (device == null || !device.confirmed) {
            host.updateState {
                it.copy(aztecHandoffError = "Pair and confirm Cloak Desktop first to load handoff ${payload.sessionId.take(8)}.")
            }
            return
        }
        if (host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) {
            host.updateState { it.copy(aztecHandoffError = CloakCompanionClient.AZTEC_LOCAL_ONLY_BLOCKED_MESSAGE) }
            return
        }
        aztecJob?.cancel()
        val pairGen = pairingGeneration.get()
        val handoffGen = aztecHandoffGen.incrementAndGet()
        aztecJob = host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token.isNullOrBlank()) {
                host.updateState { it.copy(aztecHandoffError = "Cloak Desktop session token missing — re-pair Cloak Desktop.") }
                return@launch
            }
            host.updateState { it.copy(aztecHandoffLoading = true, aztecHandoffError = null) }
            val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
            runCatching {
                host.container.cloakClient.getAztecHandoff(device, token, payload.sessionId, allowTailscale = allowTailscale)
            }.onSuccess { session ->
                if (pairingGeneration.get() != pairGen || aztecHandoffGen.get() != handoffGen) return@launch
                host.updateState { state ->
                    val merged = (listOf(session) + state.aztecHandoffs.filterNot { it.sessionId == session.sessionId })
                    state.copy(
                        aztecHandoffs = merged,
                        activeAztecHandoff = session,
                        aztecHandoffLoading = false,
                        aztecHandoffError = null,
                        aztecVerifiedProof = null,
                        aztecProofErrors = emptyList(),
                    )
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (pairingGeneration.get() != pairGen || aztecHandoffGen.get() != handoffGen) return@launch
                host.updateState {
                    it.copy(
                        aztecHandoffLoading = false,
                        aztecHandoffError = formatLockedOrError(
                            device,
                            err,
                            "Could not load Aztec handoff from ${device.deviceName}: ${err.message ?: "unreachable"}",
                        ),
                    )
                }
            }
        }
    }

    fun refreshAztecHandoffs() {
        val device = host.state.preferences.pairedCloakDevice
        if (device == null || !device.confirmed) {
            host.updateState { it.copy(aztecHandoffLoading = false) }
            return
        }
        if (host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) {
            host.updateState {
                it.copy(
                    aztecHandoffLoading = false,
                    aztecHandoffError = CloakCompanionClient.AZTEC_LOCAL_ONLY_BLOCKED_MESSAGE,
                )
            }
            return
        }
        aztecJob?.cancel()
        val pairGen = pairingGeneration.get()
        val handoffGen = aztecHandoffGen.incrementAndGet()
        aztecJob = host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            host.updateState { it.copy(aztecHandoffLoading = true, aztecHandoffError = null) }
            val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
            runCatching {
                host.container.cloakClient.listAztecHandoffs(device, token, allowTailscale = allowTailscale)
            }.onSuccess { response ->
                if (pairingGeneration.get() != pairGen || aztecHandoffGen.get() != handoffGen) return@launch
                host.updateState { state ->
                    val localWalkthroughs = state.aztecHandoffs.filter { it.isLocalSimulation }
                    val merged = response.handoffs + localWalkthroughs.filter { sim ->
                        response.handoffs.none { it.sessionId == sim.sessionId }
                    }
                    val updatedActive = state.activeAztecHandoff?.let { active ->
                        merged.firstOrNull { it.sessionId == active.sessionId } ?: active
                    }
                    state.copy(
                        aztecHandoffs = merged,
                        activeAztecHandoff = updatedActive,
                        aztecHandoffLoading = false,
                        aztecHandoffError = null,
                    )
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (pairingGeneration.get() != pairGen || aztecHandoffGen.get() != handoffGen) return@launch
                val apiErr = err as? RegentsApiException
                val msg = when {
                    apiErr?.statusCode == 404 ->
                        "Paired ${device.deviceName} does not expose /v1/wallets/aztec/handoffs yet — use Local Sandbox Preview below or update Cloak Desktop."
                    CloakCompanionClient.isEmergencyLocalLockActive(err) ->
                        "${device.deviceName} is Locked to Local Only — switch Security Profile on desktop to sync Aztec handoffs."
                    else -> formatLockedOrError(
                        device,
                        err,
                        "Could not refresh Aztec handoffs: ${err.message ?: "unreachable"}",
                    )
                }
                host.updateState { it.copy(aztecHandoffLoading = false, aztecHandoffError = msg) }
            }
        }
    }

    fun prepareAztecRevolutIntent(
        action: AztecHandoffAction,
        network: AztecNetworkKind,
        fiatCurrency: AztecFiatCurrency,
        fiatAmountMinor: Int,
        targetAsset: AztecTargetAsset,
        zkTlsScheme: AztecZkTlsScheme,
        revolutRevtag: String? = null,
        memoTag: String? = null,
        forceSandboxWalkthrough: Boolean = false,
    ) {
        if (!network.isPreview) {
            host.updateState {
                it.copy(aztecHandoffError = "Aztec Mainnet is locked until audited — choose Aztec Local Sandbox or Aztec Testnet Alpha.")
            }
            return
        }
        val cleanMemo = memoTag?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRevtag = revolutRevtag?.trim()?.takeIf { it.isNotEmpty() }
        val req = AztecCreateHandoffRequest(
            action = action.wire,
            fiatCurrency = fiatCurrency.wire,
            fiatAmountMinor = fiatAmountMinor,
            targetAsset = targetAsset.wire,
            network = network.wire,
            zkTlsScheme = zkTlsScheme.wire,
            revolutRevtag = cleanRevtag,
            memoTag = cleanMemo,
        )
        val reqViolations = req.redactionViolations()
        if (reqViolations.isNotEmpty()) {
            host.updateState { it.copy(aztecHandoffError = reqViolations.first()) }
            return
        }

        val device = host.state.preferences.pairedCloakDevice
        val useLiveDesktop = !forceSandboxWalkthrough &&
            device?.confirmed == true &&
            host.state.supportsAztecZkTls &&
            host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY

        if (!useLiveDesktop) {
            if (!forceSandboxWalkthrough &&
                device?.confirmed == true &&
                host.state.supportsAztecZkTls &&
                host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY
            ) {
                host.updateState { it.copy(aztecHandoffError = CloakCompanionClient.AZTEC_LOCAL_ONLY_BLOCKED_MESSAGE) }
                return
            }
            val now = Instant.now()
            val sessionId = UUID.randomUUID().toString().lowercase(Locale.US)
            val intentHash = AztecLocalProofVerifier.sha256Prefixed(
                "aztec-sandbox-intent-v1|$sessionId|${network.wire}|${fiatCurrency.wire}|$fiatAmountMinor|${targetAsset.wire}"
                    .toByteArray(Charsets.UTF_8)
            )
            val recipientCommitment = AztecLocalProofVerifier.sha256Prefixed(
                "aztec-sandbox-recipient-v1|$sessionId|${cleanMemo ?: "sandbox.oxidestaging.eth"}"
                    .toByteArray(Charsets.UTF_8)
            )
            val displayAmt = fiatCurrency.formatMinorUnits(fiatAmountMinor)
            val revtag = cleanRevtag?.let { if (it.startsWith("@")) it else "@$it" } ?: "@revolut-aztec-sandbox"
            val simulated = AztecZkTlsHandoffSession(
                sessionId = sessionId,
                status = AztecHandoffStatus.INTENT_READY.wire,
                action = action.wire,
                network = network.wire,
                isPreviewNetwork = true,
                fiatRail = "revolut",
                revolutRevtag = revtag,
                revolutPayUrl = "https://revolut.me/${revtag.removePrefix("@")}",
                expectedAmountDisplay = displayAmt,
                fiatCurrency = fiatCurrency.wire,
                fiatAmountMinor = fiatAmountMinor,
                targetAsset = targetAsset.wire,
                zkTlsScheme = zkTlsScheme.wire,
                notaryLabel = "${zkTlsScheme.defaultNotary} (Sandbox Preview)",
                intentHash = intentHash,
                recipientCommitment = recipientCommitment,
                aztecRecipientShort = "0xaz7e..9c01",
                torRouted = network.requiresTor,
                localProofVerified = false,
                memoTag = cleanMemo,
                revision = 1L,
                createdAt = now.toString(),
                expiresAt = now.plusSeconds(15 * 60L).toString(),
                updatedAt = now.toString(),
                isLocalSimulation = true,
            )
            host.updateState { state ->
                state.copy(
                    aztecHandoffs = listOf(simulated) + state.aztecHandoffs.filterNot { it.sessionId == simulated.sessionId },
                    activeAztecHandoff = simulated,
                    aztecHandoffError = null,
                    aztecVerifiedProof = null,
                    aztecProofErrors = emptyList(),
                )
            }
            host.postSnackbar("Prepared Sandbox preview intent ($displayAmt → ${targetAsset.displayLabel})")
            return
        }

        val liveDevice = device
        aztecJob?.cancel()
        val pairGen = pairingGeneration.get()
        val handoffGen = aztecHandoffGen.incrementAndGet()
        aztecJob = host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token.isNullOrBlank()) {
                host.updateState { it.copy(aztecHandoffError = "Cloak Desktop session token missing — re-pair Cloak Desktop.") }
                return@launch
            }
            host.updateState { it.copy(aztecHandoffLoading = true, aztecHandoffError = null) }
            val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
            runCatching {
                host.container.cloakClient.createAztecHandoff(liveDevice, token, req, allowTailscale = allowTailscale)
            }.onSuccess { created ->
                if (pairingGeneration.get() != pairGen || aztecHandoffGen.get() != handoffGen) return@launch
                host.updateState { state ->
                    state.copy(
                        aztecHandoffs = listOf(created) + state.aztecHandoffs.filterNot { it.sessionId == created.sessionId },
                        activeAztecHandoff = created,
                        aztecHandoffLoading = false,
                        aztecHandoffError = null,
                        aztecVerifiedProof = null,
                        aztecProofErrors = emptyList(),
                    )
                }
                host.postSnackbar("Prepared shielded intent on ${liveDevice.deviceName}")
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (pairingGeneration.get() != pairGen || aztecHandoffGen.get() != handoffGen) return@launch
                host.updateState {
                    it.copy(
                        aztecHandoffLoading = false,
                        aztecHandoffError = formatLockedOrError(
                            liveDevice,
                            err,
                            "Could not prepare Aztec intent: ${err.message ?: "error"}",
                        ),
                    )
                }
            }
        }
    }

    fun selectAztecHandoff(session: AztecZkTlsHandoffSession) {
        host.updateState {
            it.copy(
                activeAztecHandoff = session,
                aztecHandoffError = null,
                aztecVerifiedProof = null,
                aztecProofErrors = emptyList(),
            )
        }
    }

    fun clearActiveAztecHandoff() {
        host.updateState {
            it.copy(
                activeAztecHandoff = null,
                aztecVerifiedProof = null,
                aztecProofErrors = emptyList(),
                aztecHandoffError = null,
            )
        }
    }

    fun markAztecRevolutPaymentInitiated(session: AztecZkTlsHandoffSession) {
        val updated = session.copy(
            status = AztecHandoffStatus.PAYMENT_INITIATED.wire,
            revision = session.revision + 1L,
            updatedAt = Instant.now().toString(),
        )
        host.updateState { state ->
            state.copy(
                activeAztecHandoff = updated,
                aztecHandoffs = state.aztecHandoffs.map { if (it.sessionId == updated.sessionId) updated else it },
            )
        }
    }

    fun verifyLocalAztecZkTlsProof(
        session: AztecZkTlsHandoffSession,
        rawProofPayloadText: String?,
        nullifierHashInput: String?,
        useSandboxPreviewProof: Boolean = false,
    ) {
        val handoffGen = aztecHandoffGen.incrementAndGet()
        host.scope.launch {
            host.updateState { it.copy(aztecProofBusy = true, aztecProofErrors = emptyList(), aztecHandoffError = null) }
            val result = withContext(Dispatchers.Default) {
                if (useSandboxPreviewProof) {
                    AztecLocalProofVerifier.buildSandboxPreviewProof(session)
                } else {
                    val rawBytes = rawProofPayloadText.orEmpty().trim().toByteArray(Charsets.UTF_8)
                    AztecLocalProofVerifier.verify(
                        session = session,
                        proofPayloadBytes = rawBytes,
                        nullifierHash = nullifierHashInput.orEmpty(),
                    )
                }
            }
            if (aztecHandoffGen.get() != handoffGen) return@launch
            when (result) {
                is AztecLocalProofVerifier.VerificationResult.Verified -> {
                    val updated = session.copy(
                        status = AztecHandoffStatus.PROOF_VERIFIED_LOCALLY.wire,
                        localProofVerified = true,
                        proofCommitment = result.submission.proofCommitment,
                        nullifierHash = result.submission.nullifierHash,
                        revision = session.revision + 1L,
                        updatedAt = Instant.now().toString(),
                    )
                    host.updateState { state ->
                        state.copy(
                            aztecProofBusy = false,
                            aztecVerifiedProof = result,
                            aztecProofErrors = emptyList(),
                            activeAztecHandoff = updated,
                            aztecHandoffs = state.aztecHandoffs.map { if (it.sessionId == updated.sessionId) updated else it },
                        )
                    }
                    host.postSnackbar("Local zkTLS proof verified — zero banking PII detected")
                }
                is AztecLocalProofVerifier.VerificationResult.Rejected -> {
                    host.updateState {
                        it.copy(
                            aztecProofBusy = false,
                            aztecVerifiedProof = null,
                            aztecProofErrors = result.reasons,
                        )
                    }
                    host.postSnackbar(result.reasons.firstOrNull() ?: "Local proof verification rejected.")
                }
            }
        }
    }

    fun submitVerifiedAztecProof(session: AztecZkTlsHandoffSession) {
        val verified = host.state.aztecVerifiedProof
        if (verified == null || verified.submission.sessionId != session.sessionId) {
            host.postSnackbar("Verify the local zkTLS proof on this device before submitting.")
            return
        }

        if (session.isLocalSimulation) {
            val now = Instant.now()
            val approvalId = UUID.randomUUID().toString().lowercase(Locale.US)
            val approvalKind = if (session.resolvedAction == AztecHandoffAction.CLAIM) {
                CloakRemoteApprovalKind.AZTEC_ZKTLS_CLAIM
            } else {
                CloakRemoteApprovalKind.AZTEC_ZKTLS_FUND
            }
            val stage = if (approvalKind == CloakRemoteApprovalKind.AZTEC_ZKTLS_CLAIM) {
                CloakApprovalStage.EXECUTE.wire
            } else {
                CloakApprovalStage.CLAIM_OR_FUND.wire
            }
            val postureHash = AztecLocalProofVerifier.sha256Prefixed("android-aztec-sandbox-posture-v1".toByteArray(Charsets.UTF_8))
            val previewApproval = CloakPendingApproval(
                id = approvalId,
                kind = approvalKind.wire,
                title = "Aztec ${session.targetAsset} · ${session.expectedAmountDisplay}",
                summary = "Local Sandbox walkthrough: co-sign verified Revolut zkTLS proof commitment on ${session.resolvedNetwork.label} (no real funds moved).",
                amountMicroUSD = session.fiatAmountMinor.toLong() * 10_000L,
                formattedAmount = session.expectedAmountDisplay,
                sourceRail = "revolut_zktls",
                destinationRail = session.network,
                destinationAddress = session.aztecRecipientShort ?: "0xaz7e..9c01",
                deviceName = SANDBOX_PREVIEW_DEVICE_NAME,
                status = "pending",
                createdAt = now.toString(),
                expiresAt = session.expiresAt ?: now.plusSeconds(600L).toString(),
                challengeNonce = "sandbox-${approvalId.take(12)}",
                aztecZkTlsMetadata = CloakApprovalAztecZkTlsMetadata(
                    protocolBadge = "Aztec · zk.money Preview",
                    network = session.network,
                    isPreviewNetwork = true,
                    fiatRail = "revolut",
                    fiatAmountDisplay = session.expectedAmountDisplay,
                    zkTlsScheme = verified.submission.proofScheme,
                    notaryLabel = verified.submission.notaryLabel,
                    proofCommitment = verified.submission.proofCommitment,
                    nullifierHash = verified.submission.nullifierHash,
                    aztecRecipientShort = session.aztecRecipientShort ?: "0xaz7e..9c01",
                    torRouted = session.torRouted || session.resolvedNetwork == AztecNetworkKind.TESTNET,
                    localProofVerified = true,
                    warnings = listOf(
                        "Preview walkthrough (${session.resolvedNetwork.label}): zero real Revolut transfers or Mainnet funds.",
                        "Zero banking credentials, IBANs, or cookies were transmitted — only the SHA-256 commitment.",
                    ),
                ),
                schemaVersion = 3,
                stage = stage,
                artifactOrArgsSha256 = verified.artifactOrArgsSha256,
                currency = session.fiatCurrency,
                policyEpoch = 1L,
                postureHash = postureHash,
                approvingPrincipalId = host.state.currentAccount.privyUserId.orEmpty(),
            )
            val awaiting = session.copy(
                status = AztecHandoffStatus.AWAITING_DESKTOP_APPROVAL.wire,
                approvalId = approvalId,
                revision = session.revision + 1L,
                updatedAt = now.toString(),
            )
            host.updateState { state ->
                state.copy(
                    activeAztecHandoff = awaiting,
                    aztecHandoffs = state.aztecHandoffs.map { if (it.sessionId == awaiting.sessionId) awaiting else it },
                    cloakApprovals = listOf(previewApproval) + state.cloakApprovals.filterNot { it.id == approvalId },
                    activeModal = ActiveModalSheet.Approval(RegentApprovalTarget.CloakRemote(previewApproval)),
                )
            }
            return
        }

        val device = host.state.preferences.pairedCloakDevice
        if (device == null || !device.confirmed) {
            host.postSnackbar("Pair and confirm Cloak Desktop first.")
            return
        }
        if (host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) {
            host.postSnackbar(CloakCompanionClient.AZTEC_LOCAL_ONLY_BLOCKED_MESSAGE)
            return
        }
        aztecJob?.cancel()
        val pairGen = pairingGeneration.get()
        val handoffGen = aztecHandoffGen.incrementAndGet()
        aztecJob = host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token.isNullOrBlank()) {
                host.postSnackbar("Cloak Desktop session token missing — re-pair Cloak Desktop.")
                return@launch
            }
            host.updateState { it.copy(aztecProofBusy = true, aztecHandoffError = null) }
            val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
            runCatching {
                host.container.cloakClient.submitAztecHandoffProof(
                    device = device,
                    bearerToken = token,
                    sessionId = session.sessionId,
                    request = verified.submission,
                    allowTailscale = allowTailscale,
                )
            }.onSuccess { updatedSession ->
                if (pairingGeneration.get() != pairGen ||
                    aztecHandoffGen.get() != handoffGen ||
                    host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY
                ) return@launch
                var fetchedApproval: CloakPendingApproval? = null
                val approvalId = updatedSession.approvalId?.trim()?.takeIf { it.isNotEmpty() }
                if (approvalId != null) {
                    fetchedApproval = try {
                        host.container.cloakClient.fetchApproval(device, token, approvalId)
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                }
                // Re-verify generation tokens & LOCAL_ONLY policy after fetchApproval suspension.
                if (pairingGeneration.get() != pairGen ||
                    aztecHandoffGen.get() != handoffGen ||
                    host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY
                ) return@launch
                host.updateState { state ->
                    val nextApprovals = if (fetchedApproval != null) {
                        listOf(fetchedApproval) + state.cloakApprovals.filterNot { it.id == fetchedApproval.id }
                    } else {
                        state.cloakApprovals
                    }
                    state.copy(
                        aztecProofBusy = false,
                        activeAztecHandoff = updatedSession,
                        aztecHandoffs = state.aztecHandoffs.map {
                            if (it.sessionId == updatedSession.sessionId) updatedSession else it
                        },
                        cloakApprovals = nextApprovals,
                        activeModal = if (fetchedApproval != null) {
                            ActiveModalSheet.Approval(RegentApprovalTarget.CloakRemote(fetchedApproval))
                        } else {
                            state.activeModal
                        },
                    )
                }
                host.postSnackbar(
                    if (fetchedApproval != null) {
                        "Desktop verified proof — review & co-sign with biometrics"
                    } else {
                        "Proof submitted to ${device.deviceName} (${updatedSession.resolvedStatus.label})"
                    }
                )
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (pairingGeneration.get() != pairGen || aztecHandoffGen.get() != handoffGen) return@launch
                val apiErr = err as? RegentsApiException
                val message = when (apiErr?.statusCode) {
                    409 -> "This zkTLS proof nullifier was already used — generate a fresh Revolut payment proof."
                    422 -> "Desktop rejected proof verification: ${apiErr.body?.take(140) ?: "public signals mismatch"}."
                    403 -> "${device.deviceName} blocked proof submission (Local-Only or Mainnet safety lock)."
                    else -> formatLockedOrError(
                        device,
                        err,
                        "Proof submission failed: ${err.message ?: "error"}",
                    )
                }
                host.updateState { it.copy(aztecProofBusy = false, aztecHandoffError = message) }
                host.postSnackbar(message)
            }
        }
    }

    fun setCloakAppsPaused(paused: Boolean) {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        val gen = pairingGeneration.get()
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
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
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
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
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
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
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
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
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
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
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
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
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token != null) {
                runCatching { host.container.cloakClient.acknowledgeTransfer(device, token, transcript.id) }
            }
            host.postSnackbar("Imported '${transcript.title}' from Cloak Desktop")
        }
    }

    fun submitCloakApprovalDecision(activity: FragmentActivity?, approval: CloakPendingApproval, approved: Boolean) {
        val isLocalSandboxApproval = approval.deviceName == SANDBOX_PREVIEW_DEVICE_NAME &&
            approval.isAztecZkTlsAction &&
            host.state.aztecHandoffs.any { it.isLocalSimulation && it.approvalId == approval.id }
        val device = host.state.preferences.pairedCloakDevice
        if (!isLocalSandboxApproval && device == null) return
        if (!isLocalSandboxApproval &&
            host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY
        ) {
            host.postSnackbar("Blocked: remote Cloak Desktop approvals are disabled while Android is in Local-Only mode.")
            return
        }
        val nonce = approval.challengeNonce.trim()
        if (nonce.isEmpty()) {
            host.postSnackbar("Blocked: desktop approval is missing a required challenge nonce.")
            return
        }
        if (approved && approval.safetyBlockReason != null) {
            host.postSnackbar(approval.safetyBlockReason ?: "Blocked by Pillar 3 private-money safety guardrail.")
            return
        }
        val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Regents Android" }
        // Validate ApprovalBindingV3 BEFORE invoking biometrics so malformed v3
        // approvals never prompt the user or trigger signing.
        val preValidatedBindingV3 = if (approval.isBindingV3) {
            approval.toApprovalBindingV3(approvingDeviceId = deviceLabel) ?: run {
                host.postSnackbar(
                    approval.bindingV3ValidationError
                        ?: "Blocked: approval is missing required ApprovalBindingV3 verification fields — refresh from desktop."
                )
                return
            }
        } else {
            null
        }
        host.scope.launch {
            host.beginAction()
            try {
                var biometricVerified = false
                if (approved) {
                    val amountNote = approval.displayAmountText?.let { " · $it" }.orEmpty()
                    val bio = BiometricGate.authenticate(
                        activity,
                        if (approval.isPrivateMoneyRail) "Co-Sign Private Money Intent" else "Approve Desktop Action",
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
                val decisionStr = if (approved) "approved" else "rejected"
                if (isLocalSandboxApproval) {
                    val binding = preValidatedBindingV3 ?: return@launch
                    val deviceSignature = host.container.secureVaultStore.signCloakApprovalBindingV3(
                        binding = binding,
                        decision = decisionStr,
                    )
                    if (deviceSignature == null) {
                        host.postSnackbar("Android Keystore could not sign this preview approval.")
                        return@launch
                    }
                    val nowIso = Instant.now().toString()
                    val nextStatus = if (approved) {
                        AztecHandoffStatus.SETTLED_SHIELDED.wire
                    } else {
                        AztecHandoffStatus.REJECTED.wire
                    }
                    val noteCommit = if (approved) {
                        AztecLocalProofVerifier.sha256Prefixed("aztec-sandbox-note-v1|${approval.id}|$deviceSignature".toByteArray(Charsets.UTF_8))
                    } else {
                        null
                    }
                    host.updateState { state ->
                        val updatedList = state.aztecHandoffs.map { s ->
                            if (s.approvalId == approval.id) {
                                s.copy(
                                    status = nextStatus,
                                    noteCommitment = noteCommit,
                                    revision = s.revision + 1L,
                                    updatedAt = nowIso,
                                )
                            } else {
                                s
                            }
                        }
                        val updatedActive = state.activeAztecHandoff?.let { active ->
                            updatedList.firstOrNull { it.sessionId == active.sessionId } ?: active
                        }
                        state.copy(
                            activeModal = ActiveModalSheet.AztecZkMoney,
                            cloakApprovals = state.cloakApprovals.filterNot { it.id == approval.id },
                            aztecHandoffs = updatedList,
                            activeAztecHandoff = updatedActive,
                            settlementBurstKey = if (approved) System.currentTimeMillis() else state.settlementBurstKey,
                        )
                    }
                    host.postSnackbar(
                        if (approved) {
                            "Signed Aztec Sandbox ApprovalBindingV3 with Android Keystore P-256 (preview only)"
                        } else {
                            "Rejected Aztec Sandbox preview approval"
                        }
                    )
                    return@launch
                }
                val pairedDevice = device ?: return@launch
                val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
                if (token.isNullOrBlank()) {
                    // C15: Surface clear error when bearer token is missing instead of silently returning.
                    host.postSnackbar("Cloak Desktop session token missing — re-pair Cloak Desktop.")
                    return@launch
                }
                val decisionBody = if (approval.isBindingV3) {
                    val binding = preValidatedBindingV3 ?: return@launch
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
                runCatching { host.container.cloakClient.submitApprovalDecision(pairedDevice, token, approval.id, decisionBody) }
                    .onSuccess {
                        host.updateState { state ->
                            state.copy(
                                activeModal = null,
                                cloakApprovals = state.cloakApprovals.filterNot { it.id == approval.id },
                                settlementBurstKey = if (approved) System.currentTimeMillis() else state.settlementBurstKey,
                            )
                        }
                        if (approval.isAztecZkTlsAction) refreshAztecHandoffs()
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
                            host.postSnackbar(CloakCompanionClient.formatPairingError(err, pairedDevice.deviceName))
                        } else {
                            host.postSnackbar("Decision failed: ${err.message}")
                        }
                    }
            } finally {
                host.endAction()
            }
        }
    }

    fun unpairCloakDesktop() {
        val device = host.state.preferences.pairedCloakDevice ?: return
        // C14: Bump generation and cancel active refresh/polling BEFORE unpairing so stale refreshes never restore device.
        pairingGeneration.incrementAndGet()
        aztecHandoffGen.incrementAndGet()
        refreshJob?.cancel()
        refreshJob = null
        confirmationPollJob?.cancel()
        confirmationPollJob = null
        openFaceDiscoverJob?.cancel()
        openFaceDiscoverJob = null
        aztecJob?.cancel()
        aztecJob = null
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token != null) runCatching { host.container.cloakClient.unpairDevice(device, token) }
            host.container.secureVaultStore.removeSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            host.container.preferencesRepository.setPairedCloakDevice(null)
            host.updateState {
                it.copy(
                    cloakWallets = null,
                    cloakControlStatus = null,
                    cloakLockdownState = null,
                    cloakLockdownNote = null,
                    cloakMeshModels = emptyList(),
                    openFaceDiscoverResponse = null,
                    openFaceDiscoverLoading = false,
                    openFaceDiscoverError = null,
                    openFaceDiscoverUnsupported = false,
                    openFaceStagingModelIds = emptySet(),
                    openFaceStagedMessages = emptyMap(),
                    openFaceNeedsRebrowse = false,
                    aztecHandoffs = emptyList(),
                    activeAztecHandoff = null,
                    aztecHandoffLoading = false,
                    aztecHandoffError = null,
                    aztecProofBusy = false,
                    aztecVerifiedProof = null,
                    aztecProofErrors = emptyList(),
                    availableModels = it.availableModels.filter { m ->
                        m.route != InferenceRoute.CLOAK_DESKTOP || m.id == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
                    },
                    cloakApprovals = emptyList(),
                    incomingCloakTranscripts = emptyList(),
                )
            }
            host.postSnackbar("Unpaired Cloak Desktop")
        }
    }

    fun refreshScreenshotFolders() {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { host.container.cloakClient.listScreenshotFolders(device, token) }
                .onSuccess { folders -> host.updateState { it.copy(screenshotFolders = folders) } }
                .onFailure { host.postSnackbar("Failed to load screenshot folders: ${it.message}") }
        }
    }

    fun searchScreenshots(query: String, folderId: String?) {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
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
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { host.container.cloakClient.fetchScreenshotResultBytes(device, token, searchId, resultId) }
                .onSuccess { bytes -> host.updateState { it.copy(screenshotPreviews = it.screenshotPreviews + (resultId to bytes)) } }
                .onFailure { host.postSnackbar("Preview failed: ${it.message}") }
        }
    }

    fun clearScreenshotSearch(searchId: String) {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { host.container.cloakClient.deleteScreenshotSearch(device, token, searchId) }
            host.updateState { it.copy(screenshotSearchSession = null, screenshotPreviews = emptyMap()) }
        }
    }

    companion object {
        const val SANDBOX_PREVIEW_DEVICE_NAME = "Aztec Local Sandbox (Preview)"
    }
}
