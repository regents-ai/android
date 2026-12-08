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
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.data.security.SecureVaultStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns Cloak Desktop Companion v2: LAN mDNS discovery, pairing, 5-rail HMAC wallet summary,
 * `.cloakvault` Recovery Guardian, bidirectional transcript handoff, remote biometric approvals,
 * and private desktop screenshot search (mirroring iOS `CloakCompanionStore.swift`).
 */
class CloakCompanionStore(
    private val host: RegentsStoreHost,
    private val onPersistImportedThread: suspend (ChatThread) -> Unit,
) {
    private val approvalInFlight = AtomicBoolean(false)

    fun startLanDiscovery() {
        host.container.cloakNsdDiscovery.startDiscovery()
    }

    fun pairCloakDesktop(payload: RegentUniversalQR.Payload.CloakPairing) {
        host.scope.launch {
            host.updateState { it.copy(isSubmittingAction = true) }
            runCatching {
                host.container.cloakClient.pairDevice(
                    endpointUrl = payload.endpointUrl,
                    tailscaleUrl = payload.tailscaleUrl,
                    inviteToken = payload.pairingCode,
                    fallbackDeviceName = payload.deviceName ?: "Cloak Desktop",
                    fingerprint = payload.fingerprint,
                    platform = payload.platform,
                    mobileDeviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                )
            }.onSuccess { result ->
                host.container.secureVaultStore.putSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN, result.bearerToken)
                host.container.preferencesRepository.setPairedCloakDevice(result.device)
                host.updateState { it.copy(isSubmittingAction = false) }
                host.postSnackbar(
                    if (result.device.confirmed) "Paired Cloak Desktop (${result.device.deviceName})"
                    else "Approve pairing on ${result.device.deviceName} to complete"
                )
                refreshCompanionState(result.device)
            }.onFailure { err ->
                host.updateState { it.copy(isSubmittingAction = false) }
                host.postSnackbar("Cloak pairing failed: ${err.message}")
            }
        }
    }

    fun refreshCompanionState(device: CloakPairedDevice) {
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            var active = device
            if (!device.confirmed) {
                runCatching { host.container.cloakClient.confirmDeviceStatus(device, token) }.onSuccess { updated ->
                    active = updated
                    host.container.preferencesRepository.setPairedCloakDevice(updated)
                }
            }
            if (!active.confirmed) return@launch
            val allowTailscale = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
            runCatching { host.container.cloakClient.getWalletsSummary(active, token) }
                .onSuccess { summary -> host.updateState { it.copy(cloakWallets = summary) } }
            runCatching { host.container.cloakClient.getControlStatus(active, token) }
                .onSuccess { control -> applyControlStatus(active, control) }
            runCatching { host.container.cloakClient.fetchRemoteModels(active, token, allowTailscale = allowTailscale) }
                .onSuccess { models -> applyCloakMeshModels(models) }
            runCatching { host.container.cloakClient.getPendingApprovals(active, token) }
                .onSuccess { approvals -> host.updateState { it.copy(cloakApprovals = approvals) } }
            runCatching { host.container.cloakClient.fetchIncomingTranscripts(active, token) }
                .onSuccess { list -> host.updateState { it.copy(incomingCloakTranscripts = list) } }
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
                    host.postSnackbar("Remote models sync failed: ${err.message}")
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

    private suspend fun applyControlStatus(device: CloakPairedDevice, status: CloakRemoteControlStatus) {
        host.updateState { it.copy(cloakControlStatus = status) }
        val resolved = status.resolvedPlatform.wire
        if (resolved != "unknown" && device.platform != resolved) {
            host.container.preferencesRepository.setPairedCloakDevice(device.copy(platform = resolved))
        }
    }

    fun setCloakAppsPaused(paused: Boolean) {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            host.updateState { it.copy(isSubmittingAction = true) }
            runCatching { host.container.cloakClient.setAppsPaused(device, token, paused) }
                .onSuccess { status ->
                    applyControlStatus(device, status)
                    host.updateState { it.copy(isSubmittingAction = false) }
                    host.postSnackbar(if (paused) "Paused CloakDoor apps on ${device.deviceName}" else "Resumed CloakDoor apps on ${device.deviceName}")
                }
                .onFailure { err ->
                    host.updateState { it.copy(isSubmittingAction = false) }
                    host.postSnackbar("CloakDoor toggle failed: ${err.message}")
                }
        }
    }

    fun setCloakEarnServing(provider: String, start: Boolean) {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            host.updateState { it.copy(isSubmittingAction = true) }
            runCatching { host.container.cloakClient.setEarnServing(device, token, provider, start) }
                .onSuccess { status ->
                    applyControlStatus(device, status)
                    host.updateState { it.copy(isSubmittingAction = false) }
                    host.postSnackbar(if (start) "Started $provider idle earn" else "Stopped $provider idle earn")
                }
                .onFailure { err ->
                    host.updateState { it.copy(isSubmittingAction = false) }
                    host.postSnackbar("Idle earn update failed: ${err.message}")
                }
        }
    }

    fun lockCloakDesktopToLocalOnly() {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            host.updateState { it.copy(isSubmittingAction = true) }
            runCatching { host.container.cloakClient.lockDesktopToLocalOnly(device, token) }
                .onSuccess { status ->
                    applyControlStatus(device, status)
                    host.updateState { it.copy(isSubmittingAction = false) }
                    host.postSnackbar("Locked ${device.deviceName} strictly to Local Only")
                }
                .onFailure { err ->
                    host.updateState { it.copy(isSubmittingAction = false) }
                    host.postSnackbar("Emergency lock failed: ${err.message}")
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
                .onFailure { host.postSnackbar("Cloak wallet sync failed: ${it.message}") }
        }
    }

    fun syncCloakGuardianVault(activity: FragmentActivity? = null) {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            host.updateState { it.copy(isSubmittingAction = true, cloakGuardianStatus = "Syncing & verifying HMAC…") }
            try {
                val bundle = runCatching { host.container.cloakClient.getGuardianBundle(device, token) }.getOrElse { err ->
                    host.updateState { it.copy(cloakGuardianStatus = err.message) }
                    host.postSnackbar("Guardian sync failed: ${err.message}")
                    return@launch
                }
                val encodedJson = withContext(Dispatchers.Default) { host.json.encodeToString(bundle) }

                // Prefer hardware biometric CryptoObject sealing via Keystore AES-256-GCM key.
                val encryptCipher = host.container.secureVaultStore.createGuardianBiometricCipher(iv = null)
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
                                host.container.secureVaultStore.saveGuardianBundleWithCipher(encodedJson, unlockedCipher)
                            } else {
                                false
                            }
                        }
                        is BiometricGate.CryptoResult.Unavailable -> {
                            // Device has no Strong Biometric hardware enrolled; require fail-closed device credential.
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

                host.updateState {
                    it.copy(
                        cloakGuardianBundle = bundle,
                        hasSealedGuardianBackup = true,
                        cloakGuardianStatus = "Verified & sealed with biometric Android Keystore",
                    )
                }
                host.postSnackbar("Cloak Guardian vault synced & sealed")
            } finally {
                host.updateState { it.copy(isSubmittingAction = false) }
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
        val device = host.state.preferences.pairedCloakDevice ?: return
        val nonce = approval.challengeNonce.trim()
        if (nonce.isEmpty()) {
            host.postSnackbar("Blocked: desktop approval is missing a required challenge nonce.")
            return
        }
        if (approved && approval.safetyBlockReason != null) {
            host.postSnackbar(approval.safetyBlockReason ?: "Blocked by Pillar 3 private-money safety guardrail.")
            return
        }
        if (!approvalInFlight.compareAndSet(false, true)) return
        host.scope.launch {
            host.updateState { it.copy(isSubmittingAction = true) }
            try {
                var biometricVerified = false
                if (approved) {
                    val bio = BiometricGate.authenticate(
                        activity,
                        if (approval.isPrivateMoneyRail) "Co-Sign Private Money Intent" else "Approve Desktop Action",
                        "Verify identity for ${approval.deviceName}",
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
                    biometricVerified = true
                }
                val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
                val decisionStr = if (approved) "approved" else "rejected"
                val deviceSignature = host.container.secureVaultStore.signCloakApprovalDecision(
                    approvalId = approval.id,
                    challengeNonce = nonce,
                    decision = decisionStr,
                )
                val decisionBody = CloakRemoteApprovalDecisionRequest(
                    decision = decisionStr,
                    challengeNonce = nonce,
                    biometricVerified = biometricVerified,
                    decidedByDevice = "${Build.MANUFACTURER} ${Build.MODEL}",
                    signature = deviceSignature,
                )
                runCatching { host.container.cloakClient.submitApprovalDecision(device, token, approval.id, decisionBody) }
                    .onSuccess {
                        host.updateState { state ->
                            state.copy(
                                activeModal = null,
                                cloakApprovals = state.cloakApprovals.filterNot { it.id == approval.id },
                                settlementBurstKey = if (approved) System.currentTimeMillis() else state.settlementBurstKey,
                            )
                        }
                        host.syncHomeScreenWidget()
                        host.postSnackbar(if (approved) "Approved on ${approval.deviceName}" else "Rejected on ${approval.deviceName}")
                    }
                    .onFailure { err ->
                        host.postSnackbar("Decision failed: ${err.message}")
                    }
            } finally {
                host.updateState { it.copy(isSubmittingAction = false) }
                approvalInFlight.set(false)
            }
        }
    }

    fun unpairCloakDesktop() {
        val device = host.state.preferences.pairedCloakDevice ?: return
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token != null) runCatching { host.container.cloakClient.unpairDevice(device, token) }
            host.container.secureVaultStore.removeSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            host.container.preferencesRepository.setPairedCloakDevice(null)
            host.updateState {
                it.copy(
                    cloakWallets = null,
                    cloakControlStatus = null,
                    cloakMeshModels = emptyList(),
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
            host.updateState { it.copy(isSubmittingAction = true) }
            runCatching { host.container.cloakClient.startScreenshotSearch(device, token, query, folderId) }
                .onSuccess { session -> host.updateState { it.copy(isSubmittingAction = false, screenshotSearchSession = session) } }
                .onFailure { err ->
                    host.updateState { it.copy(isSubmittingAction = false) }
                    host.postSnackbar("Screenshot search failed: ${err.message}")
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
}
