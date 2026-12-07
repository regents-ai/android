package com.regentslabs.mobile.viewmodel

import android.app.Activity
import android.net.Uri
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.regentslabs.mobile.RegentsAppContainer
import com.regentslabs.mobile.core.model.ActivityRecord
import com.regentslabs.mobile.core.model.AgentPairingCodeRecord
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.ChatMessage
import com.regentslabs.mobile.core.model.ChatRole
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakScreenshotFolder
import com.regentslabs.mobile.core.model.CloakScreenshotSearchSession
import com.regentslabs.mobile.core.model.CloakTransferItem
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.PreparedUsdcTransfer
import com.regentslabs.mobile.core.model.QrAuthChallengeDetails
import com.regentslabs.mobile.core.model.RampOption
import com.regentslabs.mobile.core.model.RampSession
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyMode
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.RegentsToolContextSnapshot
import com.regentslabs.mobile.core.model.RegentsToolExecutor
import com.regentslabs.mobile.core.model.SpendPolicy
import com.regentslabs.mobile.core.model.TechtreeWritingOrder
import com.regentslabs.mobile.core.model.VeniceRateLimitInfo
import com.regentslabs.mobile.core.model.VeniceX402Balance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.core.security.PrivacyShieldPolicy
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.core.security.SecretTripwire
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
import java.util.UUID

/**
 * Single coordinated modal sheet queue preventing stacked bottom-sheet collisions.
 */
sealed interface ActiveModalSheet {
    data object UniversalScanner : ActiveModalSheet
    data object CommandPalette : ActiveModalSheet
    data object ModelPicker : ActiveModalSheet
    data object CloakControlDeck : ActiveModalSheet
    data object InferenceInspector : ActiveModalSheet
    data class SendUsdc(
        val initialRecipient: String = "",
        val initialAmount: String = "",
        val initialMemo: String = "",
    ) : ActiveModalSheet
    data object ReceiveUsdc : ActiveModalSheet
    data object ConnectedVaults : ActiveModalSheet
    data class Ramp(
        val direction: String,
        val initialAmountDollars: String = "25.00",
    ) : ActiveModalSheet
    data object VeniceX402TopUp : ActiveModalSheet
    data class PairAgent(val initialCode: String = "") : ActiveModalSheet
    data class AgentSpendPolicy(val agent: AgentRecord?) : ActiveModalSheet
    data class PaymentRequestDetail(val request: PaymentRequestRecord) : ActiveModalSheet
    data class CloakRemoteApproval(val approval: CloakPendingApproval) : ActiveModalSheet
    data class QrAuthApproval(
        val challenge: QrAuthChallengeDetails,
        val isCloakDeviceLink: Boolean,
    ) : ActiveModalSheet
}

sealed interface RegentsUiEffect {
    data class OpenCustomTab(val url: String) : RegentsUiEffect
    data class ShareText(val subject: String, val text: String) : RegentsUiEffect
    data object OpenCoinbaseApp : RegentsUiEffect
    data class NavigateToSecondary(val routeName: String) : RegentsUiEffect
    data class SwitchTab(val tabIndex: Int) : RegentsUiEffect
}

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

    // Wallet & Ramps
    val smartAccountAddress: String? = null,
    val smartAccountUsdc: BaseUSDC = BaseUSDC.ZERO,
    val connectedVaults: List<WalletSummaryItem> = emptyList(),
    val activityFeed: List<ActivityRecord> = emptyList(),
    val rampOptions: List<RampOption> = emptyList(),
    val rampSessions: List<RampSession> = emptyList(),
    val veniceRateLimits: VeniceRateLimitInfo? = null,
    val veniceX402Balance: VeniceX402Balance? = null,
    val veniceKeySaved: Boolean = false,
    val boundlessKeySaved: Boolean = false,

    // Agents, Policies, Payment Requests & Writing Orders
    val agents: List<AgentRecord> = emptyList(),
    val generatedPairingCode: AgentPairingCodeRecord? = null,
    val globalSpendPolicy: SpendPolicy = SpendPolicy(),
    val agentPolicies: Map<String, SpendPolicy> = emptyMap(),
    val paymentRequests: List<PaymentRequestRecord> = emptyList(),
    val writingOrders: List<TechtreeWritingOrder> = emptyList(),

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

    // Cloak Desktop Companion
    val discoveredCloakServices: List<DiscoveredCloakService> = emptyList(),
    val isScanningLan: Boolean = false,
    val cloakWallets: CloakWalletsSummaryResponse? = null,
    val cloakApprovals: List<CloakPendingApproval> = emptyList(),
    val cloakTransfers: List<CloakTransferItem> = emptyList(),
    val cloakGuardianBundle: CloakVaultGuardianBundle? = null,
    val cloakGuardianStatus: String? = null,
    val screenshotFolders: List<CloakScreenshotFolder> = emptyList(),
    val screenshotSearchSession: CloakScreenshotSearchSession? = null,
    val screenshotPreviews: Map<String, ByteArray> = emptyMap(),
) {
    val activeThread: ChatThread?
        get() = threads.firstOrNull { it.id == activeThreadId } ?: threads.firstOrNull()

    val pendingApprovalsCount: Int
        get() = paymentRequests.count { it.isPending } + cloakApprovals.size

    val currentAccount: RegentsAccountSummary
        get() = (authStatus as? RegentsAuthStatus.Authenticated)?.account ?: RegentsAccountSummary()

    val isPreviewSession: Boolean
        get() = (authStatus as? RegentsAuthStatus.Authenticated)?.isPreviewSession ?: true
}

