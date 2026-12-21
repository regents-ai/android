package com.regentslabs.mobile.viewmodel.stores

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
import com.regentslabs.mobile.core.model.CloakApprovalAztecZkTlsMetadata
import com.regentslabs.mobile.core.model.CloakApprovalStage
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalKind
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.RegentsApiException
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentApprovalTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * Isolated coordinator owning the Aztec / zk.money + Revolut zkTLS desktop-to-mobile handoff
 * state machine, local BankingPiiGuard proof commitment verification, and sandbox preview walkthroughs.
 */
internal class AztecHandoffCoordinator(
    private val host: RegentsStoreHost,
    private val pairingGeneration: AtomicLong,
    private val formatLockedOrError: (CloakPairedDevice, Throwable, String) -> String,
) {
    private val aztecHandoffGen = AtomicLong(0L)
    private var aztecJob: Job? = null

    fun bumpGenerationAndCancel() {
        aztecHandoffGen.incrementAndGet()
        aztecJob?.cancel()
        aztecJob = null
    }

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
                if (err is CancellationException) throw err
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
                if (err is CancellationException) throw err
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
                if (err is CancellationException) throw err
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
                deviceName = CloakCompanionStore.SANDBOX_PREVIEW_DEVICE_NAME,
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
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                }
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
                if (err is CancellationException) throw err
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
}
