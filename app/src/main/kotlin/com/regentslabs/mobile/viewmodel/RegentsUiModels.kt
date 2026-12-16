package com.regentslabs.mobile.viewmodel

import com.regentslabs.mobile.core.model.ActiveGuarantee
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.AztecLocalProofVerifier
import com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRefillTarget
import com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakScreenshotFolder
import com.regentslabs.mobile.core.model.CloakScreenshotSearchSession
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.OpenFaceDiscoverResponse
import com.regentslabs.mobile.core.model.PairingCodeIssued
import com.regentslabs.mobile.core.model.PairingCodeStatus
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.PreparedCloudRequest
import com.regentslabs.mobile.core.model.QueuedOfflinePrompt
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RampOptions
import com.regentslabs.mobile.core.model.RampTransaction
import com.regentslabs.mobile.core.model.RegentHelpTopic
import com.regentslabs.mobile.core.model.RegentQrSignInChallenge
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.SentCloudReceipt
import com.regentslabs.mobile.core.model.ToolCallTrace
import com.regentslabs.mobile.core.model.UnifiedActivityItem
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.core.model.TechtreeUpliftOrder
import com.regentslabs.mobile.core.model.WritingModelOrder
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.core.security.SecretTripwire
import com.regentslabs.mobile.data.auth.RegentsAuthStatus
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.local.ExitDiagnosticEntity
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.data.network.DiscoveredCloakService

/**
 * Unified transfer modes rendered by `RegentTransferSheet` (mirroring iOS `RegentTransferSheet.swift`).
 */
sealed interface RegentTransferMode {
    data class DirectSend(
        val initialRecipient: String = "",
        val initialAmount: String = "",
        val initialMemo: String = "",
    ) : RegentTransferMode

    data object VeniceTopUp : RegentTransferMode

    data class CloakRefill(
        val target: CloakRefillTarget,
    ) : RegentTransferMode

    data class PaymentRequest(
        val request: PaymentRequestRecord,
    ) : RegentTransferMode
}

/**
 * Unified funding modes rendered by `RegentFundingSheet` (mirroring iOS `RegentFundingSheet.swift`).
 */
sealed interface RegentFundingMode {
    data object Onboarding : RegentFundingMode

    data class Shortfall(
        val requiredAmount: BaseUSDC,
        val reason: String,
    ) : RegentFundingMode

    data class Ramp(
        val direction: RampDirection,
        val initialAmountDollars: String = "25.00",
    ) : RegentFundingMode
}

/**
 * Unified biometric approval targets rendered by `RegentApprovalSheet` (mirroring iOS `RegentApprovalSheet.swift`).
 */
sealed interface RegentApprovalTarget {
    data class QrSignIn(
        val challenge: RegentQrSignInChallenge,
    ) : RegentApprovalTarget

    data class CloakRemote(
        val approval: CloakPendingApproval,
    ) : RegentApprovalTarget
}

sealed interface ActiveModalSheet {
    data object SignIn : ActiveModalSheet
    data object ThreadList : ActiveModalSheet
    data object UniversalScanner : ActiveModalSheet
    data class ScanCloak(val computer: DiscoveredCloakService) : ActiveModalSheet
    data object CommandPalette : ActiveModalSheet
    data object ModelPicker : ActiveModalSheet
    data class ModelTransfer(val modelId: String) : ActiveModalSheet
    data class CloakMeshModelDetail(val model: CloakMeshModel) : ActiveModalSheet
    data object OpenFaceDesktopBrowse : ActiveModalSheet
    data object AztecZkMoney : ActiveModalSheet
    data object CloakControlDeck : ActiveModalSheet
    data object InferenceInspector : ActiveModalSheet
    data object SamplingControls : ActiveModalSheet
    data class PreSendCloudReview(val prepared: PreparedCloudRequest) : ActiveModalSheet
    data class SentCloudReceiptDetail(val receipt: SentCloudReceipt) : ActiveModalSheet
    data class Transfer(val mode: RegentTransferMode) : ActiveModalSheet
    data class Funding(val mode: RegentFundingMode) : ActiveModalSheet
    data class Approval(val target: RegentApprovalTarget) : ActiveModalSheet
    data object ReceiveUsdc : ActiveModalSheet
    data object ConnectedVaults : ActiveModalSheet
    data object TrioSetup : ActiveModalSheet
    data object AccountDetail : ActiveModalSheet
    data class PairAgent(val initialCode: String = "") : ActiveModalSheet
    data object AddAgentAddress : ActiveModalSheet
    data class AgentSpendPolicy(val agent: AgentRecord?) : ActiveModalSheet
    data class HelpAndFeedback(
        val topic: RegentHelpTopic,
        val initialScreenPng: ByteArray? = null,
    ) : ActiveModalSheet
}

