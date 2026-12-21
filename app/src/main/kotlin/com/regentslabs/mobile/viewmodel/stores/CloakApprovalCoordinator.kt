package com.regentslabs.mobile.viewmodel.stores

import android.os.Build
import androidx.fragment.app.FragmentActivity
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.AztecHandoffStatus
import com.regentslabs.mobile.core.model.AztecLocalProofVerifier
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentApprovalTarget
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Isolated security coordinator owning Cloak Desktop remote approval validation
 * (`ApprovalBindingV3` pre-biometric checks), Class-3 `BiometricGate`, Android Keystore
 * ECDSA P-256 signing, and HTTP decision delivery / policy-epoch drift handling.
 */
internal class CloakApprovalCoordinator(
    private val host: RegentsStoreHost,
    private val onRefreshAztecHandoffs: () -> Unit,
) {
    fun submitCloakApprovalDecision(
        activity: FragmentActivity?,
        approval: CloakPendingApproval,
        approved: Boolean,
    ) {
        val isLocalSandboxApproval = approval.deviceName == CloakCompanionStore.SANDBOX_PREVIEW_DEVICE_NAME &&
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
                    // Re-check expiry AFTER biometric prompt completes.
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
                        if (approval.isAztecZkTlsAction) onRefreshAztecHandoffs()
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
}
