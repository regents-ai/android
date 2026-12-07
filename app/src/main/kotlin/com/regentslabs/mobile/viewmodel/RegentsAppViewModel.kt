package com.regentslabs.mobile.viewmodel

import android.app.Activity
import android.net.Uri
import android.os.Build
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.regentslabs.mobile.RegentsAppContainer
import com.regentslabs.mobile.core.model.ActiveGuarantee
import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.ChatMessage
import com.regentslabs.mobile.core.model.ChatRole
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakChatHistoryEntry
import com.regentslabs.mobile.core.model.CloakChatTurnRequest
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRefillTarget
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.model.CloakScreenshotFolder
import com.regentslabs.mobile.core.model.CloakScreenshotSearchSession
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.model.CloudWireMessage
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.PairingCodeIssued
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.PreparedCloudRequest
import com.regentslabs.mobile.core.model.PreparedUsdcTransfer
import com.regentslabs.mobile.core.model.RampAmountSide
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RampMethod
import com.regentslabs.mobile.core.model.RampOptions
import com.regentslabs.mobile.core.model.RampTransaction
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentQrSignInChallenge
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyMode
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.RegentsToolContextSnapshot
import com.regentslabs.mobile.core.model.RegentsToolExecutor
import com.regentslabs.mobile.core.model.RegentsToolKind
import com.regentslabs.mobile.core.model.SentCloudReceipt
import com.regentslabs.mobile.core.model.SpendPolicyDecision
import com.regentslabs.mobile.core.model.SystemPromptPreset
import com.regentslabs.mobile.core.model.ToolCallTrace
import com.regentslabs.mobile.core.model.UnifiedActivityExporter
import com.regentslabs.mobile.core.model.UnifiedActivityItem
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.core.model.WritingModelOrder
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.OpenAiToolCall
import com.regentslabs.mobile.core.network.OpenAiToolDefinition
import com.regentslabs.mobile.core.network.VeniceAuth
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.core.qr.RegentsAppLink
import com.regentslabs.mobile.core.security.PrivacyShieldPolicy
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.core.security.SecretTripwire
import com.regentslabs.mobile.data.auth.PrivyAuthManager
import com.regentslabs.mobile.data.auth.RegentsAuthStatus
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.local.ChatThreadEntity
import com.regentslabs.mobile.data.local.ExitDiagnosticEntity
import com.regentslabs.mobile.data.local.LocalMemoryEntity
import com.regentslabs.mobile.data.local.RampSubmissionEntity
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.data.network.DiscoveredCloakService
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.widget.RegentsWalletWidgetProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID

sealed interface ActiveModalSheet {
    data object UniversalScanner : ActiveModalSheet
    data object CommandPalette : ActiveModalSheet
    data object ModelPicker : ActiveModalSheet
    data object CloakControlDeck : ActiveModalSheet
    data object InferenceInspector : ActiveModalSheet
    data object SamplingControls : ActiveModalSheet
    data class PreSendCloudReview(val prepared: PreparedCloudRequest) : ActiveModalSheet
    data class SentCloudReceiptDetail(val receipt: SentCloudReceipt) : ActiveModalSheet
    data class SendUsdc(
        val initialRecipient: String = "",
        val initialAmount: String = "",
        val initialMemo: String = "",
    ) : ActiveModalSheet
    data object ReceiveUsdc : ActiveModalSheet
    data object ConnectedVaults : ActiveModalSheet
    data class Ramp(
        val direction: RampDirection,
        val initialAmountDollars: String = "25.00",
    ) : ActiveModalSheet
    data object VeniceX402TopUp : ActiveModalSheet
    data class PairAgent(val initialCode: String = "") : ActiveModalSheet
    data class AgentSpendPolicy(val agent: AgentRecord?) : ActiveModalSheet
    data class PaymentRequestDetail(val request: PaymentRequestRecord) : ActiveModalSheet
    data class CloakRemoteApproval(val approval: CloakPendingApproval) : ActiveModalSheet
    data class QrAuthApproval(val challenge: RegentQrSignInChallenge) : ActiveModalSheet
}

sealed interface RegentsUiEffect {
    data class OpenCustomTab(val url: String) : RegentsUiEffect
    data class ShareText(val subject: String, val text: String) : RegentsUiEffect
    data object OpenCoinbaseApp : RegentsUiEffect
    data class NavigateToSecondary(val routeName: String) : RegentsUiEffect
    data class SwitchTab(val tabIndex: Int) : RegentsUiEffect
}