sealed interface RegentsUiEffect {
    /** Effects that leave the app (browser tab, share sheet, Coinbase app); `MainActivity` performs them. */
    sealed interface External : RegentsUiEffect
    data class OpenCustomTab(val url: String) : External
    data class ShareText(val subject: String, val text: String) : External
    data object OpenCoinbaseApp : External
    data class NavigateToSecondary(val routeName: String) : RegentsUiEffect
    data class SwitchTab(val tabIndex: Int) : RegentsUiEffect
}

/**
 * Isolated high-frequency streaming delta overlay kept outside root [RegentsUiState] so
 * SSE / LiteRT-LM token chunks never recompose the root Scaffold, navigation bar, or unrelated screens.
 */
data class StreamingMessageOverlay(
    val threadId: String,
    val messageId: String,
    val content: String,
    val reasoning: String? = null,
    val toolTraces: List<ToolCallTrace> = emptyList(),
    val tokensPerSecond: Double? = null,
)

data class RegentsUiState(
    val authStatus: RegentsAuthStatus = RegentsAuthStatus.Loading,
    val privyConfigured: Boolean = false,
    val authBusy: Boolean = false,
    val otpSentTarget: String? = null,
    val authError: String? = null,
    val isAppLocked: Boolean = false,
    val preferences: RegentsPreferences = RegentsPreferences(),
    val networkStatus: NetworkMonitor.Status = NetworkMonitor.Status(),
    val telemetry: DeviceTelemetrySnapshot? = null,
    val localModelStates: List<OnDeviceInferenceEngine.ModelDownloadState> = emptyList(),
    val exitDiagnostics: List<ExitDiagnosticEntity> = emptyList(),
    val snackbarMessage: String? = null,
    val activeModal: ActiveModalSheet? = null,
    val isRefreshing: Boolean = false,
    val isSubmittingAction: Boolean = false,
    val settlementBurstKey: Long? = null,

    // Account, Wallet & Ramps
    val serverAccount: RegentsAccountSummary? = null,
    val smartAccountAddress: String? = null,
    val smartAccountUsdc: BaseUSDC = BaseUSDC.ZERO,
    val walletSnapshotCachedAtMs: Long? = null,
    val connectedVaults: List<WalletSummaryItem> = emptyList(),
    val activityFeed: List<UnifiedActivityItem> = emptyList(),
    val buyRampOptions: RampOptions? = null,
    val sellRampOptions: RampOptions? = null,
    val rampSessions: List<RampTransaction> = emptyList(),
    val veniceBalance: VeniceAccountBalance? = null,
    val veniceKeySaved: Boolean = false,
    val boundlessKeySaved: Boolean = false,

    // Agents, Policies, Payment Requests & Techtree Writing Orders
    val agents: List<AgentRecord> = emptyList(),
    val generatedPairingCode: PairingCodeIssued? = null,
    val pairingCodeStatus: PairingCodeStatus? = null,
    val globalSpendPolicy: RegentSpendPolicy? = null,
    val agentPolicies: Map<String, RegentSpendPolicy> = emptyMap(),
    val paymentRequests: List<PaymentRequestRecord> = emptyList(),
    val writingOrders: List<WritingModelOrder> = emptyList(),
    val techtreeUpliftOrders: List<TechtreeUpliftOrder> = emptyList(),
    val isLoadingTechtreeUpliftOrders: Boolean = false,
    val downloadingTechtreeOrderId: String? = null,
    val downloadedTechtreeOrderPaths: Map<String, String> = emptyMap(),
    val techtreeUpliftError: String? = null,

    // Chat, Privacy Shield & Memory
    val threads: List<ChatThread> = emptyList(),
    val activeThreadId: String? = null,
    val pendingAttachments: List<ChatAttachment> = emptyList(),
    val queuedOfflinePrompts: List<QueuedOfflinePrompt> = emptyList(),
    val availableModels: List<ModelDescriptor> = DefaultModels.curatedModels,
    val isStreamingChat: Boolean = false,
    val speakingMessageId: String? = null,
    val pendingTripwireHits: List<SecretTripwire.TripwireHit>? = null,
    val redactionSnapshot: List<RedactionMap.Entry> = emptyList(),
    val userMdContent: String = "",
    val memoryMdContent: String = "",

    // Cloak Desktop Companion v3
    val discoveredCloakServices: List<DiscoveredCloakService> = emptyList(),
    val isScanningLan: Boolean = false,
    val cloakWallets: CloakWalletsSummaryResponse? = null,
    val cloakControlStatus: CloakRemoteControlStatus? = null,
    val cloakLockdownState: CloakRemoteCommandDeliveryState? = null,
    val cloakLockdownNote: String? = null,
    val cloakMeshModels: List<CloakMeshModel> = emptyList(),
    val openFaceDiscoverResponse: OpenFaceDiscoverResponse? = null,
    val openFaceDiscoverLoading: Boolean = false,
    val openFaceDiscoverError: String? = null,
    val openFaceDiscoverUnsupported: Boolean = false,
    val openFaceStagingModelIds: Set<String> = emptySet(),
    val openFaceStagedMessages: Map<String, String> = emptyMap(),
    val openFaceNeedsRebrowse: Boolean = false,
    // Priority #7: Aztec / zk.money + Revolut zkTLS Handoff
    val aztecHandoffs: List<AztecZkTlsHandoffSession> = emptyList(),
    val activeAztecHandoff: AztecZkTlsHandoffSession? = null,
    val aztecHandoffLoading: Boolean = false,
    val aztecHandoffError: String? = null,
    val aztecProofBusy: Boolean = false,
    val aztecVerifiedProof: AztecLocalProofVerifier.VerificationResult.Verified? = null,
    val aztecProofErrors: List<String> = emptyList(),
    val cloakApprovals: List<CloakPendingApproval> = emptyList(),
    val incomingCloakTranscripts: List<CloakTranscript> = emptyList(),
    val cloakGuardianBundle: CloakVaultGuardianBundle? = null,
    val hasSealedGuardianBackup: Boolean = false,
    val cloakGuardianStatus: String? = null,
    val screenshotFolders: List<CloakScreenshotFolder> = emptyList(),
    val screenshotSearchSession: CloakScreenshotSearchSession? = null,
    val screenshotPreviews: Map<String, ByteArray> = emptyMap(),
) {
    val activeThread: ChatThread?
        get() = threads.firstOrNull { it.id == activeThreadId } ?: threads.firstOrNull()

    val pendingApprovalsCount: Int
        get() = paymentRequests.count { it.isWaiting } + cloakApprovals.size

    val isCloakLockedToLocalOnly: Boolean
        get() = cloakLockdownState == CloakRemoteCommandDeliveryState.EXECUTED ||
            cloakControlStatus?.isLocalOnly == true

    /**
     * Merged capability set advertised by the paired Cloak Desktop across control status,
     * `/v1/device` pairing metadata, and matching local mDNS/NSD TXT records.
     */
    val cloakCapabilities: Set<String>
        get() = buildSet {
            cloakControlStatus?.capabilities.orEmpty().forEach { cap ->
                cap.trim().lowercase(java.util.Locale.US).takeIf { it.isNotEmpty() }?.let(::add)
            }
            val paired = preferences.pairedCloakDevice
            paired?.capabilities.orEmpty().forEach { cap ->
                cap.trim().lowercase(java.util.Locale.US).takeIf { it.isNotEmpty() }?.let(::add)
            }
            val pairedFp = paired?.fingerprint?.trim()?.takeIf { it.isNotEmpty() }
            if (pairedFp != null) {
                discoveredCloakServices
                    .filter { it.txt?.fingerprint?.equals(pairedFp, ignoreCase = true) == true }
                    .flatMap { it.txt?.capabilities.orEmpty() }
                    .forEach { cap ->
                        cap.trim().lowercase(java.util.Locale.US).takeIf { it.isNotEmpty() }?.let(::add)
                    }
            }
        }

    val supportsOpenFaceBrowse: Boolean
        get() = preferences.pairedCloakDevice?.confirmed == true &&
            "openface-browse" in cloakCapabilities

    val supportsAztecZkTls: Boolean
        get() = preferences.pairedCloakDevice?.confirmed == true &&
            "aztec-zktls" in cloakCapabilities

    val currentAccount: RegentsAccountSummary
        get() = serverAccount
            ?: (authStatus as? RegentsAuthStatus.Authenticated)?.account
            ?: RegentsAccountSummary()

    val isSignedIn: Boolean
        get() = authStatus is RegentsAuthStatus.Authenticated

    val isPreviewSession: Boolean
        get() = (authStatus as? RegentsAuthStatus.Authenticated)?.isPreviewSession == true

    val activeGuarantees: List<ActiveGuarantee>
        get() = ActiveGuarantee.evaluate(
            route = preferences.activeRoute,
            policy = preferences.privacyState.allowedConnectionsPolicy,
            shieldEnabled = preferences.privacyShieldEnabled || preferences.privacyState.isMasterEnabled,
            reviewBeforeCloudSend = preferences.reviewBeforeCloudSend,
            hasLocalMemory = userMdContent.isNotBlank() || memoryMdContent.isNotBlank(),
            toolsEnabled = true,
        )
}