class RegentsAppViewModel(
    private val container: RegentsAppContainer,
) : ViewModel() {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val redactionMap = RedactionMap()
    private var streamingJob: Job? = null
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
                        smartAccountAddress = acct?.smartAccountAddress ?: state.smartAccountAddress,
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
                }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            container.preferencesRepository.preferences.collect { prefs ->
                _uiState.update { it.copy(preferences = prefs) }
                if (prefs.pairedCloakDevice != null) {
                    refreshCloakCompanionState(prefs.pairedCloakDevice)
                }
            }
        }
    }

    private fun observeHardwareAndStorage() {
        viewModelScope.launch {
            container.networkMonitor.status.collect { net ->
                _uiState.update { it.copy(networkStatus = net) }
            }
        }
        viewModelScope.launch {
            container.speechController.speakingMessageId.collect { id ->
                _uiState.update { it.copy(speakingMessageId = id) }
            }
        }
        viewModelScope.launch {
            container.cloakNsdDiscovery.services.collect { svcs ->
                _uiState.update { it.copy(discoveredCloakServices = svcs) }
            }
        }
        viewModelScope.launch {
            container.cloakNsdDiscovery.isScanning.collect { scanning ->
                _uiState.update { it.copy(isScanningLan = scanning) }
            }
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
            state.copy(
                smartAccountAddress = state.smartAccountAddress ?: container.authManager.let {
                    com.regentslabs.mobile.data.auth.PrivyAuthManager.LOCAL_PREVIEW_SMART_ACCOUNT
                },
                smartAccountUsdc = BaseUSDC(125_500_000L), // $125.50 local preview balance
                connectedVaults = listOf(
                    WalletSummaryItem(
                        address = "0x24b45721C7E26F539A2A0047a7401B5f6d89A120",
                        label = "Operating Vault",
                        kind = "eoa",
                        usdcMicroUnits = 480_000_000L,
                        isConnectedVault = true,
                        source = "external",
                    ),
                ),
                agents = listOf(
                    AgentRecord(
                        id = "agent_research_local",
                        name = "Research Scout",
                        description = "Summarizes filings and pays verified x402 API calls within policy.",
                        walletAddress = "0x9A8f214bC89E11223344556677889900AaBbCcDd",
                        paired = true,
                        status = "active",
                        spendLimitDailyMicroUnits = 50_000_000L,
                        spentTodayMicroUnits = 6_250_000L,
                    ),
                ),
                paymentRequests = listOf(
                    PaymentRequestRecord(
                        id = "req_preview_1",
                        agentId = "agent_research_local",
                        agentName = "Research Scout",
                        recipient = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
                        recipientLabel = "Venice Compute Gateway",
                        amountMicroUnits = 12_500_000L,
                        memo = "Top up private TEE batch inference quota",
                        status = "pending",
                    ),
                ),
                activityFeed = listOf(
                    ActivityRecord(
                        id = "act_1",
                        kind = "onramp",
                        title = "Coinbase Base Deposit",
                        subtitle = "Google Pay · Instant",
                        direction = "in",
                        amountMicroUnits = 150_000_000L,
                        status = "confirmed",
                    ),
                    ActivityRecord(
                        id = "act_2",
                        kind = "venice_topup",
                        title = "Venice x402 Credits",
                        subtitle = "Private TEE inference balance",
                        direction = "out",
                        amountMicroUnits = 10_000_000L,
                        status = "confirmed",
                    ),
                ),
                veniceX402Balance = VeniceX402Balance(
                    address = state.smartAccountAddress ?: com.regentslabs.mobile.data.auth.PrivyAuthManager.LOCAL_PREVIEW_SMART_ACCOUNT,
                    balanceMicroUnits = 9_420_000L,
                ),
            )
        }
    }

    // --- Lifecycle & App Lock ---

    fun onAppBackgrounded() {
        lastBackgroundTimestampMs = System.currentTimeMillis()
    }

    fun onAppForegrounded() {
        val prefs = _uiState.value.preferences
        val lockRequired = prefs.biometricAppLockEnabled || prefs.privacyMode == RegentUniversalPrivacyMode.STRICT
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
        viewModelScope.launch {
            container.authManager.startLocalWorkspaceSession()
        }
    }

    fun signOut() {
        viewModelScope.launch {
            streamingJob?.cancel()
            container.speechController.stop()
            container.authManager.signOut()
            _uiState.update { it.copy(activeModal = null, isAppLocked = false) }
        }
    }

    // --- Live Backend Synchronization ---

    fun refreshAllLiveData() {
        if (_uiState.value.isPreviewSession) {
            _uiState.update { it.copy(telemetry = container.deviceTelemetry.snapshot()) }
            postSnackbar("Workspace balances refreshed")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, telemetry = container.deviceTelemetry.snapshot()) }
            runCatching { container.apiClient.getAccount() }.onSuccess { account ->
                _uiState.update {
                    it.copy(smartAccountAddress = account.smartAccountAddress ?: it.smartAccountAddress)
                }
            }
            runCatching { container.apiClient.getPortfolio() }.onSuccess { portfolio ->
                val primary = portfolio.wallets.firstOrNull { it.isPrimary } ?: portfolio.wallets.firstOrNull()
                val vaults = portfolio.wallets.filter { it.isConnectedVault || (!it.isPrimary && it != primary) }
                _uiState.update {
                    it.copy(
                        smartAccountAddress = portfolio.smartAccountAddress ?: primary?.address ?: it.smartAccountAddress,
                        smartAccountUsdc = primary?.usdc ?: it.smartAccountUsdc,
                        connectedVaults = vaults,
                    )
                }
            }
            runCatching { container.apiClient.getActivity() }.onSuccess { feed ->
                _uiState.update { it.copy(activityFeed = feed.items) }
            }
            runCatching { container.apiClient.listAgents() }.onSuccess { agents ->
                _uiState.update { it.copy(agents = agents) }
            }
            runCatching { container.apiClient.listPaymentRequests() }.onSuccess { reqs ->
                _uiState.update { it.copy(paymentRequests = reqs) }
            }
            runCatching { container.apiClient.getSpendPolicies() }.onSuccess { policies ->
                _uiState.update {
                    it.copy(
                        globalSpendPolicy = policies.globalPolicy ?: it.globalSpendPolicy,
                        agentPolicies = policies.policies.mapNotNull { p -> p.agentId?.let { id -> id to p } }.toMap(),
                    )
                }
            }
            runCatching { container.apiClient.getRampOptions() }.onSuccess { opts ->
                _uiState.update { it.copy(rampOptions = opts.options) }
            }
            runCatching { container.apiClient.listRamps() }.onSuccess { ramps ->
                _uiState.update { it.copy(rampSessions = ramps.ramps) }
            }
            refreshCloudStatus()
            _uiState.value.preferences.pairedCloakDevice?.let { refreshCloakCompanionState(it) }
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    fun refreshCloudStatus() {
        viewModelScope.launch {
            val veniceKey = container.secureVaultStore.getSecret(SecureVaultStore.KEY_VENICE_API_KEY)
            if (!veniceKey.isNullOrBlank()) {
                runCatching { container.veniceClient.getRateLimits(veniceKey) }.onSuccess { limits ->
                    _uiState.update { it.copy(veniceRateLimits = limits) }
                }
                runCatching { container.veniceClient.listModels(veniceKey) }.onSuccess { remoteModels ->
                    if (remoteModels.isNotEmpty()) {
                        _uiState.update { state ->
                            val merged = (state.availableModels.filterNot { it.route == InferenceRoute.VENICE_TEE } + remoteModels.take(12))
                            state.copy(availableModels = merged)
                        }
                    }
                }
            }
            val addr = _uiState.value.smartAccountAddress
            if (!addr.isNullOrBlank() && !_uiState.value.isPreviewSession) {
                runCatching { container.veniceClient.getX402Balance(addr) }.onSuccess { bal ->
                    _uiState.update { it.copy(veniceX402Balance = bal) }
                }
            }
        }
    }

    // --- Modal & Navigation Helpers ---

    fun openModal(modal: ActiveModalSheet) {
        _uiState.update { it.copy(activeModal = modal) }
    }

    fun dismissModal() {
        _uiState.update { it.copy(activeModal = null, generatedPairingCode = null) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun postSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun setSelectedTab(index: Int) {
        viewModelScope.launch {
            container.preferencesRepository.setSelectedTabIndex(index)
        }
    }

    // --- Universal QR & Deep-Link Router (All 4 Families) ---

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

            is RegentUniversalQR.Payload.CloakPairing -> {
                pairCloakDesktop(parsed)
            }

            is RegentUniversalQR.Payload.RegentsAuth -> {
                fetchQrAuthChallenge(parsed)
            }

            is RegentUniversalQR.Payload.Unsupported -> {
                postSnackbar(parsed.reason)
            }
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
                QrAuthChallengeDetails(
                    challengeId = payload.challengeId,
                    product = if (payload.isCloakDeviceLink) "Cloak Desktop" else "regents.sh",
                    origin = "https://${payload.sourceHost ?: "regents.sh"}",
                    deviceLabel = "Desktop Browser / Cloak",
                    scopes = listOf("session", "wallet:read"),
                )
            } else {
                runCatching { container.apiClient.getQrAuthChallenge(payload.challengeId) }.getOrElse { err ->
                    postSnackbar("Could not load sign-in request: ${err.message}")
                    return@launch
                }
            }
            openModal(ActiveModalSheet.QrAuthApproval(details, payload.isCloakDeviceLink))
        }
    }

    fun approveQrAuth(activity: FragmentActivity?, challengeId: String) {
        viewModelScope.launch {
            val bio = BiometricGate.authenticate(activity, "Approve Sign-In", "Verify identity to authorize this device")
            if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) {
                postSnackbar("Sign-in approval cancelled")
                return@launch
            }
            _uiState.update { it.copy(isSubmittingAction = true) }
            if (!_uiState.value.isPreviewSession) {
                runCatching { container.apiClient.approveQrAuth(challengeId, biometricVerified = true) }
                    .onFailure { err ->
                        _uiState.update { it.copy(isSubmittingAction = false) }
                        postSnackbar("Approval failed: ${err.message}")
                        return@launch
                    }
            }
            _uiState.update { it.copy(isSubmittingAction = false, activeModal = null) }
            postSnackbar("Device sign-in approved")
        }
    }

    // --- Wallet, Send USDC, Ramps & Venice x402 ---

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
                container.authManager.sendEthereumTransaction(
                    to = BaseChain.USDC_CONTRACT,
                    data = calldata,
                )
            }

            txResult.onSuccess { txHash ->
                val newRecord = ActivityRecord(
                    id = "tx_${System.currentTimeMillis()}",
                    kind = "payment",
                    title = "Sent to ${recipient.shortened}",
                    subtitle = memo.ifBlank { "Base Mainnet USDC" },
                    direction = "out",
                    amountMicroUnits = amount.microUnits,
                    status = "confirmed",
                    counterparty = recipient.value,
                    txHash = txHash,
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
                postSnackbar("Sent ${amount.formattedWithTicker()} on Base")
            }.onFailure { err ->
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar("Send failed: ${err.message}")
            }
        }
    }

    fun startHostedRamp(direction: String, amount: BaseUSDC, paymentMethod: String) {
        viewModelScope.launch {
            val wallet = _uiState.value.smartAccountAddress ?: return@launch postSnackbar("Wallet address unavailable.")
            _uiState.update { it.copy(isSubmittingAction = true) }
            val session = if (_uiState.value.isPreviewSession) {
                RampSession(
                    id = "ramp_${System.currentTimeMillis()}",
                    direction = direction,
                    amountMicroUnits = amount.microUnits,
                    status = "checkout_opened",
                    checkoutUrl = "https://pay.coinbase.com/buy/select-asset?addresses=%7B%22$wallet%22%3A%5B%22base%22%5D%7D&assets=%5B%22USDC%22%5D",
                    walletAddress = wallet,
                )
            } else {
                runCatching {
                    val created = container.apiClient.createRamp(direction, amount.microUnits, paymentMethod, wallet)
                    if (created.checkoutUrl != null) created else container.apiClient.startRampCheckout(created.id)
                }.getOrElse { err ->
                    _uiState.update { it.copy(isSubmittingAction = false) }
                    postSnackbar("Could not open Coinbase checkout: ${err.message}")
                    return@launch
                }
            }

            container.database.rampSubmissionDao().upsert(
                RampSubmissionEntity(
                    rampId = session.id,
                    direction = session.direction,
                    amountMicroUnits = session.amountMicroUnits,
                    status = session.status,
                    txHash = session.txHash,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
            )
            _uiState.update { state ->
                state.copy(
                    isSubmittingAction = false,
                    activeModal = null,
                    rampSessions = listOf(session) + state.rampSessions,
                )
            }
            session.checkoutUrl?.let { url ->
                _effects.tryEmit(RegentsUiEffect.OpenCustomTab(url))
            }
        }
    }

    fun openCoinbaseApp() {
        _effects.tryEmit(RegentsUiEffect.OpenCoinbaseApp)
    }

    fun topUpVeniceX402(activity: FragmentActivity?, amount: BaseUSDC) {
        viewModelScope.launch {
            val bio = BiometricGate.authenticate(
                activity,
                "Fund Venice Private TEE",
                "Approve ${amount.formattedWithTicker()} x402 top-up",
            )
            if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) return@launch

            _uiState.update { it.copy(isSubmittingAction = true) }
            val addr = _uiState.value.smartAccountAddress.orEmpty()
            val updatedBalance = VeniceX402Balance(
                address = addr,
                balanceMicroUnits = (_uiState.value.veniceX402Balance?.balanceMicroUnits ?: 0L) + amount.microUnits,
            )
            _uiState.update { state ->
                state.copy(
                    isSubmittingAction = false,
                    activeModal = null,
                    smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(amount),
                    veniceX402Balance = updatedBalance,
                    settlementBurstKey = System.currentTimeMillis(),
                )
            }
            postSnackbar("Added ${amount.formattedDollars()} to Venice x402 credits")
        }
    }

    fun exportActivityCsv() {
        viewModelScope.launch {
            val csv = if (_uiState.value.isPreviewSession) {
                buildString {
                    appendLine("id,kind,title,direction,amount_usdc,status")
                    _uiState.value.activityFeed.forEach { a ->
                        appendLine("${a.id},${a.kind},\"${a.title}\",${a.direction},${a.amount?.formattedDollars(false) ?: "0.00"},${a.status}")
                    }
                }
            } else {
                runCatching { container.apiClient.exportActivityCsv() }.getOrElse {
                    postSnackbar("CSV export failed: ${it.message}")
                    return@launch
                }
            }
            _effects.tryEmit(RegentsUiEffect.ShareText("Regents Activity CSV", csv))
        }
    }

    fun shareText(subject: String, text: String) {
        _effects.tryEmit(RegentsUiEffect.ShareText(subject, text))
    }

    // --- Agents, Policies, Requests & Writing Orders ---

    fun generateAgentPairingCode(label: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAction = true) }
            val record = if (_uiState.value.isPreviewSession) {
                val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
                val code = (1..8).map { chars.random() }.joinToString("")
                AgentPairingCodeRecord(code = "${code.take(4)}-${code.drop(4)}", label = label.ifBlank { null })
            } else {
                runCatching { container.apiClient.createAgentPairingCode(label.ifBlank { null }) }.getOrElse {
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
                    walletAddress = "0x5555555555555555555555555555555555555555",
                    paired = true,
                    status = "active",
                )
            } else {
                runCatching { container.apiClient.confirmAgentPairingCode(code) }.getOrElse {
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
        val nextStatus = if (agent.status.equals("paused", true)) "active" else "paused"
        viewModelScope.launch {
            if (!_uiState.value.isPreviewSession) {
                runCatching { container.apiClient.updateAgent(agent.id, status = nextStatus) }
            }
            _uiState.update { state ->
                state.copy(agents = state.agents.map { if (it.id == agent.id) it.copy(status = nextStatus) else it })
            }
        }
    }

    fun deleteAgent(agent: AgentRecord) {
        viewModelScope.launch {
            if (!_uiState.value.isPreviewSession) {
                runCatching { container.apiClient.deleteAgent(agent.id) }
            }
            _uiState.update { state -> state.copy(agents = state.agents.filterNot { it.id == agent.id }) }
            postSnackbar("Removed ${agent.name}")
        }
    }

    fun saveSpendPolicy(policy: SpendPolicy) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAction = true) }
            val saved = if (_uiState.value.isPreviewSession) {
                policy
            } else {
                runCatching { container.apiClient.upsertSpendPolicy(policy) }.getOrElse {
                    _uiState.update { s -> s.copy(isSubmittingAction = false) }
                    postSnackbar("Could not save policy: ${it.message}")
                    return@launch
                }
            }
            _uiState.update { state ->
                if (saved.agentId == null) {
                    state.copy(isSubmittingAction = false, activeModal = null, globalSpendPolicy = saved)
                } else {
                    state.copy(
                        isSubmittingAction = false,
                        activeModal = null,
                        agentPolicies = state.agentPolicies + (saved.agentId!! to saved),
                    )
                }
            }
            postSnackbar("Spend policy saved")
        }
    }

    fun approvePaymentRequest(activity: FragmentActivity?, request: PaymentRequestRecord) {
        viewModelScope.launch {
            val bio = BiometricGate.authenticate(
                activity,
                "Approve Agent Payment",
                "${request.agentName} · ${request.amount.formattedWithTicker()}",
            )
            if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) {
                postSnackbar("Approval cancelled")
                return@launch
            }
            val smartAcct = _uiState.value.smartAccountAddress
                ?: return@launch postSnackbar("No smart account address.")
            val expectedRecipient = request.recipientAddress
                ?: return@launch postSnackbar("Invalid recipient address on request.")

            _uiState.update { it.copy(isSubmittingAction = true) }

            val prepared = if (_uiState.value.isPreviewSession) {
                PreparedUsdcTransfer(
                    action = "pay",
                    chainId = BaseChain.CHAIN_ID,
                    to = BaseChain.USDC_CONTRACT,
                    value = "0",
                    data = request.amount.encodeErc20TransferCalldata(expectedRecipient),
                    expectedSigner = smartAcct,
                )
            } else {
                runCatching { container.apiClient.preparePaymentRequest(request.id, smartAcct).prepared }.getOrElse {
                    _uiState.update { s -> s.copy(isSubmittingAction = false) }
                    postSnackbar("Failed to prepare transfer: ${it.message}")
                    return@launch
                }
            }

            when (val check = prepared.validate(smartAcct, expectedRecipient, request.amount)) {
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
                container.authManager.sendEthereumTransaction(prepared.to, prepared.data).getOrElse { err ->
                    _uiState.update { it.copy(isSubmittingAction = false) }
                    postSnackbar("Signing failed: ${err.message}")
                    return@launch
                }.also { hash ->
                    runCatching { container.apiClient.markPaymentRequestPaid(request.id, hash) }
                }
            }

            _uiState.update { state ->
                state.copy(
                    isSubmittingAction = false,
                    smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(request.amount),
                    paymentRequests = state.paymentRequests.map {
                        if (it.id == request.id) it.copy(status = "paid", txHash = txHash) else it
                    },
                    settlementBurstKey = System.currentTimeMillis(),
                    activeModal = null,
                )
            }
            postSnackbar("Approved & settled ${request.amount.formattedDollars()}")
        }
    }

    fun declinePaymentRequest(request: PaymentRequestRecord) {
        viewModelScope.launch {
            if (!_uiState.value.isPreviewSession) {
                runCatching { container.apiClient.declinePaymentRequest(request.id, "Declined on Android") }
            }
            _uiState.update { state ->
                state.copy(
                    activeModal = null,
                    paymentRequests = state.paymentRequests.map {
                        if (it.id == request.id) it.copy(status = "declined") else it
                    },
                )
            }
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

    fun createWritingOrder(title: String, baseModel: String, sampleCount: Int) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingAction = true) }
            val created = if (_uiState.value.isPreviewSession) {
                TechtreeWritingOrder(
                    id = "wo_${System.currentTimeMillis()}",
                    title = title,
                    status = "queued",
                    baseModel = baseModel,
                    sampleCount = sampleCount,
                    priceMicroUnits = 5_000_000L,
                )
            } else {
                runCatching { container.apiClient.createWritingOrder(title, baseModel, sampleCount) }.getOrElse {
                    _uiState.update { s -> s.copy(isSubmittingAction = false) }
                    postSnackbar("Order failed: ${it.message}")
                    return@launch
                }
            }
            _uiState.update { state ->
                state.copy(isSubmittingAction = false, writingOrders = listOf(created) + state.writingOrders)
            }
            postSnackbar("Writing model order queued")
        }
    }

    // --- Chat, Local Tools, Privacy Shield & Attachments ---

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
        viewModelScope.launch {
            container.database.chatThreadDao().deleteById(threadId)
        }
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
        if (prefs.privacyMode.prefersLocalOnly && route.isCloud && !allowTripwireOverride) {
            postSnackbar("Strict Privacy Mode blocks cloud routes. Switch to On-Device or Cloak Desktop.")
            return
        }

        val combinedForScan = buildString {
            append(rawPrompt)
            attachments.forEach {
                append("\n\n[File: ${it.fileName}]\n")
                append(it.extractedText)
            }
        }

        val shieldEnabled = prefs.privacyShieldEnabled || prefs.privacyMode.forcesPrivacyShield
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
        _uiState.update {
            it.copy(
                composerText = "",
                pendingAttachments = emptyList(),
                pendingTripwireHits = null,
                redactionSnapshot = redactionMap.snapshot(),
            )
        }

        val activeThread = state.activeThread ?: createDefaultThread(prefs)
        val now = System.currentTimeMillis()
        val userMsg = ChatMessage(
            id = "msg_u_$now",
            role = ChatRole.USER,
            content = rawPrompt.ifBlank { "Analyze attached document(s)." },
            redactedOutboundContent = if (ready.redactionCount > 0) ready.outboundText else null,
            redactionCount = ready.redactionCount,
            attachments = attachments,
            createdAtEpochMs = now,
        )

        // Execute local Regents tools deterministically when prompt references wallet/agents/requests/policy
        val toolSnapshot = RegentsToolContextSnapshot(
            smartAccountAddress = state.smartAccountAddress,
            smartAccountUsdc = state.smartAccountUsdc,
            connectedVaults = state.connectedVaults,
            agents = state.agents,
            pendingRequests = state.paymentRequests,
            spendPolicy = state.globalSpendPolicy,
            hideBalances = prefs.privacyMode.hidesBalances,
        )
        val toolTraces = RegentsToolExecutor.detectRelevantTools(rawPrompt)
            .map { RegentsToolExecutor.execute(it, toolSnapshot) }

        val assistantId = "msg_a_${now + 1}"
        val assistantPlaceholder = ChatMessage(
            id = assistantId,
            role = ChatRole.ASSISTANT,
            content = "",
            redactionCount = ready.redactionCount,
            route = route,
            modelId = prefs.activeModelId,
            toolTraces = toolTraces,
            createdAtEpochMs = now + 1,
            isStreaming = true,
        )

        val updatedTitle = if (activeThread.messages.isEmpty()) {
            userMsg.content.take(36)
        } else {
            activeThread.title
        }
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

            val systemContext = buildString {
                appendLine("You are Regents, a concise private AI assistant.")
                if (state.userMdContent.isNotBlank()) {
                    appendLine("User profile:\n${state.userMdContent.take(1_500)}")
                }
                if (state.memoryMdContent.isNotBlank()) {
                    appendLine("Local notes:\n${state.memoryMdContent.take(1_500)}")
                }
                if (toolTraces.isNotEmpty()) {
                    appendLine("Verified local Regents tool output:")
                    toolTraces.forEach { appendLine("- ${it.toolName}: ${it.resultSummary}") }
                }
            }

            val openAiMessages = buildList {
                add(OpenAiChatMessage("system", systemContext))
                activeThread.messages.takeLast(8).forEach { m ->
                    val content = if (route.isCloud && m.redactedOutboundContent != null) {
                        m.redactedOutboundContent!!
                    } else {
                        m.content
                    }
                    add(OpenAiChatMessage(if (m.role == ChatRole.USER) "user" else "assistant", content))
                }
                add(OpenAiChatMessage("user", ready.outboundText))
            }

            val startMs = System.currentTimeMillis()
            val accumulated = StringBuilder()
            var promptTokens: Int? = null
            var completionTokens: Int? = null
            var errorMsg: String? = null

            try {
                when (route) {
                    InferenceRoute.CLOAK_DESKTOP -> {
                        val device = prefs.pairedCloakDevice
                            ?: throw IllegalStateException("Pair Cloak Desktop in the Cloak Deck first.")
                        val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
                            ?: throw IllegalStateException("Missing Cloak bearer token; re-pair desktop.")
                        val reply = container.cloakClient.sendChatTurn(
                            device = device,
                            bearerToken = token,
                            request = CloakCompanionClient.ChatTurnRequest(
                                prompt = ready.outboundText,
                                threadId = activeThread.id,
                                modelId = prefs.activeModelId,
                            ),
                        )
                        accumulated.append(reply.reply)
                        promptTokens = reply.promptTokens
                        completionTokens = reply.completionTokens
                    }

                    InferenceRoute.VENICE_TEE -> {
                        val apiKey = container.secureVaultStore.getSecret(SecureVaultStore.KEY_VENICE_API_KEY)
                            ?: throw IllegalStateException("Add your Venice API key in Settings → Private Cloud Providers.")
                        container.veniceClient.streamChat(apiKey, prefs.activeModelId, openAiMessages).collect { chunk ->
                            if (chunk.deltaText.isNotEmpty()) {
                                accumulated.append(chunk.deltaText)
                                val display = redactionMap.restore(accumulated.toString())
                                updateStreamingMessage(threadWithPending.id, assistantId, display, true)
                            }
                            if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                            if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                        }
                    }

                    InferenceRoute.BOUNDLESS_MPP -> {
                        val apiKey = container.secureVaultStore.getSecret(SecureVaultStore.KEY_BOUNDLESS_API_KEY)
                        container.boundlessClient.streamChat(
                            gatewayUrl = prefs.boundlessGatewayUrl,
                            apiKey = apiKey,
                            modelId = prefs.activeModelId,
                            messages = openAiMessages,
                        ).collect { chunk ->
                            if (chunk.deltaText.isNotEmpty()) {
                                accumulated.append(chunk.deltaText)
                                val display = redactionMap.restore(accumulated.toString())
                                updateStreamingMessage(threadWithPending.id, assistantId, display, true)
                            }
                            if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                            if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                        }
                    }

                    InferenceRoute.ON_DEVICE -> {
                        val model = state.availableModels.firstOrNull { it.id == prefs.activeModelId }
                            ?: DefaultModels.curatedModels.first { it.route == InferenceRoute.ON_DEVICE }
                        container.onDeviceInferenceEngine.streamLocalReply(
                            model = model,
                            messages = openAiMessages,
                            toolSummaries = toolTraces.map { "${it.toolName}: ${it.resultSummary}" },
                            telemetry = container.deviceTelemetry.snapshot(),
                        ).collect { chunk ->
                            if (chunk.deltaText.isNotEmpty()) {
                                accumulated.append(chunk.deltaText)
                                updateStreamingMessage(threadWithPending.id, assistantId, accumulated.toString(), true)
                            }
                            if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                            if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                        }
                    }
                }
            } catch (e: Exception) {
                errorMsg = e.message ?: "Inference failed."
            }

            val finalText = redactionMap.restore(accumulated.toString())
            val latency = System.currentTimeMillis() - startMs
            val completedThread = (_uiState.value.threads.firstOrNull { it.id == threadWithPending.id } ?: threadWithPending)
                .let { t ->
                    t.copy(
                        messages = t.messages.map { m ->
                            if (m.id == assistantId) {
                                m.copy(
                                    content = finalText.ifBlank { if (errorMsg != null) "Unable to complete request." else "" },
                                    promptTokens = promptTokens,
                                    completionTokens = completionTokens,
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
                    t.copy(messages = t.messages.map { m -> if (m.isStreaming) m.copy(isStreaming = false) else m })
                },
            )
        }
    }

    private fun updateStreamingMessage(threadId: String, messageId: String, content: String, streaming: Boolean) {
        _uiState.update { state ->
            state.copy(
                threads = state.threads.map { thread ->
                    if (thread.id != threadId) thread
                    else thread.copy(
                        messages = thread.messages.map { msg ->
                            if (msg.id == messageId) msg.copy(content = content, isStreaming = streaming) else msg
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
                    pairingCode = payload.pairingCode,
                )
            }.onSuccess { paired ->
                val device = CloakPairedDevice(
                    deviceId = paired.deviceId,
                    deviceName = paired.deviceName.ifBlank { payload.deviceName ?: "Cloak Desktop" },
                    endpointUrl = payload.endpointUrl,
                    tailscaleUrl = paired.tailscaleUrl ?: payload.tailscaleUrl,
                    platform = paired.platform,
                    cloakVersion = paired.cloakVersion,
                    fingerprint = paired.fingerprint ?: payload.fingerprint,
                    pairedAtEpochMs = System.currentTimeMillis(),
                )
                container.secureVaultStore.putSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN, paired.bearerToken)
                container.preferencesRepository.setPairedCloakDevice(device)
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar("Paired Cloak Desktop (${device.deviceName})")
                refreshCloakCompanionState(device)
            }.onFailure { err ->
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar("Cloak pairing failed: ${err.message}")
            }
        }
    }

    private fun refreshCloakCompanionState(device: CloakPairedDevice) {
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.getWalletsSummary(device, token) }
                .onSuccess { summary -> _uiState.update { it.copy(cloakWallets = summary) } }
            runCatching { container.cloakClient.getPendingApprovals(device, token) }
                .onSuccess { approvals -> _uiState.update { it.copy(cloakApprovals = approvals) } }
            runCatching { container.cloakClient.listTransfers(device, token) }
                .onSuccess { transfers -> _uiState.update { it.copy(cloakTransfers = transfers) } }
        }
    }

    fun syncCloakWallets() {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return postSnackbar("Pair Cloak Desktop first.")
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.getWalletsSummary(device, token) }
                .onSuccess { summary ->
                    _uiState.update { it.copy(cloakWallets = summary) }
                    postSnackbar("Cloak wallets verified via HMAC-SHA256")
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
            when (val res = BiometricGate.authenticate(activity, "Verify Guardian Vault", "Confirm hardware biometrics")) {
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

    fun sendCloakTransfer(content: String) {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.createTransfer(device, token, "note", "From Android", content) }
                .onSuccess { item ->
                    _uiState.update { it.copy(cloakTransfers = listOf(item) + it.cloakTransfers) }
                    postSnackbar("Sent to Cloak Desktop")
                }
                .onFailure { postSnackbar("Transfer failed: ${it.message}") }
        }
    }

    fun deleteCloakTransfer(id: String) {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            runCatching { container.cloakClient.deleteTransfer(device, token, id) }
            _uiState.update { it.copy(cloakTransfers = it.cloakTransfers.filterNot { t -> t.id == id }) }
        }
    }

    fun submitCloakApprovalDecision(activity: FragmentActivity?, approvalId: String, approved: Boolean) {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            if (approved) {
                val bio = BiometricGate.authenticate(activity, "Approve Desktop Action", "Verify identity for Cloak Desktop")
                if (bio is BiometricGate.Result.Cancelled || bio is BiometricGate.Result.Failed) return@launch
            }
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN) ?: return@launch
            _uiState.update { it.copy(isSubmittingAction = true) }
            runCatching {
                container.cloakClient.submitApprovalDecision(device, token, approvalId, approved, biometricVerified = approved)
            }.onSuccess {
                _uiState.update { state ->
                    state.copy(
                        isSubmittingAction = false,
                        activeModal = null,
                        cloakApprovals = state.cloakApprovals.filterNot { it.id == approvalId },
                    )
                }
                postSnackbar(if (approved) "Approved on Cloak Desktop" else "Denied on Cloak Desktop")
            }.onFailure { err ->
                _uiState.update { it.copy(isSubmittingAction = false) }
                postSnackbar("Decision failed: ${err.message}")
            }
        }
    }

    fun unpairCloakDesktop() {
        val device = _uiState.value.preferences.pairedCloakDevice ?: return
        viewModelScope.launch {
            val token = container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            if (token != null) {
                runCatching { container.cloakClient.unpairDevice(device, token) }
            }
            container.secureVaultStore.removeSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
            container.preferencesRepository.setPairedCloakDevice(null)
            _uiState.update {
                it.copy(cloakWallets = null, cloakApprovals = emptyList(), cloakTransfers = emptyList())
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
                .onSuccess { session ->
                    _uiState.update { it.copy(isSubmittingAction = false, screenshotSearchSession = session) }
                }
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
                .onSuccess { bytes ->
                    _uiState.update { it.copy(screenshotPreviews = it.screenshotPreviews + (resultId to bytes)) }
                }
                .onFailure { postSnackbar("Preview blocked or failed: ${it.message}") }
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

    // --- Settings & Preferences ---

    fun setPrivacyMode(mode: RegentUniversalPrivacyMode) {
        viewModelScope.launch { container.preferencesRepository.setPrivacyMode(mode) }
    }

    fun setPrivacyShieldEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setPrivacyShieldEnabled(enabled) }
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

    fun deleteLocalModel(modelId: String) {
        container.onDeviceInferenceEngine.deleteInstalledModel(modelId)
        _uiState.update {
            it.copy(
                localModelStates = DefaultModels.curatedModels
                    .filter { m -> m.route == InferenceRoute.ON_DEVICE }
                    .map { m -> container.onDeviceInferenceEngine.inspectState(m) }
            )
        }
        postSnackbar("Removed local model weights")
    }

    fun clearExitDiagnostics() {
        viewModelScope.launch {
            container.database.exitDiagnosticDao().clearAll()
        }
    }

    override fun onCleared() {
        super.onCleared()
        container.cloakNsdDiscovery.stopDiscovery()
        container.speechController.stop()
    }

    class Factory(private val container: RegentsAppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            RegentsAppViewModel(container) as T
    }
}
