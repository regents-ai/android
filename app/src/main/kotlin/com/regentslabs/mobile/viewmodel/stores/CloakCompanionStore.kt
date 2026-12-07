package com.regentslabs.mobile.viewmodel.stores

import android.os.Build
import androidx.fragment.app.FragmentActivity
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.data.security.SecureVaultStore
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

/**
 * Owns Cloak Desktop Companion v2: LAN mDNS discovery, pairing, 5-rail HMAC wallet summary,
 * `.cloakvault` Recovery Guardian, bidirectional transcript handoff, remote biometric approvals,
 * and private desktop screenshot search (mirroring iOS `CloakCompanionStore.swift`).
 */
class CloakCompanionStore(
    private val host: RegentsStoreHost,
    private val onPersistImportedThread: suspend (ChatThread) -> Unit,
) {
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
            runCatching { host.container.cloakClient.getWalletsSummary(active, token) }
                .onSuccess { summary -> host.updateState { it.copy(cloakWallets = summary) } }
            runCatching { host.container.cloakClient.getControlStatus(active, token) }
                .onSuccess { control -> applyControlStatus(active, control) }
            runCatching { host.container.cloakClient.getPendingApprovals(active, token) }
                .onSuccess { approvals -> host.updateState { it.copy(cloakApprovals = approvals) } }
            runCatching { host.container.cloakClient.fetchIncomingTranscripts(active, token) }
                .onSuccess { list -> host.updateState { it.copy(incomingCloakTranscripts = list) } }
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

    fun syncCloakGuardianVault() {
        val device = host.state.preferences.pairedCloakDevice ?: return host.postSnackbar("Pair Cloak Desktop first.")
        host.scope.launch {
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            host.updateState { it.copy(isSubmittingAction = true, cloakGuardianStatus = "Syncing & verifying HMAC…") }
            runCatching { host.container.cloakClient.getGuardianBundle(device, token) }
                .onSuccess { bundle ->
                    host.container.secureVaultStore.saveGuardianBundleJson(host.json.encodeToString(bundle))
                    host.updateState {
                        it.copy(
                            isSubmittingAction = false,
                            cloakGuardianBundle = bundle,
                            cloakGuardianStatus = "Verified & sealed in Android Keystore",
                        )
                    }
                    host.postSnackbar("Cloak Guardian vault synced & verified")
                }
                .onFailure { err ->
                    host.updateState { it.copy(isSubmittingAction = false, cloakGuardianStatus = err.message) }
                    host.postSnackbar("Guardian sync failed: ${err.message}")
                }
        }
    }

    fun verifyGuardianBiometric(activity: FragmentActivity?) {
        host.scope.launch {
            when (BiometricGate.authenticate(activity, "Verify Guardian Vault", "Confirm hardware biometrics")) {
                BiometricGate.Result.Authenticated -> host.updateState {
                    it.copy(cloakGuardianStatus = "Biometric verification passed · Integrity confirmed")
                }
                else -> host.postSnackbar("Biometric check did not complete")
            }
        }
    }

    fun deleteGuardianBackup() {
        host.scope.launch {
            host.container.secureVaultStore.deleteGuardianBundle()
            host.updateState { it.copy(cloakGuardianBundle = null, cloakGuardianStatus = "Local backup deleted") }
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
        host.scope.launch {
            if (approved) {
                val bio = BiometricGate.authenticate(activity, "Approve Desktop Action", "Verify identity for ${approval.deviceName}")
                if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) return@launch
            }
            val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            host.updateState { it.copy(isSubmittingAction = true) }
            val decisionBody = CloakRemoteApprovalDecisionRequest(
                decision = if (approved) "approved" else "rejected",
                challengeNonce = approval.challengeNonce.ifBlank { approval.id },
                biometricVerified = approved,
                decidedByDevice = "${Build.MANUFACTURER} ${Build.MODEL}",
            )
            runCatching { host.container.cloakClient.submitApprovalDecision(device, token, approval.id, decisionBody) }
                .onSuccess {
                    host.updateState { state ->
                        state.copy(
                            isSubmittingAction = false,
                            activeModal = null,
                            cloakApprovals = state.cloakApprovals.filterNot { it.id == approval.id },
                            settlementBurstKey = if (approved) System.currentTimeMillis() else state.settlementBurstKey,
                        )
                    }
                    host.syncHomeScreenWidget()
                    host.postSnackbar(if (approved) "Approved on ${approval.deviceName}" else "Rejected on ${approval.deviceName}")
                }
                .onFailure { err ->
                    host.updateState { it.copy(isSubmittingAction = false) }
                    host.postSnackbar("Decision failed: ${err.message}")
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
