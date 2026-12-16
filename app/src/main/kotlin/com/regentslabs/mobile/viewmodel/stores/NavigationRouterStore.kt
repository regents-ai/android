package com.regentslabs.mobile.viewmodel.stores

import android.os.Build
import androidx.fragment.app.FragmentActivity
import com.regentslabs.mobile.core.model.RegentQrSignInChallenge
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.core.qr.RegentsAppLink
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentApprovalTarget
import com.regentslabs.mobile.viewmodel.RegentTransferMode
import com.regentslabs.mobile.viewmodel.RegentsUiEffect
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns tab selection, modal presentation, snackbar/toasts, deep links, Universal QR routing,
 * incoming share intents, and QR web/desktop sign-in approvals (mirroring iOS `NavigationRouter`).
 */
class NavigationRouterStore(
    private val host: RegentsStoreHost,
    private val onRefreshLiveData: () -> Unit,
    private val onPairCloakDesktop: (RegentUniversalQR.Payload.CloakPairing) -> Unit,
    private val onHandleAztecHandoffQr: (RegentUniversalQR.Payload.AztecHandoff) -> Unit = {},
    private val onClearPendingCloudReview: () -> Unit,
    private val onAppendSharedText: (String) -> Unit,
    private val onCreateNewThread: () -> Unit,
) {
    private val qrDecisionInFlight = AtomicBoolean(false)
    private val deferredLockedActions = mutableListOf<() -> Unit>()

    fun flushDeferredActionsAfterUnlock() {
        if (host.state.isAppLocked || deferredLockedActions.isEmpty()) return
        val queued = deferredLockedActions.toList()
        deferredLockedActions.clear()
        queued.forEach { it() }
    }

    private fun runOrDeferWhileLocked(action: () -> Unit): Boolean {
        if (host.state.isAppLocked) {
            if (deferredLockedActions.size < 8) {
                deferredLockedActions += action
            }
            return true
        }
        return false
    }

    fun openModal(modal: ActiveModalSheet) = host.openModal(modal)

    fun dismissModal() {
        onClearPendingCloudReview()
        host.dismissModal()
    }

    fun clearSnackbar() {
        host.updateState { it.copy(snackbarMessage = null) }
    }

    fun setSelectedTab(index: Int) {
        host.scope.launch { host.container.preferencesRepository.setSelectedTabIndex(index) }
    }

    fun openExternalUrl(url: String) {
        host.emitEffect(RegentsUiEffect.OpenCustomTab(url))
    }

    fun shareText(subject: String, text: String) {
        host.emitEffect(RegentsUiEffect.ShareText(subject, text))
    }

    fun handleAppDeepLink(rawUri: String) {
        if (runOrDeferWhileLocked { handleAppDeepLink(rawUri) }) return
        when (val link = RegentsAppLink.parse(rawUri)) {
            RegentsAppLink.OpenChat -> {
                dismissModal()
                host.emitEffect(RegentsUiEffect.SwitchTab(0))
            }
            RegentsAppLink.OpenNewChat -> {
                dismissModal()
                host.emitEffect(RegentsUiEffect.SwitchTab(0))
                onCreateNewThread()
            }
            RegentsAppLink.OpenWallet -> {
                dismissModal()
                host.emitEffect(RegentsUiEffect.SwitchTab(1))
            }
            RegentsAppLink.OpenScanner -> openModal(ActiveModalSheet.UniversalScanner)
            RegentsAppLink.OpenSendUsdc -> {
                // T4: Never open Send sheet when signed out; prompt sign-in first.
                host.emitEffect(RegentsUiEffect.SwitchTab(1))
                if (host.state.isSignedIn) {
                    openModal(ActiveModalSheet.Transfer(RegentTransferMode.DirectSend()))
                } else {
                    host.postSnackbar("Sign in to your Regents account to send Base USDC.")
                    openModal(ActiveModalSheet.SignIn)
                }
            }
            RegentsAppLink.OpenRequests -> {
                dismissModal()
                host.emitEffect(RegentsUiEffect.SwitchTab(3))
            }
            RegentsAppLink.OpenSettings -> {
                dismissModal()
                host.emitEffect(RegentsUiEffect.NavigateToSecondary("settings"))
            }
            RegentsAppLink.OnrampReturn -> {
                dismissModal()
                host.emitEffect(RegentsUiEffect.SwitchTab(1))
                onRefreshLiveData()
                host.postSnackbar("Returned from Coinbase — refreshing Base USDC balance")
            }
            is RegentsAppLink.ExternalOrQr -> handleQrOrDeepLink(link.raw)
        }
    }

    fun handleQrOrDeepLink(rawPayload: String) {
        if (runOrDeferWhileLocked { handleQrOrDeepLink(rawPayload) }) return
        dismissModal()
        when (val parsed = RegentUniversalQR.parse(rawPayload)) {
            is RegentUniversalQR.Payload.BasePayment -> {
                host.emitEffect(RegentsUiEffect.SwitchTab(1))
                if (!host.state.isSignedIn) {
                    host.postSnackbar("Sign in to your Regents account to pay Base USDC.")
                    openModal(ActiveModalSheet.SignIn)
                    return
                }
                openModal(
                    ActiveModalSheet.Transfer(
                        RegentTransferMode.DirectSend(
                            initialRecipient = parsed.recipient.value,
                            initialAmount = parsed.amount?.toPlainDecimalString().orEmpty(),
                            initialMemo = parsed.memo.orEmpty(),
                        )
                    )
                )
            }

            is RegentUniversalQR.Payload.AgentPairing -> {
                host.emitEffect(RegentsUiEffect.SwitchTab(2))
                openModal(ActiveModalSheet.PairAgent(initialCode = parsed.code))
            }

            is RegentUniversalQR.Payload.CloakPairing -> onPairCloakDesktop(parsed)

            is RegentUniversalQR.Payload.AztecHandoff -> onHandleAztecHandoffQr(parsed)

            is RegentUniversalQR.Payload.RegentsAuth -> fetchQrAuthChallenge(parsed)

            is RegentUniversalQR.Payload.Unsupported -> host.postSnackbar(parsed.reason)
        }
    }

    fun handleIncomingShareText(sharedText: String) {
        if (runOrDeferWhileLocked { handleIncomingShareText(sharedText) }) return
        val trimmed = sharedText.trim()
        if (trimmed.isEmpty()) return
        host.emitEffect(RegentsUiEffect.SwitchTab(0))
        onAppendSharedText(trimmed)
        host.postSnackbar("Shared text added to private chat composer")
    }

    fun handleIncomingProcessText(selectedText: String) {
        if (runOrDeferWhileLocked { handleIncomingProcessText(selectedText) }) return
        val trimmed = selectedText.trim().take(8_000)
        if (trimmed.isEmpty()) return
        dismissModal()
        host.emitEffect(RegentsUiEffect.SwitchTab(0))
        onAppendSharedText(trimmed)
        host.postSnackbar("Loaded selection into Regents Chat")
    }

    private fun fetchQrAuthChallenge(payload: RegentUniversalQR.Payload.RegentsAuth) {
        if (!host.state.isSignedIn) {
            host.postSnackbar("Sign in on this phone first before approving desktop QR sign-in.")
            openModal(ActiveModalSheet.SignIn)
            return
        }
        host.scope.launch {
            val details = if (host.state.isPreviewSession) {
                RegentQrSignInChallenge(
                    challengeId = payload.challengeId,
                    target = if (payload.isCloakDeviceLink) "cloak_mac" else "regents_web",
                    origin = "https://${payload.sourceHost ?: "regents.sh"}",
                    deviceName = "Desktop Browser / Cloak",
                    expiresAt = Instant.now().plusSeconds(300).toString(),
                    status = "pending",
                )
            } else {
                runCatching { host.container.apiClient.fetchQrAuthChallenge(payload.challengeId) }.getOrElse { err ->
                    host.postSnackbar("Could not load sign-in request: ${err.message}")
                    return@launch
                }
            }
            openModal(ActiveModalSheet.Approval(RegentApprovalTarget.QrSignIn(details)))
        }
    }

    fun submitQrAuthDecision(activity: FragmentActivity?, challengeId: String, approved: Boolean) {
        if (!host.state.isSignedIn) {
            host.postSnackbar("Sign in on this phone first before approving desktop sign-in.")
            openModal(ActiveModalSheet.SignIn)
            return
        }
        if (!qrDecisionInFlight.compareAndSet(false, true)) return
        host.scope.launch {
            host.beginAction()
            try {
                var biometricVerified = false
                if (approved) {
                    val bio = BiometricGate.authenticate(
                        activity,
                        "Approve Sign-In",
                        "Verify identity to authorize this device",
                    )
                    if (bio !is BiometricGate.Result.Authenticated) {
                        val reason = when (bio) {
                            is BiometricGate.Result.Unavailable -> "Biometric authentication unavailable: ${bio.reason}"
                            is BiometricGate.Result.Failed -> "Authentication failed: ${bio.message}"
                            else -> "Sign-in approval cancelled"
                        }
                        host.postSnackbar(reason)
                        return@launch
                    }
                    biometricVerified = true
                }
                if (!host.state.isPreviewSession) {
                    runCatching {
                        host.container.apiClient.submitQrAuthDecision(
                            challengeId = challengeId,
                            decision = if (approved) "approve" else "deny",
                            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                            biometricVerified = biometricVerified,
                        )
                    }.onFailure { err ->
                        host.postSnackbar("Sign-in decision failed: ${err.message}")
                        return@launch
                    }
                }
                host.updateState {
                    it.copy(
                        activeModal = null,
                        settlementBurstKey = if (approved) System.currentTimeMillis() else it.settlementBurstKey,
                    )
                }
                host.postSnackbar(if (approved) "Device sign-in approved" else "Device sign-in denied")
            } finally {
                host.endAction()
                qrDecisionInFlight.set(false)
            }
        }
    }
}