private data class PendingCloudTurn(
    val prepared: PreparedCloudRequest,
    val rawPrompt: String,
    val attachments: List<ChatAttachment>,
    val redactionCount: Int,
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
    val globalSpendPolicy: RegentSpendPolicy = RegentSpendPolicy(),
    val agentPolicies: Map<String, RegentSpendPolicy> = emptyMap(),
    val paymentRequests: List<PaymentRequestRecord> = emptyList(),
    val writingOrders: List<WritingModelOrder> = emptyList(),

    // Chat, Privacy Shield & Memory
    val threads: List<ChatThread> = emptyList(),
    val activeThreadId: String? = null,
    val composerText: String = "",
    val pendingAttachments: List<ChatAttachment> = emptyList(),
    val availableModels: List<ModelDescriptor> = DefaultModels.curatedModels,
    val isStreamingChat: Boolean = false,
    val speakingMessageId: String? = null,
    val pendingTripwireHits: List<SecretTripwire.TripwireHit>? = null,
    val redactionSnapshot: List<RedactionMap.Entry> = emptyList(),
    val userMdContent: String = "",
    val memoryMdContent: String = "",

    // Cloak Desktop Companion v2
    val discoveredCloakServices: List<DiscoveredCloakService> = emptyList(),
    val isScanningLan: Boolean = false,
    val cloakWallets: CloakWalletsSummaryResponse? = null,
    val cloakApprovals: List<CloakPendingApproval> = emptyList(),
    val incomingCloakTranscripts: List<CloakTranscript> = emptyList(),
    val cloakGuardianBundle: CloakVaultGuardianBundle? = null,
    val cloakGuardianStatus: String? = null,
    val screenshotFolders: List<CloakScreenshotFolder> = emptyList(),
    val screenshotSearchSession: CloakScreenshotSearchSession? = null,
    val screenshotPreviews: Map<String, ByteArray> = emptyMap(),
) {
    val activeThread: ChatThread?
        get() = threads.firstOrNull { it.id == activeThreadId } ?: threads.firstOrNull()

    val pendingApprovalsCount: Int
        get() = paymentRequests.count { it.isWaiting } + cloakApprovals.size

    val currentAccount: RegentsAccountSummary
        get() = serverAccount
            ?: (authStatus as? RegentsAuthStatus.Authenticated)?.account
            ?: RegentsAccountSummary()

    val isPreviewSession: Boolean
        get() = (authStatus as? RegentsAuthStatus.Authenticated)?.isPreviewSession ?: true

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

class RegentsAppViewModel(
    private val container: RegentsAppContainer,
) : ViewModel() {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val redactionMap = RedactionMap()
    private var streamingJob: Job? = null
    private var modelDownloadJob: Job? = null
    private var pendingReviewedCloudTurn: PendingCloudTurn? = null
    private var lastBackgroundTimestampMs: Long = 0L

    private val _uiState = MutableStateFlow(
        RegentsUiState(
            privyConfigured = container.authManager.isPrivyConfigured,
            telemetry = container.deviceTelemetry.snapshot(),
            localModelStates = DefaultModels.curatedModels
                .filter { it.route == InferenceRoute.ON_DEVICE }
                .map { container.onDeviceInferenceEngine.inspectState(it) },
        )
    )
    val uiState: StateFlow<RegentsUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<RegentsUiEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<RegentsUiEffect> = _effects.asSharedFlow()

    init {
        observeAuth()
        observePreferences()
        observeHardwareAndStorage()
        loadInitialEncryptedData()
    }

    private fun observeAuth() {
        viewModelScope.launch {
            container.authManager.authStatus.collect { status ->
                _uiState.update { state ->
                    val acct = (status as? RegentsAuthStatus.Authenticated)?.account
                    state.copy(
                        authStatus = status,
                        smartAccountAddress = acct?.primarySmartAccount ?: state.smartAccountAddress,
                        authBusy = false,
                        authError = null,
                    )
                }
                if (status is RegentsAuthStatus.Authenticated) {
                    if (status.isPreviewSession) {
                        seedLocalPreviewStateIfEmpty()
                    } else {
                        refreshAllLiveData()
                    }
                    syncHomeScreenWidget()
                }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            container.preferencesRepository.preferences.collect { prefs ->
                _uiState.update { it.copy(preferences = prefs) }
                syncHomeScreenWidget()
                if (prefs.pairedCloakDevice != null) {
                    refreshCloakCompanionState(prefs.pairedCloakDevice)
                }
            }
        }
    }

    private fun observeHardwareAndStorage() {
        viewModelScope.launch {
            container.networkMonitor.status.collect { net -> _uiState.update { it.copy(networkStatus = net) } }
        }
        viewModelScope.launch {
            container.speechController.speakingMessageId.collect { id -> _uiState.update { it.copy(speakingMessageId = id) } }
        }
        viewModelScope.launch {
            container.cloakNsdDiscovery.services.collect { svcs ->
                _uiState.update { it.copy(discoveredCloakServices = svcs) }
                // Auto-attach live LAN IP / Tailscale origin when mDNS TXT fingerprint matches paired desktop
                val paired = _uiState.value.preferences.pairedCloakDevice
                if (paired != null && !paired.fingerprint.isNullOrBlank()) {
                    val matched = svcs.firstOrNull { it.txt?.fingerprint.equals(paired.fingerprint, ignoreCase = true) }
                    if (matched != null && (matched.endpointUrl != paired.endpointUrl || matched.txt?.tailscaleOrigin != paired.tailscaleUrl)) {
                        container.preferencesRepository.setPairedCloakDevice(
                            paired.copy(
                                endpointUrl = matched.endpointUrl,
                                tailscaleUrl = matched.txt?.tailscaleOrigin ?: paired.tailscaleUrl,
                                bonjourServiceName = matched.serviceName,
                            )
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            container.cloakNsdDiscovery.isScanning.collect { scanning -> _uiState.update { it.copy(isScanningLan = scanning) } }
        }
        viewModelScope.launch {
            container.deviceTelemetry.ingestHistoricalExitReasons(container.database.exitDiagnosticDao())
            container.database.exitDiagnosticDao().observeRecent().collect { list ->
                _uiState.update { it.copy(exitDiagnostics = list) }
            }
        }
        viewModelScope.launch {
            container.database.chatThreadDao().observeAll().collect { entities ->
                val decrypted = entities.mapNotNull { entity ->
                    val plain = container.secureVaultStore.decryptBlob(entity.encryptedPayload, "chat:${entity.id}")
                        ?: return@mapNotNull null
                    runCatching { json.decodeFromString<ChatThread>(plain) }.getOrNull()
                }
                _uiState.update { state ->
                    val resolvedList = if (decrypted.isEmpty()) listOf(createDefaultThread(state.preferences)) else decrypted
                    val activeId = state.activeThreadId?.takeIf { id -> resolvedList.any { it.id == id } }
                        ?: resolvedList.first().id
                    state.copy(threads = resolvedList, activeThreadId = activeId)
                }
            }
        }
    }

    private fun loadInitialEncryptedData() {
        viewModelScope.launch {
            val veniceSet = !container.secureVaultStore.getSecret(SecureVaultStore.KEY_VENICE_API_KEY).isNullOrBlank()
            val boundlessSet = !container.secureVaultStore.getSecret(SecureVaultStore.KEY_BOUNDLESS_API_KEY).isNullOrBlank()
            val userMdEnc = container.database.localMemoryDao().getByKey("USER.md")?.encryptedContent
            val memMdEnc = container.database.localMemoryDao().getByKey("MEMORY.md")?.encryptedContent
            val userMd = userMdEnc?.let { container.secureVaultStore.decryptBlob(it, "mem:USER.md") }.orEmpty()
            val memoryMd = memMdEnc?.let { container.secureVaultStore.decryptBlob(it, "mem:MEMORY.md") }.orEmpty()
            val guardianJson = container.secureVaultStore.loadGuardianBundleJson()
            val guardianBundle = guardianJson?.let {
                runCatching { json.decodeFromString<CloakVaultGuardianBundle>(it) }.getOrNull()
            }
            _uiState.update {
                it.copy(
                    veniceKeySaved = veniceSet,
                    boundlessKeySaved = boundlessSet,
                    userMdContent = userMd,
                    memoryMdContent = memoryMd,
                    cloakGuardianBundle = guardianBundle,
                )
            }
        }
    }

    private fun seedLocalPreviewStateIfEmpty() {
        _uiState.update { state ->
            if (state.agents.isNotEmpty() || state.smartAccountUsdc.isPositive) return@update state
            val smartAcct = state.smartAccountAddress ?: PrivyAuthManager.LOCAL_PREVIEW_SMART_ACCOUNT
            state.copy(
                smartAccountAddress = smartAcct,
                smartAccountUsdc = BaseUSDC(125_500_000L),
                connectedVaults = listOf(
                    WalletSummaryItem(
                        address = "0x24b45721C7E26F539A2A0047a7401B5f6d89A120",
                        label = "Operating Vault",
                        kind = "external",
                        usdcMicroUnits = 480_000_000L,
                        isConnectedVault = true,
                        source = "external",
                    ),
                ),
                agents = listOf(
                    AgentRecord(
                        id = "agent_muse_local",
                        name = "Muse Scout",
                        kind = "muse",
                        walletAddress = "0x9A8f214bC89E11223344556677889900AaBbCcDd",
                        trust = "paired",
                        addedAt = Instant.now().toString(),
                        usdcBalance = "18.75",
                    ),
                ),
                agentPolicies = mapOf(
                    "agent_muse_local" to RegentSpendPolicy(
                        subjectId = "agent_muse_local",
                        subjectName = "Muse Scout",
                        dailyAutoApproveLimitMicroUsdc = 25_000_000L,
                        biometricThresholdMicroUsdc = 10_000_000L,
                        spentTodayMicroUsdc = 6_250_000L,
                    )
                ),
                paymentRequests = listOf(
                    PaymentRequestRecord(
                        id = "req_preview_1",
                        agentId = "agent_muse_local",
                        agentName = "Muse Scout",
                        agentWallet = "0x9A8f214bC89E11223344556677889900AaBbCcDd",
                        to = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
                        recipientLabel = "Venice Compute Gateway",
                        amount = "12.50",
                        amountRaw = "12500000",
                        note = "Top up private TEE batch inference quota",
                        createdAt = Instant.now().toString(),
                        status = "waiting",
                    ),
                ),
                activityFeed = listOf(
                    UnifiedActivityItem(
                        id = "act_1",
                        kind = "onramp",
                        title = "Coinbase Base Deposit",
                        subtitle = "Google Pay · Instant",
                        status = "complete",
                        direction = "in",
                        amountUSDC = "150.00",
                        amountMicroUSDC = 150_000_000L,
                        timestamp = Instant.now().toString(),
                    ),
                    UnifiedActivityItem(
                        id = "act_2",
                        kind = "refill",
                        title = "Venice x402 Credits",
                        subtitle = "EIP-3009 Base USDC authorization",
                        status = "complete",
                        direction = "out",
                        amountUSDC = "10.00",
                        amountMicroUSDC = 10_000_000L,
                        timestamp = Instant.now().minusSeconds(3600).toString(),
                    ),
                ),
                veniceBalance = VeniceAccountBalance(usd = 9.42, diem = null, canSpend = true),
            )
        }
    }

    private fun syncHomeScreenWidget() {
        val state = _uiState.value
        runCatching {
            RegentsWalletWidgetProvider.updateSnapshot(
                context = container.application,
                formattedBalance = state.smartAccountUsdc.formattedDollars(),
                maskWidgets = state.preferences.privacyState.maskWidgets,
                pendingApprovals = state.pendingApprovalsCount,
            )
        }
    }

    // --- Lifecycle & App Lock ---

    fun onAppBackgrounded() {
        lastBackgroundTimestampMs = System.currentTimeMillis()
    }

    fun onAppForegrounded() {
        val prefs = _uiState.value.preferences
        val lockRequired = prefs.biometricAppLockEnabled || prefs.privacyState.appSwitcherCurtain
        if (!lockRequired || lastBackgroundTimestampMs == 0L) return
        val elapsed = System.currentTimeMillis() - lastBackgroundTimestampMs
        if (elapsed >= RegentUniversalPrivacyMode.BACKGROUND_LOCK_GRACE_MS) {
            _uiState.update { it.copy(isAppLocked = true) }
        }
    }

    fun unlockAppWithBiometrics(activity: FragmentActivity?) {
        viewModelScope.launch {
            when (val res = BiometricGate.authenticate(activity, "Unlock Regents", "Confirm identity to continue")) {
                BiometricGate.Result.Authenticated,
                is BiometricGate.Result.Unavailable,
                -> _uiState.update { it.copy(isAppLocked = false) }
                BiometricGate.Result.Cancelled -> Unit
                is BiometricGate.Result.Failed -> postSnackbar(res.message)
            }
        }
    }

    // --- Auth Actions ---

    fun signInWithPasskey(activity: Activity?) {
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            container.authManager.loginWithPasskey(activity).onFailure { err ->
                _uiState.update { it.copy(authBusy = false, authError = err.message ?: "Passkey sign-in failed.") }
            }
        }
    }

    fun signInWithGoogle() {
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            container.authManager.loginWithGoogle().onFailure { err ->
                _uiState.update { it.copy(authBusy = false, authError = err.message ?: "Google sign-in failed.") }
            }
        }
    }

    fun sendEmailOtp(email: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            container.authManager.sendEmailOtp(email)
                .onSuccess { _uiState.update { it.copy(authBusy = false, otpSentTarget = email) } }
                .onFailure { err -> _uiState.update { it.copy(authBusy = false, authError = err.message) } }
        }
    }

    fun verifyEmailOtp(email: String, code: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            container.authManager.verifyEmailOtp(email, code)
                .onFailure { err -> _uiState.update { it.copy(authBusy = false, authError = err.message) } }
        }
    }

    fun sendSmsOtp(phone: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            container.authManager.sendSmsOtp(phone)
                .onSuccess { _uiState.update { it.copy(authBusy = false, otpSentTarget = phone) } }
                .onFailure { err -> _uiState.update { it.copy(authBusy = false, authError = err.message) } }
        }
    }

    fun verifySmsOtp(phone: String, code: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            container.authManager.verifySmsOtp(phone, code)
                .onFailure { err -> _uiState.update { it.copy(authBusy = false, authError = err.message) } }
        }
    }

    fun resetOtpFlow() {
        _uiState.update { it.copy(otpSentTarget = null, authError = null) }
    }

    fun startLocalWorkspaceSession() {
        viewModelScope.launch { container.authManager.startLocalWorkspaceSession() }
    }

    fun signOut() {
        viewModelScope.launch {
            streamingJob?.cancel()
            modelDownloadJob?.cancel()
            container.speechController.stop()
            container.authManager.signOut()
            _uiState.update { it.copy(activeModal = null, isAppLocked = false, serverAccount = null) }
        }
    }

    // --- Live Backend Synchronization ---

    fun refreshAllLiveData() {
        if (_uiState.value.isPreviewSession) {
            _uiState.update { it.copy(telemetry = container.deviceTelemetry.snapshot()) }
            syncHomeScreenWidget()
            postSnackbar("Workspace balances refreshed")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, telemetry = container.deviceTelemetry.snapshot()) }
            val currentAddr = EvmAddress.parse(_uiState.value.smartAccountAddress)
            runCatching { container.apiClient.fetchAccountSummary(currentAddr) }.onSuccess { account ->
                _uiState.update {
                    it.copy(
                        serverAccount = account,
                        smartAccountAddress = account.primarySmartAccount ?: it.smartAccountAddress,
                    )
                }
            }
            val walletsToQuery = buildList {
                EvmAddress.parse(_uiState.value.smartAccountAddress)?.let { add(it) }
                _uiState.value.serverAccount?.linkedWallets?.mapNotNull { EvmAddress.parse(it.address) }?.forEach { add(it) }
            }.distinctBy { it.canonical }

            if (walletsToQuery.isNotEmpty()) {
                runCatching { container.apiClient.fetchPortfolio(walletsToQuery) }.onSuccess { portfolio ->
                    val primaryAddr = _uiState.value.smartAccountAddress
                    val primary = portfolio.wallets.firstOrNull { it.walletAddress.equals(primaryAddr, ignoreCase = true) }
                        ?: portfolio.wallets.firstOrNull()
                    val vaults = portfolio.wallets
                        .filterNot { it.walletAddress.equals(primary?.walletAddress, ignoreCase = true) }
                        .map { h ->
                            WalletSummaryItem(
                                address = h.walletAddress,
                                label = "Linked Vault",
                                kind = "external",
                                usdcMicroUnits = h.usdc.microUnits,
                                ethBalance = h.ethBalance,
                                isConnectedVault = true,
                            )
                        }
                    _uiState.update {
                        it.copy(
                            smartAccountAddress = primary?.walletAddress ?: it.smartAccountAddress,
                            smartAccountUsdc = primary?.usdc ?: it.smartAccountUsdc,
                            connectedVaults = vaults,
                        )
                    }
                }
            }
            runCatching { container.apiClient.fetchUnifiedActivity() }.onSuccess { page ->
                _uiState.update { it.copy(activityFeed = page.items) }
            }
            runCatching { container.apiClient.listAgents() }.onSuccess { res ->
                _uiState.update { it.copy(agents = res.agents) }
            }
            runCatching { container.apiClient.listPaymentRequests() }.onSuccess { reqs ->
                _uiState.update { it.copy(paymentRequests = reqs) }
            }
            runCatching { container.apiClient.listSpendPolicies() }.onSuccess { policies ->
                _uiState.update {
                    it.copy(
                        agentPolicies = policies.associateBy { p -> p.subjectId },
                        globalSpendPolicy = policies.firstOrNull { p -> p.subjectId == "global" } ?: it.globalSpendPolicy,
                    )
                }
            }
            runCatching { container.apiClient.rampOptions(RampDirection.BUY) }.onSuccess { opts ->
                _uiState.update { it.copy(buyRampOptions = opts) }
            }
            runCatching { container.apiClient.rampOptions(RampDirection.SELL) }.onSuccess { opts ->
                _uiState.update { it.copy(sellRampOptions = opts) }
            }
            runCatching { container.apiClient.listRampActivity() }.onSuccess { ramps ->
                _uiState.update { state ->
                    val merged = if (state.activityFeed.isEmpty()) {
                        UnifiedActivityItem.mergeLocal(ramps, state.paymentRequests)
                    } else state.activityFeed
                    state.copy(rampSessions = ramps, activityFeed = merged)
                }
            }
            refreshCloudStatus()
            _uiState.value.preferences.pairedCloakDevice?.let { refreshCloakCompanionState(it) }
            _uiState.update { it.copy(isRefreshing = false) }
            syncHomeScreenWidget()
            val pending = _uiState.value.pendingApprovalsCount
            if (pending > 0) {
                container.notificationCoordinator.notifyPendingApprovals(pending, "Review pending USDC & Cloak actions.")
            }
        }
    }

    fun refreshCloudStatus() {
        viewModelScope.launch {
            val veniceAuth = resolveVeniceAuth()
            if (veniceAuth != null) {
                runCatching { container.veniceClient.fetchBalance(veniceAuth) }.onSuccess { bal ->
                    _uiState.update { it.copy(veniceBalance = bal) }
                }
            }
            runCatching { container.veniceClient.listModels() }.onSuccess { remoteModels ->
                if (remoteModels.isNotEmpty()) {
                    _uiState.update { state ->
                        val merged = state.availableModels.filterNot { it.route == InferenceRoute.VENICE_TEE } + remoteModels.take(14)
                        state.copy(availableModels = merged)
                    }
                }
            }
            runCatching { container.boundlessClient.listModels(_uiState.value.preferences.boundlessGatewayUrl) }.onSuccess { boundlessModels ->
                if (boundlessModels.isNotEmpty()) {
                    _uiState.update { state ->
                        val merged = state.availableModels.filterNot { it.route == InferenceRoute.BOUNDLESS_MPP } + boundlessModels.take(10)
                        state.copy(availableModels = merged)
                    }
                }
            }
        }
    }

    private suspend fun resolveVeniceAuth(): VeniceAuth? {
        val apiKey = container.secureVaultStore.getSecret(SecureVaultStore.KEY_VENICE_API_KEY)
        if (!apiKey.isNullOrBlank()) return VeniceAuth.ApiKey(apiKey)
        val signer = container.authManager.buildVeniceWalletSigner()
        if (signer != null) return VeniceAuth.Wallet(signer)
        return null
    }

    // --- Modal & Navigation ---

    fun openModal(modal: ActiveModalSheet) {
        _uiState.update { it.copy(activeModal = modal) }
    }

    fun dismissModal() {
        pendingReviewedCloudTurn = null
        _uiState.update { it.copy(activeModal = null, generatedPairingCode = null) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun postSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun setSelectedTab(index: Int) {
        viewModelScope.launch { container.preferencesRepository.setSelectedTabIndex(index) }
    }

    fun openExternalUrl(url: String) {
        _effects.tryEmit(RegentsUiEffect.OpenCustomTab(url))
    }

    // --- Universal QR & Deep-Link Router ---

    fun handleAppDeepLink(rawUri: String) {
        when (val link = RegentsAppLink.parse(rawUri)) {
            RegentsAppLink.OpenChat -> {
                dismissModal()
                _effects.tryEmit(RegentsUiEffect.SwitchTab(0))
            }
            RegentsAppLink.OpenWallet -> {
                dismissModal()
                _effects.tryEmit(RegentsUiEffect.SwitchTab(1))
            }
            RegentsAppLink.OpenScanner -> openModal(ActiveModalSheet.UniversalScanner)
            RegentsAppLink.OpenSendUsdc -> {
                _effects.tryEmit(RegentsUiEffect.SwitchTab(1))
                openModal(ActiveModalSheet.SendUsdc())
            }
            RegentsAppLink.OpenRequests -> {
                dismissModal()
                _effects.tryEmit(RegentsUiEffect.SwitchTab(3))
            }
            RegentsAppLink.OpenSettings -> {
                dismissModal()
                _effects.tryEmit(RegentsUiEffect.NavigateToSecondary("settings"))
            }
            RegentsAppLink.OnrampReturn -> {
                dismissModal()
                _effects.tryEmit(RegentsUiEffect.SwitchTab(1))
                refreshAllLiveData()
                postSnackbar("Returned from Coinbase — refreshing Base USDC balance")
            }
            is RegentsAppLink.ExternalOrQr -> handleQrOrDeepLink(link.raw)
        }
    }

    fun handleQrOrDeepLink(rawPayload: String) {
        dismissModal()
        when (val parsed = RegentUniversalQR.parse(rawPayload)) {
            is RegentUniversalQR.Payload.BasePayment -> {
                _effects.tryEmit(RegentsUiEffect.SwitchTab(1))
                openModal(
                    ActiveModalSheet.SendUsdc(
                        initialRecipient = parsed.recipient.value,
                        initialAmount = parsed.amount?.formattedDollars(includeSymbol = false).orEmpty(),
                        initialMemo = parsed.memo.orEmpty(),
                    )
                )
            }

            is RegentUniversalQR.Payload.AgentPairing -> {
                _effects.tryEmit(RegentsUiEffect.SwitchTab(2))
                openModal(ActiveModalSheet.PairAgent(initialCode = parsed.code))
            }

            is RegentUniversalQR.Payload.CloakPairing -> pairCloakDesktop(parsed)

            is RegentUniversalQR.Payload.RegentsAuth -> fetchQrAuthChallenge(parsed)

            is RegentUniversalQR.Payload.Unsupported -> postSnackbar(parsed.reason)
        }
    }

    fun handleIncomingShareText(sharedText: String) {
        val trimmed = sharedText.trim()
        if (trimmed.isEmpty()) return
        _effects.tryEmit(RegentsUiEffect.SwitchTab(0))
        _uiState.update { state ->
            val combined = if (state.composerText.isBlank()) trimmed else "${state.composerText}\n\n$trimmed"
            state.copy(composerText = combined)
        }
        postSnackbar("Shared text added to private chat composer")
    }

    private fun fetchQrAuthChallenge(payload: RegentUniversalQR.Payload.RegentsAuth) {
        viewModelScope.launch {
            val details = if (_uiState.value.isPreviewSession) {
                RegentQrSignInChallenge(
                    challengeId = payload.challengeId,
                    target = if (payload.isCloakDeviceLink) "cloak_mac" else "regents_web",
                    origin = "https://${payload.sourceHost ?: "regents.sh"}",
                    deviceName = "Desktop Browser / Cloak",
                    expiresAt = Instant.now().plusSeconds(300).toString(),
                    status = "pending",
                )
            } else {
                runCatching { container.apiClient.fetchQrAuthChallenge(payload.challengeId) }.getOrElse { err ->
                    postSnackbar("Could not load sign-in request: ${err.message}")
                    return@launch
                }
            }
            openModal(ActiveModalSheet.QrAuthApproval(details))
        }
    }

    fun submitQrAuthDecision(activity: FragmentActivity?, challengeId: String, approved: Boolean) {
        viewModelScope.launch {
            if (approved) {
                val bio = BiometricGate.authenticate(activity, "Approve Sign-In", "Verify identity to authorize this device")
                if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) {
                    postSnackbar("Sign-in approval cancelled")
                    return@launch
                }
            }
            _uiState.update { it.copy(isSubmittingAction = true) }
            if (!_uiState.value.isPreviewSession) {
                runCatching {
                    container.apiClient.submitQrAuthDecision(
                        challengeId = challengeId,
                        decision = if (approved) "approve" else "deny",
                        deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                        biometricVerified = approved,
                    )
                }.onFailure { err ->
                    _uiState.update { it.copy(isSubmittingAction = false) }
                    postSnackbar("Sign-in decision failed: ${err.message}")
                    return@launch
                }
            }
            _uiState.update { it.copy(isSubmittingAction = false, activeModal = null) }
            postSnackbar(if (approved) "Device sign-in approved" else "Device sign-in denied")
        }
    }

    // --- Wallet, Send USDC, Ramps, Cloak Refill & Real Venice x402 EIP-3009 ---

    fun openCloakRefill(target: CloakRefillTarget) {
        _effects.tryEmit(RegentsUiEffect.SwitchTab(1))
        openModal(
            ActiveModalSheet.SendUsdc(
                initialRecipient = target.depositAddress.value,
                initialAmount = "10.00",
                initialMemo = "Refill ${target.title} (${target.deviceName})",
            )
        )
    }

    fun sendBaseUsdc(
        activity: FragmentActivity?,
        recipient: EvmAddress,
        amount: BaseUSDC,
        memo: String,
    ) {
        viewModelScope.launch {
            val bio = BiometricGate.authenticate(
                activity,
                "Confirm Base USDC Transfer",
                "Send ${amount.formattedWithTicker()} to ${recipient.shortened}",
            )
            if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) {
                postSnackbar("Transfer cancelled")
                return@launch
            }

            val smartAcct = _uiState.value.smartAccountAddress
                ?: return@launch postSnackbar("No active smart account address.")
            val calldata = amount.encodeErc20TransferCalldata(recipient)
            val prepared = PreparedUsdcTransfer(
                action = "pay",
                chainId = BaseChain.CHAIN_ID,
                to = BaseChain.USDC_CONTRACT,
                value = "0",
                data = calldata,
                expectedSigner = smartAcct,
            )
            val validation = prepared.validate(smartAcct, recipient, amount)
            if (validation is PreparedUsdcTransfer.ValidationResult.Invalid) {
                postSnackbar("Blocked invalid transfer: ${validation.reason}")
                return@launch
            }

            _uiState.update { it.copy(isSubmittingAction = true) }
            val txResult = if (_uiState.value.isPreviewSession) {
                Result.success("0x${UUID.randomUUID().toString().replace("-", "").padEnd(64, 'a')}")
            } else {
                container.authManager.sendEthereumTransaction(to = BaseChain.USDC_CONTRACT, data = calldata)
            }

            txResult.onSuccess { txHash ->
                val newRecord = UnifiedActivityItem(
                    id = "tx_${System.currentTimeMillis()}",
                    kind = if (memo.startsWith("Refill", ignoreCase = true)) "refill" else "payment_request",
                    title = "Sent to ${recipient.shortened}",
                    subtitle = memo.ifBlank { "Base Mainnet USDC" },
                    status = "complete",
                    direction = "out",
                    amountUSDC = amount.formattedDollars(includeSymbol = false),
                    amountMicroUSDC = amount.microUnits,
                    counterparty = recipient.shortened,
                    txHash = txHash,
                    timestamp = Instant.now().toString(),
                )
                _uiState.update { state ->
                    state.copy(
                        isSubmittingAction = false,
                        activeModal = null,
                        smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(amount),
                        activityFeed = listOf(newRecord) + state.activityFeed,
                        settlementBurstKey = System.currentTimeMillis(),
                    )
                }
                syncHomeScreenWidget()
                postSnackbar("Sent ${amount.formattedWithTicker()} on Base")
            }.onFailure { err ->
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar("Send failed: ${err.message}")
            }
        }
    }

    fun startHostedRamp(direction: RampDirection, amount: BaseUSDC, paymentMethod: String) {
        viewModelScope.launch {
            val walletAddr = EvmAddress.parse(_uiState.value.smartAccountAddress)
                ?: return@launch postSnackbar("Valid Base wallet address unavailable.")
            _uiState.update { it.copy(isSubmittingAction = true) }

            val checkoutUrl: String?
            val tx: RampTransaction
            if (_uiState.value.isPreviewSession) {
                checkoutUrl = "https://pay.coinbase.com/buy/select-asset?addresses=%7B%22${walletAddr.value}%22%3A%5B%22base%22%5D%7D&assets=%5B%22USDC%22%5D"
                tx = RampTransaction(
                    id = UUID.randomUUID().toString().lowercase(),
                    direction = direction,
                    method = RampMethod.COINBASE,
                    status = "awaitingCheckout",
                    amount = amount.formattedDollars(includeSymbol = false),
                    amountSide = if (direction == RampDirection.BUY) RampAmountSide.FIAT else RampAmountSide.CRYPTO,
                    paymentMethod = paymentMethod,
                    walletAddress = walletAddr.value,
                    createdAt = Instant.now().toString(),
                    updatedAt = Instant.now().toString(),
                    checkoutUrl = checkoutUrl,
                )
            } else {
                val res = runCatching {
                    val token = container.apiClient.createCdpToken()
                    val quoted = container.apiClient.quoteRamp(
                        direction = direction,
                        method = RampMethod.COINBASE,
                        amount = amount,
                        amountSide = if (direction == RampDirection.BUY) RampAmountSide.FIAT else RampAmountSide.CRYPTO,
                        paymentMethod = paymentMethod,
                        walletAccessToken = token,
                    )
                    val started = if (quoted.verifiedCheckoutUrl != null) quoted else container.apiClient.startRampCheckout(quoted.id)
                    val resolvedUrl = started.verifiedCheckoutUrl ?: if (direction == RampDirection.BUY) {
                        container.apiClient.createHostedOnrampSession(
                            partnerUserRef = _uiState.value.currentAccount.privyUserId.ifBlank { walletAddr.canonical },
                            destinationAddress = walletAddr,
                        )
                    } else null
                    started to resolvedUrl
                }.getOrElse { err ->
                    _uiState.update { it.copy(isSubmittingAction = false) }
                    postSnackbar("Could not open Coinbase checkout: ${err.message}")
                    return@launch
                }
                tx = res.first
                checkoutUrl = res.second
            }

            container.database.rampSubmissionDao().upsert(
                RampSubmissionEntity(
                    rampId = tx.id,
                    direction = tx.direction.wire,
                    amountMicroUnits = amount.microUnits,
                    status = tx.status,
                    txHash = tx.transactionHash,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
            )
            _uiState.update { state ->
                state.copy(isSubmittingAction = false, activeModal = null, rampSessions = listOf(tx) + state.rampSessions)
            }
            checkoutUrl?.let { _effects.tryEmit(RegentsUiEffect.OpenCustomTab(it)) }
        }
    }

    fun openCoinbaseApp() {
        _effects.tryEmit(RegentsUiEffect.OpenCoinbaseApp)
    }

    /**
     * Real 2-step Venice Base USDC x402 top-up using EIP-3009 `TransferWithAuthorization` EIP-712
     * signed by the Privy embedded wallet (`eth_signTypedData_v4`).
     */
    fun topUpVeniceX402(activity: FragmentActivity?, amount: BaseUSDC) {
        viewModelScope.launch {
            val bio = BiometricGate.authenticate(
                activity,
                "Fund Venice Private TEE",
                "Sign EIP-3009 authorization for ${amount.formattedWithTicker()}",
            )
            if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) return@launch

            _uiState.update { it.copy(isSubmittingAction = true) }
            if (_uiState.value.isPreviewSession) {
                val updated = VeniceAccountBalance(
                    usd = (_uiState.value.veniceBalance?.usd ?: 0.0) + amount.toBigDecimal().toDouble(),
                    diem = _uiState.value.veniceBalance?.diem,
                    canSpend = true,
                )
                _uiState.update { state ->
                    state.copy(
                        isSubmittingAction = false,
                        activeModal = null,
                        smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(amount),
                        veniceBalance = updated,
                        settlementBurstKey = System.currentTimeMillis(),
                    )
                }
                syncHomeScreenWidget()
                postSnackbar("Added ${amount.formattedDollars()} to Venice x402 credits (workspace preview)")
                return@launch
            }

            val signer = container.authManager.buildVeniceWalletSigner()
            if (signer == null) {
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar("Embedded Privy Base wallet required to sign EIP-3009 x402 authorization.")
                return@launch
            }

            runCatching {
                val terms = container.veniceClient.fetchTopUpTerms()
                container.veniceClient.topUpWithBaseUsdc(amount, terms, signer)
            }.onSuccess { receipt ->
                _uiState.update { state ->
                    state.copy(
                        isSubmittingAction = false,
                        activeModal = null,
                        smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(amount),
                        veniceBalance = VeniceAccountBalance(usd = receipt.newBalanceUsd, canSpend = true),
                        settlementBurstKey = System.currentTimeMillis(),
                    )
                }
                syncHomeScreenWidget()
                postSnackbar("Credited $${"%.2f".format(receipt.creditedUsd)} to Venice x402")
            }.onFailure { err ->
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar("Venice x402 top-up failed: ${err.message}")
            }
        }
    }

    fun exportActivityCsv() {
        viewModelScope.launch {
            val csv = if (_uiState.value.isPreviewSession) {
                UnifiedActivityExporter.exportCsv(_uiState.value.activityFeed)
            } else {
                runCatching { container.apiClient.fetchUnifiedActivityCsv() }
                    .getOrElse { UnifiedActivityExporter.exportCsv(_uiState.value.activityFeed) }
            }
            _effects.tryEmit(RegentsUiEffect.ShareText("Regents Activity CSV", csv))
        }
    }

    fun exportActivityJson() {
        val jsonOut = UnifiedActivityExporter.exportJson(_uiState.value.activityFeed)
        _effects.tryEmit(RegentsUiEffect.ShareText("Regents Activity JSON", jsonOut))
    }

    fun shareText(subject: String, text: String) {
        _effects.tryEmit(RegentsUiEffect.ShareText(subject, text))
    }

    // --- Agents, Spend Guardrails, Payment Requests & Techtree Writing Orders ---

    fun generateAgentPairingCode(name: String, kind: AgentKind) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAction = true) }
            val record = if (_uiState.value.isPreviewSession) {
                val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
                val code = (1..8).map { chars.random() }.joinToString("")
                PairingCodeIssued(
                    code = "${code.take(4)}-${code.drop(4)}",
                    expiresAt = Instant.now().plusSeconds(600).toString(),
                    name = name.ifBlank { kind.displayName },
                    kind = kind.wire,
                )
            } else {
                runCatching { container.apiClient.createPairingCode(name, kind) }.getOrElse {
                    _uiState.update { s -> s.copy(isSubmittingAction = false) }
                    postSnackbar("Could not create pairing code: ${it.message}")
                    return@launch
                }
            }
            _uiState.update { it.copy(isSubmittingAction = false, generatedPairingCode = record) }
        }
    }

    fun confirmAgentPairingCode(code: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAction = true) }
            val agent = if (_uiState.value.isPreviewSession) {
                AgentRecord(
                    id = "ag_${System.currentTimeMillis()}",
                    name = "Agent $code",
                    kind = "muse",
                    walletAddress = "0x5555555555555555555555555555555555555555",
                    trust = "paired",
                    addedAt = Instant.now().toString(),
                )
            } else {
                runCatching { container.apiClient.confirmPairing(code) }.getOrElse {
                    _uiState.update { s -> s.copy(isSubmittingAction = false) }
                    postSnackbar("Agent pairing failed: ${it.message}")
                    return@launch
                }
            }
            _uiState.update { state ->
                state.copy(
                    isSubmittingAction = false,
                    activeModal = null,
                    agents = listOf(agent) + state.agents.filterNot { it.id == agent.id },
                )
            }
            postSnackbar("Paired ${agent.name}")
        }
    }

    fun toggleAgentPause(agent: AgentRecord) {
        val current = _uiState.value.agentPolicies[agent.id]
            ?: _uiState.value.globalSpendPolicy.copy(subjectId = agent.id, subjectName = agent.name)
        saveSpendPolicy(current.copy(isPaused = !current.isPaused))
    }

    fun deleteAgent(agent: AgentRecord) {
        viewModelScope.launch {
            if (!_uiState.value.isPreviewSession) {
                runCatching { container.apiClient.removeAgent(agent.id) }
            }
            _uiState.update { state -> state.copy(agents = state.agents.filterNot { it.id == agent.id }) }
            postSnackbar("Removed ${agent.name}")
        }
    }

    fun saveSpendPolicy(policy: RegentSpendPolicy) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAction = true) }
            val saved = if (_uiState.value.isPreviewSession) {
                policy.copy(updatedAt = Instant.now().toString())
            } else {
                runCatching { container.apiClient.upsertSpendPolicy(policy) }.getOrElse {
                    _uiState.update { s -> s.copy(isSubmittingAction = false) }
                    postSnackbar("Could not save policy: ${it.message}")
                    return@launch
                }
            }
            _uiState.update { state ->
                if (saved.subjectId == "global") {
                    state.copy(isSubmittingAction = false, activeModal = null, globalSpendPolicy = saved)
                } else {
                    state.copy(
                        isSubmittingAction = false,
                        activeModal = null,
                        agentPolicies = state.agentPolicies + (saved.subjectId to saved),
                    )
                }
            }
            postSnackbar("Spend guardrails updated")
        }
    }

    fun approvePaymentRequest(activity: FragmentActivity?, request: PaymentRequestRecord) {
        viewModelScope.launch {
            val policy = _uiState.value.agentPolicies[request.agentId] ?: _uiState.value.globalSpendPolicy
            val decision = RegentSpendPolicy.evaluateOptional(policy, request.parsedAmount)
            if (decision is SpendPolicyDecision.Deny) {
                postSnackbar("Blocked by fail-closed spend guardrail (policy paused or invalid amount).")
                return@launch
            }
            if (decision is SpendPolicyDecision.RequireBiometric) {
                val bio = BiometricGate.authenticate(
                    activity,
                    "Approve Agent Payment",
                    "${request.agentName} · ${request.parsedAmount.formattedWithTicker()}",
                )
                if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) {
                    postSnackbar("Approval cancelled")
                    return@launch
                }
            }
            val smartAcct = EvmAddress.parse(_uiState.value.smartAccountAddress)
                ?: return@launch postSnackbar("No valid smart account address.")
            val expectedRecipient = request.recipientAddress
                ?: return@launch postSnackbar("Invalid recipient address on request.")

            _uiState.update { it.copy(isSubmittingAction = true) }

            val prepared = if (_uiState.value.isPreviewSession) {
                PreparedUsdcTransfer(
                    action = "pay",
                    chainId = BaseChain.CHAIN_ID,
                    to = BaseChain.USDC_CONTRACT,
                    value = "0",
                    data = request.parsedAmount.encodeErc20TransferCalldata(expectedRecipient),
                    expectedSigner = smartAcct.value,
                )
            } else {
                runCatching { container.apiClient.preparePaymentRequest(request.id, smartAcct) }.getOrElse {
                    _uiState.update { s -> s.copy(isSubmittingAction = false) }
                    postSnackbar("Failed to prepare transfer: ${it.message}")
                    return@launch
                }
            }

            when (val check = prepared.validate(smartAcct.value, expectedRecipient, request.parsedAmount)) {
                is PreparedUsdcTransfer.ValidationResult.Invalid -> {
                    _uiState.update { it.copy(isSubmittingAction = false) }
                    postSnackbar("Calldata verification failed: ${check.reason}")
                    return@launch
                }
                is PreparedUsdcTransfer.ValidationResult.Valid -> Unit
            }

            val txHash = if (_uiState.value.isPreviewSession) {
                "0x${UUID.randomUUID().toString().replace("-", "").padEnd(64, 'b')}"
            } else {
                val hash = container.authManager.sendEthereumTransaction(prepared.to, prepared.data).getOrElse { err ->
                    _uiState.update { it.copy(isSubmittingAction = false) }
                    postSnackbar("Signing failed: ${err.message}")
                    return@launch
                }
                val walletAccessToken = runCatching { container.apiClient.createCdpToken() }.getOrDefault("")
                runCatching { container.apiClient.confirmPaymentRequestPaid(request.id, hash, walletAccessToken) }
                hash
            }

            _uiState.update { state ->
                state.copy(
                    isSubmittingAction = false,
                    smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(request.parsedAmount),
                    paymentRequests = state.paymentRequests.map {
                        if (it.id == request.id) it.copy(status = "paid", txHash = txHash) else it
                    },
                    settlementBurstKey = System.currentTimeMillis(),
                    activeModal = null,
                )
            }
            syncHomeScreenWidget()
            postSnackbar("Approved & settled ${request.parsedAmount.formattedDollars()}")
        }
    }

    fun declinePaymentRequest(request: PaymentRequestRecord) {
        viewModelScope.launch {
            if (!_uiState.value.isPreviewSession) {
                runCatching { container.apiClient.declinePaymentRequest(request.id) }
            }
            _uiState.update { state ->
                state.copy(
                    activeModal = null,
                    paymentRequests = state.paymentRequests.map {
                        if (it.id == request.id) it.copy(status = "declined") else it
                    },
                )
            }
            syncHomeScreenWidget()
            postSnackbar("Declined request from ${request.agentName}")
        }
    }

    fun refreshWritingOrders() {
        viewModelScope.launch {
            if (_uiState.value.isPreviewSession) return@launch
            runCatching { container.apiClient.listWritingOrders() }
                .onSuccess { orders -> _uiState.update { it.copy(writingOrders = orders) } }
                .onFailure { postSnackbar("Could not fetch writing orders: ${it.message}") }
        }
    }

    fun createWritingModelDraft() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAction = true) }
            val created = if (_uiState.value.isPreviewSession) {
                val id = UUID.randomUUID().toString()
                WritingModelOrder(
                    id = id,
                    handle = "@regent",
                    product = WritingModelOrder.TWEET_WRITER_PRODUCT,
                    stage = "needsExamples",
                    quote = WritingModelOrder.Quote(totalMinor = 1500, currency = "USD", expiresAt = Instant.now().plusSeconds(3600).toString()),
                    websiteURL = "https://regents.sh/techtree/account/orders/$id",
                )
            } else {
                runCatching { container.apiClient.createWritingOrder() }.getOrElse {
                    _uiState.update { s -> s.copy(isSubmittingAction = false) }
                    postSnackbar("Order failed: ${it.message}")
                    return@launch
                }
            }
            _uiState.update { state ->
                state.copy(isSubmittingAction = false, writingOrders = listOf(created) + state.writingOrders)
            }
            postSnackbar("Created Techtree writing model draft")
        }
    }

    // --- Chat, Pre-Send Cloud Review, Immutable Sent Receipts & Local Tools ---

    fun updateComposerText(text: String) {
        _uiState.update { it.copy(composerText = text) }
    }

    fun selectThread(threadId: String) {
        redactionMap.clear()
        _uiState.update { it.copy(activeThreadId = threadId, redactionSnapshot = emptyList()) }
    }

    fun createNewThread() {
        viewModelScope.launch {
            val thread = createDefaultThread(_uiState.value.preferences)
            persistThread(thread)
            redactionMap.clear()
            _uiState.update { it.copy(activeThreadId = thread.id, redactionSnapshot = emptyList()) }
        }
    }

    fun deleteThread(threadId: String) {
        viewModelScope.launch { container.database.chatThreadDao().deleteById(threadId) }
    }

    fun attachDocument(uri: Uri) {
        viewModelScope.launch {
            val attachment = container.documentExtractor.extract(uri)
            if (attachment != null) {
                _uiState.update { it.copy(pendingAttachments = it.pendingAttachments + attachment) }
            } else {
                postSnackbar("Could not read selected file")
            }
        }
    }

    fun removeAttachment(id: String) {
        _uiState.update { it.copy(pendingAttachments = it.pendingAttachments.filterNot { a -> a.id == id }) }
    }

    fun toggleReadAloud(messageId: String, text: String) {
        container.speechController.toggleSpeak(messageId, text)
    }

    fun sendChatPrompt(allowTripwireOverride: Boolean = false) {
        val state = _uiState.value
        val rawPrompt = state.composerText.trim()
        val attachments = state.pendingAttachments
        if (rawPrompt.isEmpty() && attachments.isEmpty()) return

        val prefs = state.preferences
        val route = prefs.activeRoute
        val connectionsPolicy = prefs.privacyState.allowedConnectionsPolicy
        if (route.isCloud && !connectionsPolicy.allowsRemoteAi) {
            postSnackbar(connectionsPolicy.refusalMessage(route.displayName))
            return
        }

        val combinedForScan = buildString {
            append(rawPrompt)
            attachments.forEach {
                append("\n\n[File: ${it.fileName}]\n")
                append(it.extractedText)
            }
        }

        val shieldEnabled = prefs.privacyShieldEnabled || prefs.privacyState.isMasterEnabled
        val decision = PrivacyShieldPolicy.prepareOutbound(
            rawText = combinedForScan,
            redactionMap = redactionMap,
            isCloudRoute = route.isCloud,
            privacyShieldEnabled = shieldEnabled,
            customEntities = prefs.customPrivateEntities,
            allowTripwireOverride = allowTripwireOverride,
        )

        if (decision is PrivacyShieldPolicy.OutboundDecision.BlockedByTripwire) {
            _uiState.update { it.copy(pendingTripwireHits = decision.hits) }
            return
        }

        val ready = decision as PrivacyShieldPolicy.OutboundDecision.Ready
        val activeThread = state.activeThread ?: createDefaultThread(prefs)

        // Build exact wire messages for cloud review & transmission:
        // - NEVER sends USER.md or MEMORY.md to cloud!
        // - Per-thread local-to-cloud privacy boundary: excludes prior local-only turns
        //   (On-Device / Cloak Desktop) so private offline context never leaks when switching to cloud.
        val presetPrompt = SystemPromptPreset.byId(prefs.systemPromptPresetId).prompt
        var excludedLocalTurnCount = 0
        val cloudEligibleHistory = if (route.isCloud) {
            val recent = activeThread.messages.takeLast(12)
            val kept = mutableListOf<ChatMessage>()
            var idx = 0
            while (idx < recent.size) {
                val msg = recent[idx]
                if (msg.role == ChatRole.USER && idx + 1 < recent.size && recent[idx + 1].role == ChatRole.ASSISTANT) {
                    val reply = recent[idx + 1]
                    val replyRoute = reply.route
                    if (replyRoute != null && !replyRoute.isCloud) {
                        excludedLocalTurnCount++
                        idx += 2
                        continue
                    }
                    kept += msg
                    kept += reply
                    idx += 2
                } else {
                    val msgRoute = msg.route
                    if (msgRoute == null || msgRoute.isCloud) kept += msg
                    idx++
                }
            }
            kept.takeLast(8)
        } else {
            activeThread.messages.takeLast(8)
        }

        val wireMessages = buildList {
            if (route.isCloud) {
                val cloudSystem = presetPrompt.ifBlank { "You are Regents, a concise private AI assistant." }
                add(CloudWireMessage("0-system", "system", cloudSystem))
            }
            cloudEligibleHistory.forEachIndexed { idx, m ->
                val redacted = m.redactedOutboundContent
                val content = if (route.isCloud && redacted != null) redacted else m.content
                add(CloudWireMessage("${idx + 1}-${m.role.name.lowercase()}", if (m.role == ChatRole.USER) "user" else "assistant", content))
            }
            add(CloudWireMessage("final-user", "user", ready.outboundText))
        }

        val preparedCloud = if (route.isCloud) {
            PreparedCloudRequest.build(
                threadId = activeThread.id,
                route = route,
                modelName = prefs.activeModelId,
                wireMessages = wireMessages,
                outgoingText = ready.outboundText,
                redactionEntries = redactionMap.snapshot(),
                priorTurnCount = cloudEligibleHistory.size / 2,
                excludedLocalTurnCount = excludedLocalTurnCount,
            )
        } else null

        if (route.isCloud && prefs.reviewBeforeCloudSend && preparedCloud != null) {
            pendingReviewedCloudTurn = PendingCloudTurn(
                prepared = preparedCloud,
                rawPrompt = rawPrompt,
                attachments = attachments,
                redactionCount = ready.redactionCount,
            )
            _uiState.update {
                it.copy(
                    pendingTripwireHits = null,
                    redactionSnapshot = redactionMap.snapshot(),
                    activeModal = ActiveModalSheet.PreSendCloudReview(preparedCloud),
                )
            }
            return
        }

        executePreparedTurn(
            rawPrompt = rawPrompt,
            outboundText = ready.outboundText,
            attachments = attachments,
            redactionCount = ready.redactionCount,
            preparedCloud = preparedCloud,
        )
    }

    fun approveReviewedCloudSend() {
        val pending = pendingReviewedCloudTurn ?: return
        pendingReviewedCloudTurn = null
        _uiState.update { it.copy(activeModal = null) }
        executePreparedTurn(
            rawPrompt = pending.rawPrompt,
            outboundText = pending.prepared.outgoingText,
            attachments = pending.attachments,
            redactionCount = pending.redactionCount,
            preparedCloud = pending.prepared,
        )
    }

    private fun executePreparedTurn(
        rawPrompt: String,
        outboundText: String,
        attachments: List<ChatAttachment>,
        redactionCount: Int,
        preparedCloud: PreparedCloudRequest?,
    ) {
        val state = _uiState.value
        val prefs = state.preferences
        val route = prefs.activeRoute
        val activeThread = state.activeThread ?: createDefaultThread(prefs)

        _uiState.update {
            it.copy(
                composerText = "",
                pendingAttachments = emptyList(),
                pendingTripwireHits = null,
                redactionSnapshot = redactionMap.snapshot(),
            )
        }

        val now = System.currentTimeMillis()
        val userMsg = ChatMessage(
            id = "msg_u_$now",
            role = ChatRole.USER,
            content = rawPrompt.ifBlank { "Analyze attached document(s)." },
            redactedOutboundContent = if (redactionCount > 0) outboundText else null,
            redactionCount = redactionCount,
            attachments = attachments,
            createdAtEpochMs = now,
        )

        val toolSnapshot = RegentsToolContextSnapshot(
            smartAccountAddress = state.smartAccountAddress,
            smartAccountUsdc = state.smartAccountUsdc,
            connectedVaults = state.connectedVaults,
            agents = state.agents,
            pendingRequests = state.paymentRequests,
            spendPolicy = state.globalSpendPolicy,
            hideBalances = prefs.privacyState.hideBalances,
        )
        val initialToolTraces = if (!route.isCloud) {
            RegentsToolExecutor.detectRelevantTools(rawPrompt).map { RegentsToolExecutor.execute(it, toolSnapshot) }
        } else {
            emptyList()
        }
        val collectedToolTraces = initialToolTraces.toMutableList()
        val cloudToolDefs = RegentsToolKind.entries.map { OpenAiToolDefinition(it.toolName, it.description) }

        val assistantId = "msg_a_${now + 1}"
        val assistantPlaceholder = ChatMessage(
            id = assistantId,
            role = ChatRole.ASSISTANT,
            content = "",
            redactionCount = redactionCount,
            route = route,
            modelId = prefs.activeModelId,
            toolTraces = initialToolTraces,
            createdAtEpochMs = now + 1,
            isStreaming = true,
        )

        val updatedTitle = if (activeThread.messages.isEmpty()) userMsg.content.take(36) else activeThread.title
        val threadWithPending = activeThread.copy(
            title = updatedTitle,
            route = route,
            modelId = prefs.activeModelId,
            messages = activeThread.messages + userMsg + assistantPlaceholder,
            updatedAtEpochMs = now,
        )

        streamingJob?.cancel()
        streamingJob = viewModelScope.launch {
            _uiState.update { it.copy(isStreamingChat = true) }
            persistThread(threadWithPending)

            val presetPrompt = SystemPromptPreset.byId(prefs.systemPromptPresetId).prompt
            val openAiMessages = if (route.isCloud && preparedCloud != null) {
                // Strictly use the reviewed/redacted cloud wire messages (zero USER.md / MEMORY.md leak!)
                preparedCloud.wireMessages.map { OpenAiChatMessage(it.role, it.content) }
            } else {
                val localSystem = buildString {
                    appendLine(presetPrompt.ifBlank { "You are Regents, a concise private AI assistant." })
                    if (state.userMdContent.isNotBlank()) appendLine("User profile:\n${state.userMdContent.take(1_500)}")
                    if (state.memoryMdContent.isNotBlank()) appendLine("Local notes:\n${state.memoryMdContent.take(1_500)}")
                    if (initialToolTraces.isNotEmpty()) {
                        appendLine("Verified local Regents tool output:")
                        initialToolTraces.forEach { appendLine("- ${it.toolName}: ${it.resultSummary}") }
                    }
                }
                buildList {
                    add(OpenAiChatMessage("system", localSystem))
                    activeThread.messages.takeLast(8).forEach { m ->
                        add(OpenAiChatMessage(if (m.role == ChatRole.USER) "user" else "assistant", m.content))
                    }
                    add(OpenAiChatMessage("user", outboundText))
                }
            }

            val startMs = System.currentTimeMillis()
            val accumulatedText = StringBuilder()
            val accumulatedReasoning = StringBuilder()
            var promptTokens: Int? = null
            var completionTokens: Int? = null
            var costUsd: Double? = null
            var sentReceipt: SentCloudReceipt? = null
            var errorMsg: String? = null

            try {
                when (route) {
                    InferenceRoute.CLOAK_DESKTOP -> {
                        val device = prefs.pairedCloakDevice
                            ?: throw IllegalStateException("Pair Cloak Desktop in the Cloak Deck first.")
                        val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
                            ?: throw IllegalStateException("Missing Cloak bearer token; re-pair desktop.")
                        val history = activeThread.messages
                            .filter { !it.wasStopped && it.content.isNotBlank() && it.role != ChatRole.SYSTEM }
                            .takeLast(12)
                            .map { CloakChatHistoryEntry(if (it.role == ChatRole.USER) "user" else "assistant", it.content) }
                        val reply = container.cloakClient.sendChatTurn(
                            device = device,
                            bearerToken = token,
                            request = CloakChatTurnRequest(
                                threadID = activeThread.cloakThreadId,
                                prompt = outboundText,
                                history = history,
                                model = prefs.activeModelId.takeUnless { it == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID },
                                maxTokens = prefs.inferenceParameters.maxTokens,
                            ),
                        )
                        accumulatedText.append(reply.answer)
                    }

                    InferenceRoute.VENICE_TEE -> {
                        val auth = resolveVeniceAuth()
                            ?: throw IllegalStateException("Add a Venice API key in Settings or sign in with Privy for x402 wallet auth.")
                        val selectedModel = state.availableModels.firstOrNull { it.id == prefs.activeModelId }
                        val advertisedTools = if (selectedModel?.supportsTools == false) emptyList() else cloudToolDefs
                        val conversationMsgs = openAiMessages.toMutableList()

                        for (round in 0..2) {
                            var pendingCalls: List<OpenAiToolCall> = emptyList()
                            container.veniceClient.streamChat(
                                auth = auth,
                                modelId = prefs.activeModelId,
                                messages = conversationMsgs,
                                parameters = prefs.inferenceParameters,
                                tools = advertisedTools,
                                onRequestSent = { if (sentReceipt == null) sentReceipt = preparedCloud?.toSentReceipt() },
                            ).collect { chunk ->
                                if (chunk.reasoningDelta.isNotEmpty()) accumulatedReasoning.append(chunk.reasoningDelta)
                                if (chunk.deltaText.isNotEmpty()) accumulatedText.append(chunk.deltaText)
                                if (chunk.deltaText.isNotEmpty() || chunk.reasoningDelta.isNotEmpty()) {
                                    updateStreamingMessage(
                                        threadId = threadWithPending.id,
                                        messageId = assistantId,
                                        content = redactionMap.restore(accumulatedText.toString()),
                                        reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                        toolTraces = collectedToolTraces.toList(),
                                        streaming = true,
                                    )
                                }
                                if (chunk.completedToolCalls.isNotEmpty()) pendingCalls = chunk.completedToolCalls
                                if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                                if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                                if (chunk.costUsd != null) costUsd = chunk.costUsd
                            }
                            if (pendingCalls.isEmpty() || round == 2) break
                            conversationMsgs += OpenAiChatMessage(role = "assistant", content = "", toolCalls = pendingCalls)
                            pendingCalls.forEach { call ->
                                val trace = RegentsToolExecutor.executeByName(call.name, toolSnapshot)
                                collectedToolTraces += trace
                                conversationMsgs += OpenAiChatMessage(
                                    role = "tool",
                                    name = call.name,
                                    toolCallId = call.id,
                                    content = trace.resultSummary,
                                )
                            }
                            updateStreamingMessage(
                                threadId = threadWithPending.id,
                                messageId = assistantId,
                                content = redactionMap.restore(accumulatedText.toString()),
                                reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                toolTraces = collectedToolTraces.toList(),
                                streaming = true,
                            )
                        }
                    }

                    InferenceRoute.BOUNDLESS_MPP -> {
                        val apiKey = container.secureVaultStore.getSecret(SecureVaultStore.KEY_BOUNDLESS_API_KEY)
                        val conversationMsgs = openAiMessages.toMutableList()
                        for (round in 0..2) {
                            var pendingCalls: List<OpenAiToolCall> = emptyList()
                            container.boundlessClient.streamChat(
                                gatewayUrl = prefs.boundlessGatewayUrl,
                                apiKey = apiKey,
                                modelId = prefs.activeModelId,
                                messages = conversationMsgs,
                                parameters = prefs.inferenceParameters,
                                tools = cloudToolDefs,
                                onRequestSent = { if (sentReceipt == null) sentReceipt = preparedCloud?.toSentReceipt() },
                            ).collect { chunk ->
                                if (chunk.reasoningDelta.isNotEmpty()) accumulatedReasoning.append(chunk.reasoningDelta)
                                if (chunk.deltaText.isNotEmpty()) accumulatedText.append(chunk.deltaText)
                                if (chunk.deltaText.isNotEmpty() || chunk.reasoningDelta.isNotEmpty()) {
                                    updateStreamingMessage(
                                        threadId = threadWithPending.id,
                                        messageId = assistantId,
                                        content = redactionMap.restore(accumulatedText.toString()),
                                        reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                        toolTraces = collectedToolTraces.toList(),
                                        streaming = true,
                                    )
                                }
                                if (chunk.completedToolCalls.isNotEmpty()) pendingCalls = chunk.completedToolCalls
                                if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                                if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                                if (chunk.costUsd != null) costUsd = chunk.costUsd
                            }
                            if (pendingCalls.isEmpty() || round == 2) break
                            conversationMsgs += OpenAiChatMessage(role = "assistant", content = "", toolCalls = pendingCalls)
                            pendingCalls.forEach { call ->
                                val trace = RegentsToolExecutor.executeByName(call.name, toolSnapshot)
                                collectedToolTraces += trace
                                conversationMsgs += OpenAiChatMessage(
                                    role = "tool",
                                    name = call.name,
                                    toolCallId = call.id,
                                    content = trace.resultSummary,
                                )
                            }
                            updateStreamingMessage(
                                threadId = threadWithPending.id,
                                messageId = assistantId,
                                content = redactionMap.restore(accumulatedText.toString()),
                                reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                toolTraces = collectedToolTraces.toList(),
                                streaming = true,
                            )
                        }
                    }

                    InferenceRoute.ON_DEVICE -> {
                        val model = state.availableModels.firstOrNull { it.id == prefs.activeModelId }
                            ?: DefaultModels.curatedModels.first { it.route == InferenceRoute.ON_DEVICE }
                        container.onDeviceInferenceEngine.streamLocalReply(
                            model = model,
                            messages = openAiMessages,
                            toolSummaries = initialToolTraces.map { "${it.toolName}: ${it.resultSummary}" },
                            telemetry = container.deviceTelemetry.snapshot(),
                            parameters = prefs.inferenceParameters,
                        ).collect { chunk ->
                            if (chunk.deltaText.isNotEmpty()) {
                                accumulatedText.append(chunk.deltaText)
                                updateStreamingMessage(
                                    threadId = threadWithPending.id,
                                    messageId = assistantId,
                                    content = accumulatedText.toString(),
                                    reasoning = null,
                                    toolTraces = collectedToolTraces.toList(),
                                    streaming = true,
                                )
                            }
                            if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                            if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                        }
                    }
                }
            } catch (e: Exception) {
                errorMsg = e.message ?: "Inference failed."
            }

            val rawReply = accumulatedText.toString()
            val restoredCount = redactionMap.snapshot().count { rawReply.contains(it.placeholder) }
            val finalText = redactionMap.restore(rawReply)
            val finalReceipt = sentReceipt?.copy(restoredPlaceholderCount = restoredCount)
            val latency = System.currentTimeMillis() - startMs

            val completedThread = (_uiState.value.threads.firstOrNull { it.id == threadWithPending.id } ?: threadWithPending)
                .let { t ->
                    t.copy(
                        messages = t.messages.map { m ->
                            if (m.id == assistantId) {
                                m.copy(
                                    content = finalText.ifBlank { if (errorMsg != null) "Unable to complete request." else "" },
                                    reasoningContent = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                    sentCloudReceipt = finalReceipt,
                                    toolTraces = collectedToolTraces.toList(),
                                    promptTokens = promptTokens,
                                    completionTokens = completionTokens,
                                    costUsd = costUsd,
                                    latencyMs = latency,
                                    isStreaming = false,
                                    errorMessage = errorMsg,
                                )
                            } else m
                        },
                        updatedAtEpochMs = System.currentTimeMillis(),
                    )
                }

            persistThread(completedThread)
            _uiState.update { it.copy(isStreamingChat = false) }
        }
    }

    fun dismissTripwireWarning() {
        _uiState.update { it.copy(pendingTripwireHits = null) }
    }

    fun stopChatStreaming() {
        streamingJob?.cancel()
        streamingJob = null
        _uiState.update { state ->
            state.copy(
                isStreamingChat = false,
                threads = state.threads.map { t ->
                    t.copy(messages = t.messages.map { m -> if (m.isStreaming) m.copy(isStreaming = false, wasStopped = true) else m })
                },
            )
        }
    }

    private fun updateStreamingMessage(
        threadId: String,
        messageId: String,
        content: String,
        reasoning: String?,
        toolTraces: List<ToolCallTrace>,
        streaming: Boolean,
    ) {
        _uiState.update { state ->
            state.copy(
                threads = state.threads.map { thread ->
                    if (thread.id != threadId) thread
                    else thread.copy(
                        messages = thread.messages.map { msg ->
                            if (msg.id == messageId) {
                                msg.copy(
                                    content = content,
                                    reasoningContent = reasoning,
                                    toolTraces = toolTraces,
                                    isStreaming = streaming,
                                )
                            } else msg
                        }
                    )
                }
            )
        }
    }

    private suspend fun persistThread(thread: ChatThread) {
        val encoded = json.encodeToString(thread)
        val encrypted = container.secureVaultStore.encryptBlob(encoded, "chat:${thread.id}")
        container.database.chatThreadDao().upsert(
            ChatThreadEntity(
                id = thread.id,
                encryptedPayload = encrypted,
                pinned = thread.pinned,
                updatedAtEpochMs = thread.updatedAtEpochMs,
            )
        )
    }

    private fun createDefaultThread(prefs: RegentsPreferences): ChatThread {
        val now = System.currentTimeMillis()
        return ChatThread(
            id = "thread_$now",
            title = "New Private Chat",
            route = prefs.activeRoute,
            modelId = prefs.activeModelId,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
    }

    // --- Cloak Desktop Companion v2 ---

    fun startLanDiscovery() {
        container.cloakNsdDiscovery.startDiscovery()
    }

    private fun pairCloakDesktop(payload: RegentUniversalQR.Payload.CloakPairing) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAction = true) }
            runCatching {
                container.cloakClient.pairDevice(
                    endpointUrl = payload.endpointUrl,
                    tailscaleUrl = payload.tailscaleUrl,
                    inviteToken = payload.pairingCode,
                    fallbackDeviceName = payload.deviceName ?: "Cloak Desktop",
                    fingerprint = payload.fingerprint,
                    mobileDeviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                )
            }.onSuccess { result ->
                container.secureVaultStore.putSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN, result.bearerToken)
                container.preferencesRepository.setPairedCloakDevice(result.device)
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar(
                    if (result.device.confirmed) "Paired Cloak Desktop (${result.device.deviceName})"
                    else "Approve pairing on ${result.device.deviceName} to complete"
                )
                refreshCloakCompanionState(result.device)
            }.onFailure { err ->
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar("Cloak pairing failed: ${err.message}")
            }
        }
    }

    private fun refreshCloakCompanionState(device: CloakPairedDevice) {
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            var active = device
            if (!device.confirmed) {
                runCatching { container.cloakClient.confirmDeviceStatus(device, token) }.onSuccess { updated ->
                    active = updated
                    container.preferencesRepository.setPairedCloakDevice(updated)
                }
            }
            if (!active.confirmed) return@launch
            runCatching { container.cloakClient.getWalletsSummary(active, token) }
                .onSuccess { summary -> _uiState.update { it.copy(cloakWallets = summary) } }
            runCatching { container.cloakClient.getPendingApprovals(active, token) }
                .onSuccess { approvals -> _uiState.update { it.copy(cloakApprovals = approvals) } }
            runCatching { container.cloakClient.fetchIncomingTranscripts(active, token) }
                .onSuccess { list -> _uiState.update { it.copy(incomingCloakTranscripts = list) } }
        }
    }

    fun syncCloakWallets() {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return postSnackbar("Pair Cloak Desktop first.")
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.getWalletsSummary(device, token) }
                .onSuccess { summary ->
                    _uiState.update { it.copy(cloakWallets = summary) }
                    postSnackbar("Cloak 5-rail wallets verified via HMAC-SHA256")
                }
                .onFailure { postSnackbar("Cloak wallet sync failed: ${it.message}") }
        }
    }

    fun syncCloakGuardianVault() {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return postSnackbar("Pair Cloak Desktop first.")
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            _uiState.update { it.copy(isSubmittingAction = true, cloakGuardianStatus = "Syncing & verifying HMAC…") }
            runCatching { container.cloakClient.getGuardianBundle(device, token) }
                .onSuccess { bundle ->
                    container.secureVaultStore.saveGuardianBundleJson(json.encodeToString(bundle))
                    _uiState.update {
                        it.copy(
                            isSubmittingAction = false,
                            cloakGuardianBundle = bundle,
                            cloakGuardianStatus = "Verified & sealed in Android Keystore",
                        )
                    }
                    postSnackbar("Cloak Guardian vault synced & verified")
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isSubmittingAction = false, cloakGuardianStatus = err.message) }
                    postSnackbar("Guardian sync failed: ${err.message}")
                }
        }
    }

    fun verifyGuardianBiometric(activity: FragmentActivity?) {
        viewModelScope.launch {
            when (BiometricGate.authenticate(activity, "Verify Guardian Vault", "Confirm hardware biometrics")) {
                BiometricGate.Result.Authenticated -> _uiState.update {
                    it.copy(cloakGuardianStatus = "Biometric verification passed · Integrity confirmed")
                }
                else -> postSnackbar("Biometric check did not complete")
            }
        }
    }

    fun deleteGuardianBackup() {
        viewModelScope.launch {
            container.secureVaultStore.deleteGuardianBundle()
            _uiState.update { it.copy(cloakGuardianBundle = null, cloakGuardianStatus = "Local backup deleted") }
        }
    }

    fun pushActiveThreadToCloakDesktop() {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return postSnackbar("Pair Cloak Desktop first.")
        val thread = _uiState.value.activeThread ?: return
        val transcript = CloakTranscript.fromChatThread(thread)
        if (!transcript.validate()) {
            postSnackbar("Active thread has no completed messages to hand off.")
            return
        }
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.sendTranscript(device, token, transcript) }
                .onSuccess { postSnackbar("Pushed '${transcript.title}' to ${device.deviceName}") }
                .onFailure { postSnackbar("Thread handoff failed: ${it.message}") }
        }
    }

    fun pullCloakTranscript(transcript: CloakTranscript) {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val imported = transcript.toLocalChatThread()
            persistThread(imported)
            _uiState.update { state ->
                state.copy(
                    activeThreadId = imported.id,
                    incomingCloakTranscripts = state.incomingCloakTranscripts.filterNot { it.id == transcript.id },
                )
            }
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token != null) {
                runCatching { container.cloakClient.acknowledgeTransfer(device, token, transcript.id) }
            }
            postSnackbar("Imported '${transcript.title}' from Cloak Desktop")
        }
    }

    fun submitCloakApprovalDecision(activity: FragmentActivity?, approval: CloakPendingApproval, approved: Boolean) {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            if (approved) {
                val bio = BiometricGate.authenticate(activity, "Approve Desktop Action", "Verify identity for ${approval.deviceName}")
                if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) return@launch
            }
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            _uiState.update { it.copy(isSubmittingAction = true) }
            val decisionBody = CloakRemoteApprovalDecisionRequest(
                decision = if (approved) "approved" else "rejected",
                challengeNonce = approval.challengeNonce.ifBlank { approval.id },
                biometricVerified = approved,
                decidedByDevice = "${Build.MANUFACTURER} ${Build.MODEL}",
            )
            runCatching { container.cloakClient.submitApprovalDecision(device, token, approval.id, decisionBody) }
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            isSubmittingAction = false,
                            activeModal = null,
                            cloakApprovals = state.cloakApprovals.filterNot { it.id == approval.id },
                        )
                    }
                    syncHomeScreenWidget()
                    postSnackbar(if (approved) "Approved on ${approval.deviceName}" else "Rejected on ${approval.deviceName}")
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isSubmittingAction = false) }
                    postSnackbar("Decision failed: ${err.message}")
                }
        }
    }

    fun unpairCloakDesktop() {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token != null) runCatching { container.cloakClient.unpairDevice(device, token) }
            container.secureVaultStore.removeSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            container.preferencesRepository.setPairedCloakDevice(null)
            _uiState.update {
                it.copy(cloakWallets = null, cloakApprovals = emptyList(), incomingCloakTranscripts = emptyList())
            }
            postSnackbar("Unpaired Cloak Desktop")
        }
    }

    fun refreshScreenshotFolders() {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.listScreenshotFolders(device, token) }
                .onSuccess { folders -> _uiState.update { it.copy(screenshotFolders = folders) } }
                .onFailure { postSnackbar("Failed to load screenshot folders: ${it.message}") }
        }
    }

    fun searchScreenshots(query: String, folderId: String?) {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            _uiState.update { it.copy(isSubmittingAction = true) }
            runCatching { container.cloakClient.startScreenshotSearch(device, token, query, folderId) }
                .onSuccess { session -> _uiState.update { it.copy(isSubmittingAction = false, screenshotSearchSession = session) } }
                .onFailure { err ->
                    _uiState.update { it.copy(isSubmittingAction = false) }
                    postSnackbar("Screenshot search failed: ${err.message}")
                }
        }
    }

    fun loadScreenshotPreview(searchId: String, resultId: String) {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.fetchScreenshotResultBytes(device, token, searchId, resultId) }
                .onSuccess { bytes -> _uiState.update { it.copy(screenshotPreviews = it.screenshotPreviews + (resultId to bytes)) } }
                .onFailure { postSnackbar("Preview failed: ${it.message}") }
        }
    }

    fun clearScreenshotSearch(searchId: String) {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.deleteScreenshotSearch(device, token, searchId) }
            _uiState.update { it.copy(screenshotSearchSession = null, screenshotPreviews = emptyMap()) }
        }
    }

    // --- Privacy State Machine, Sampling Controls, Local Model Download & Settings ---

    fun setMasterPrivacyEnabled(enabled: Boolean) {
        val next = _uiState.value.preferences.privacyState.withMasterEnabled(enabled)
        viewModelScope.launch { container.preferencesRepository.setPrivacyState(next) }
    }

    fun setPrivacySubsystem(subsystem: RegentPrivacySubsystem, enabled: Boolean) {
        val next = _uiState.value.preferences.privacyState.withSubsystem(subsystem, enabled)
        viewModelScope.launch { container.preferencesRepository.setPrivacyState(next) }
    }

    fun setPrivacyShieldEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setPrivacyShieldEnabled(enabled) }
    }

    fun setReviewBeforeCloudSend(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setReviewBeforeCloudSend(enabled) }
    }

    fun updateInferenceParameters(params: InferenceParameters) {
        viewModelScope.launch { container.preferencesRepository.setInferenceParameters(params) }
    }

    fun selectSystemPromptPreset(presetId: String) {
        viewModelScope.launch { container.preferencesRepository.setSystemPromptPresetId(presetId) }
    }

    fun setBiometricAppLock(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setBiometricAppLock(enabled) }
    }

    fun setReduceMotionOverride(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setReducedMotionOverride(enabled) }
    }

    fun setActiveRouteAndModel(route: InferenceRoute, modelId: String) {
        viewModelScope.launch { container.preferencesRepository.setActiveRouteAndModel(route, modelId) }
    }

    fun dismissExpressFundingBanner() {
        viewModelScope.launch { container.preferencesRepository.setExpressFundingDismissed(true) }
    }

    fun saveCustomPrivateEntities(entities: List<String>) {
        viewModelScope.launch {
            container.preferencesRepository.setCustomPrivateEntities(entities)
            postSnackbar("Saved ${entities.size} custom shielded term(s)")
        }
    }

    fun saveLocalMemoryDoc(key: String, content: String) {
        viewModelScope.launch {
            val encrypted = container.secureVaultStore.encryptBlob(content, "mem:$key")
            container.database.localMemoryDao().upsert(
                LocalMemoryEntity(key = key, encryptedContent = encrypted, updatedAtEpochMs = System.currentTimeMillis())
            )
            _uiState.update {
                if (key == "USER.md") it.copy(userMdContent = content) else it.copy(memoryMdContent = content)
            }
            postSnackbar("Saved encrypted $key")
        }
    }

    fun saveVeniceApiKey(apiKey: String) {
        viewModelScope.launch {
            container.secureVaultStore.putSecret(SecureVaultStore.KEY_VENICE_API_KEY, apiKey)
            _uiState.update { it.copy(veniceKeySaved = true) }
            postSnackbar("Venice API key sealed in Android Keystore")
            refreshCloudStatus()
        }
    }

    fun saveBoundlessConfig(gatewayUrl: String, apiKey: String) {
        viewModelScope.launch {
            if (gatewayUrl.startsWith("https://", ignoreCase = true)) {
                container.preferencesRepository.setBoundlessGatewayUrl(gatewayUrl)
            }
            if (apiKey.isNotBlank()) {
                container.secureVaultStore.putSecret(SecureVaultStore.KEY_BOUNDLESS_API_KEY, apiKey)
                _uiState.update { it.copy(boundlessKeySaved = true) }
            }
            postSnackbar("Boundless MPP settings saved")
        }
    }

    fun downloadLocalModel(modelId: String) {
        val descriptor = DefaultModels.curatedModels.firstOrNull { it.id == modelId } ?: return
        modelDownloadJob?.cancel()
        modelDownloadJob = viewModelScope.launch {
            try {
                container.onDeviceInferenceEngine.downloadModel(descriptor).collect { progressState ->
                    _uiState.update { s ->
                        s.copy(
                            localModelStates = s.localModelStates.map { if (it.modelId == modelId) progressState else it }
                        )
                    }
                    container.notificationCoordinator.updateModelDownloadProgress(
                        modelId = modelId,
                        progressPercent = (progressState.progress * 100).toInt(),
                        statusText = progressState.statusLabel,
                    )
                }
                postSnackbar("Installed $modelId locally")
            } catch (e: Exception) {
                container.notificationCoordinator.clearModelDownloadProgress()
                refreshLocalModelStates()
                postSnackbar("Download stopped: ${e.message}")
            }
        }
    }

    fun cancelLocalModelDownload() {
        modelDownloadJob?.cancel()
        modelDownloadJob = null
        container.notificationCoordinator.clearModelDownloadProgress()
        refreshLocalModelStates()
    }

    fun deleteLocalModel(modelId: String) {
        container.onDeviceInferenceEngine.deleteInstalledModel(modelId)
        refreshLocalModelStates()
        postSnackbar("Removed local model weights")
    }

    private fun refreshLocalModelStates() {
        _uiState.update {
            it.copy(
                localModelStates = DefaultModels.curatedModels
                    .filter { m -> m.route == InferenceRoute.ON_DEVICE }
                    .map { m -> container.onDeviceInferenceEngine.inspectState(m) }
            )
        }
    }

    fun clearExitDiagnostics() {
        viewModelScope.launch { container.database.exitDiagnosticDao().clearAll() }
    }

    override fun onCleared() {
        modelDownloadJob?.cancel()
        container.onDeviceInferenceEngine.close()
        container.cloakNsdDiscovery.stopDiscovery()
        container.speechController.stop()
    }

    class Factory(private val container: RegentsAppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            RegentsAppViewModel(container) as T
    }
}
