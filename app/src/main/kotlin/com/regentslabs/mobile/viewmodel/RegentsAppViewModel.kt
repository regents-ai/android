package com.regentslabs.mobile.viewmodel

import android.app.Activity
import android.net.Uri
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.regentslabs.mobile.BuildConfig
import com.regentslabs.mobile.RegentsAppContainer
import com.regentslabs.mobile.debug.DebugUiStressFixtures
import com.regentslabs.mobile.debug.DebugUiStressPreset
import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRefillTarget
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.DownloadNetworkPolicy
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RampTransaction
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.TechtreeUpliftOrder
import com.regentslabs.mobile.core.network.FeedbackSubmissionReceipt
import com.regentslabs.mobile.core.network.FeedbackSubmissionRequest
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.data.auth.RegentsAuthStatus
import com.regentslabs.mobile.data.network.DiscoveredCloakService
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.stores.AgentsStore
import com.regentslabs.mobile.viewmodel.stores.ChatStore
import com.regentslabs.mobile.viewmodel.stores.CloakCompanionStore
import com.regentslabs.mobile.viewmodel.stores.NavigationRouterStore
import com.regentslabs.mobile.viewmodel.stores.RegentsStoreHost
import com.regentslabs.mobile.viewmodel.stores.WalletStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Thin Regents Mobile 3.0 coordinator ViewModel mirroring iOS `AppModel.swift`:
 * delegates all domain state and actions to 5 focused stores (`NavigationRouterStore`,
 * `WalletStore`, `ChatStore`, `AgentsStore`, `CloakCompanionStore`).
 */
class RegentsAppViewModel(
    private val container: RegentsAppContainer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        RegentsUiState(
            privyConfigured = container.authManager.isPrivyConfigured,
            telemetry = container.deviceTelemetry.snapshot(),
            networkStatus = container.networkMonitor.status.value,
        )
    )
    private val _debugStressPreset = MutableStateFlow(
        if (BuildConfig.DEBUG) DebugUiStressFixtures.loadPersistedPreset(container.application) else DebugUiStressPreset.DEMO
    )
    val debugStressPreset: StateFlow<DebugUiStressPreset> = _debugStressPreset.asStateFlow()

    val uiState: StateFlow<RegentsUiState> = if (BuildConfig.DEBUG) {
        combine(_uiState, _debugStressPreset) { state, preset ->
            DebugUiStressFixtures.apply(state, preset)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = DebugUiStressFixtures.apply(_uiState.value, _debugStressPreset.value),
        )
    } else {
        _uiState.asStateFlow()
    }

    fun setDebugStressPreset(preset: DebugUiStressPreset) {
        if (!BuildConfig.DEBUG) return
        _debugStressPreset.value = preset
        DebugUiStressFixtures.persistPreset(container.application, preset)
    }

    // S2: Buffered Channel preserves cold-start deep-link navigation effects emitted before Compose subscribes.
    // A channel hands each effect to exactly one collector, so `RegentsRootApp` must stay its only collector.
    private val _effects = Channel<RegentsUiEffect>(Channel.BUFFERED)
    val effects: Flow<RegentsUiEffect> = _effects.receiveAsFlow()

    private val host = RegentsStoreHost(
        container = container,
        scope = viewModelScope,
        uiState = _uiState,
        effectsChannel = _effects,
    )

    val chatStore: ChatStore = ChatStore(host)
    val cloakStore: CloakCompanionStore = CloakCompanionStore(
        host = host,
        onPersistImportedThread = { thread -> chatStore.persistThread(thread) },
    )
    val walletStore: WalletStore = WalletStore(
        host = host,
        onStopActiveJobsForSignOut = { chatStore.clearSensitiveMemoryOnSignOut() },
        onRefreshCloak = { device -> cloakStore.refreshCompanionState(device) },
        onAppUnlocked = { routerStore.flushDeferredActionsAfterUnlock() },
    )
    val agentsStore: AgentsStore = AgentsStore(
        host = host,
        onSaveSpendPolicy = { policy -> walletStore.saveSpendPolicy(policy) },
    )
    val routerStore: NavigationRouterStore = NavigationRouterStore(
        host = host,
        onRefreshLiveData = { walletStore.refreshAllLiveData() },
        onPairCloakDesktop = { payload -> cloakStore.pairCloakDesktop(payload) },
        onHandleAztecHandoffQr = { payload -> cloakStore.handleAztecHandoffQr(payload) },
        onClearPendingCloudReview = { chatStore.clearPendingCloudReview() },
        onAppendSharedText = { shared -> chatStore.appendSharedText(shared) },
        onCreateNewThread = { chatStore.createNewThread() },
    )

    val composerText: StateFlow<String>
        get() = chatStore.composerText

    val streamingOverlay: StateFlow<StreamingMessageOverlay?>
        get() = chatStore.streamingOverlay

    private var lastSyncedCloakKey: Triple<String, String, String?>? = null
    private var lastMaskWidgetsValue: Boolean? = null
    private var lastConnectionsPolicy: AllowedConnectionsPolicy? = null
    private var hasEvaluatedInitialAppLock: Boolean = false

    init {
        viewModelScope.launch { container.preferencesRepository.migrateLegacySecretsIfNeeded() }
        observeAuth()
        observePreferences()
        observeHardwareAndStorage()
        loadInitialEncryptedData()
    }

    private fun observeAuth() {
        viewModelScope.launch {
            container.authManager.authStatus.collect { status ->
                val priorUserId = _uiState.value.serverAccount?.privyUserId
                val switchedAccount = status is RegentsAuthStatus.Authenticated &&
                    priorUserId != null &&
                    priorUserId != status.account.privyUserId
                if (switchedAccount || status is RegentsAuthStatus.SignedOut) {
                    walletStore.invalidateSessionGeneration()
                    chatStore.clearSensitiveMemoryOnSignOut()
                    container.preferencesRepository.clearDecryptionCache()
                }
                _uiState.update { state ->
                    when (status) {
                        is RegentsAuthStatus.Authenticated -> {
                            val acct = status.account
                            state.copy(
                                authStatus = status,
                                smartAccountAddress = acct.primarySmartAccount,
                                smartAccountUsdc = if (switchedAccount) BaseUSDC.ZERO else state.smartAccountUsdc,
                                connectedVaults = if (switchedAccount) emptyList() else state.connectedVaults,
                                serverAccount = if (switchedAccount) null else state.serverAccount,
                                agents = if (switchedAccount) emptyList() else state.agents,
                                paymentRequests = if (switchedAccount) emptyList() else state.paymentRequests,
                                activityFeed = if (switchedAccount) emptyList() else state.activityFeed,
                                veniceBalance = if (switchedAccount) null else state.veniceBalance,
                                authBusy = false,
                                authError = null,
                                otpSentTarget = null,
                                activeModal = if (state.activeModal == ActiveModalSheet.SignIn) null else state.activeModal,
                            )
                        }
                        RegentsAuthStatus.SignedOut -> {
                            // T4: Clear all account/wallet state immediately on sign-out so Receive/Send/Widget never show stale data.
                            state.copy(
                                authStatus = status,
                                smartAccountAddress = null,
                                smartAccountUsdc = BaseUSDC.ZERO,
                                connectedVaults = emptyList(),
                                serverAccount = null,
                                agents = emptyList(),
                                paymentRequests = emptyList(),
                                activityFeed = emptyList(),
                                rampSessions = emptyList(),
                                veniceBalance = null,
                                globalSpendPolicy = null,
                                agentPolicies = emptyMap(),
                                authBusy = false,
                                authError = null,
                                otpSentTarget = null,
                            )
                        }
                        RegentsAuthStatus.Loading -> state.copy(authStatus = status)
                    }
                }
                if (status is RegentsAuthStatus.Authenticated) {
                    if (status.isPreviewSession) {
                        walletStore.seedLocalPreviewStateIfEmpty()
                    } else {
                        walletStore.hydrateOfflineSnapshot()
                        walletStore.refreshAllLiveData()
                    }
                    host.syncHomeScreenWidget()
                } else if (status is RegentsAuthStatus.SignedOut) {
                    host.syncHomeScreenWidget()
                }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            container.preferencesRepository.preferences.collect { prefs ->
                val nextPolicy = prefs.privacyState.allowedConnectionsPolicy
                RegentsHttpFactory.setGlobalConnectionsPolicy(nextPolicy)
                val transitionedToLocalOnly = nextPolicy == AllowedConnectionsPolicy.LOCAL_ONLY &&
                    lastConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY
                lastConnectionsPolicy = nextPolicy
                val requiresLock = prefs.biometricAppLockEnabled ||
                    prefs.privacyState.isMasterEnabled ||
                    prefs.privacyState.appSwitcherCurtain
                val engageColdLaunchLock = !hasEvaluatedInitialAppLock &&
                    requiresLock &&
                    com.regentslabs.mobile.data.security.BiometricGate.isAvailable(container.application)
                hasEvaluatedInitialAppLock = true
                _uiState.update { state ->
                    state.copy(
                        preferences = prefs,
                        isAppLocked = if (engageColdLaunchLock) true else state.isAppLocked,
                    )
                }
                if (transitionedToLocalOnly) {
                    cloakStore.teardownForLocalOnly()
                }

                chatStore.modelConnectionChanged()
                val maskWidgets = prefs.privacyState.maskWidgets
                if (lastMaskWidgetsValue != maskWidgets) {
                    lastMaskWidgetsValue = maskWidgets
                    host.syncHomeScreenWidget()
                }

                // Only trigger companion refresh when the paired device connection identity actually changes,
                // never on unrelated DataStore writes like bottom tab switches.
                val cloak = prefs.pairedCloakDevice
                val nextKey = cloak?.let { Triple(it.deviceId, it.endpointUrl, it.tailscaleUrl) }
                if (nextKey != lastSyncedCloakKey) {
                    lastSyncedCloakKey = nextKey
                    if (cloak != null) {
                        cloakStore.refreshCompanionState(cloak)
                    }
                }
            }
        }
    }

    private fun observeHardwareAndStorage() {
        viewModelScope.launch {
            var wasOffline = !container.networkMonitor.status.value.isOnline
            container.networkMonitor.status.collect { net ->
                _uiState.update { it.copy(networkStatus = net) }
                chatStore.modelConnectionChanged()
                if (wasOffline && net.isOnline) {
                    chatStore.drainOfflineOutboxIfOnline()
                    if (_uiState.value.isSignedIn && !_uiState.value.isPreviewSession) {
                        walletStore.refreshAllLiveData()
                    }
                }
                wasOffline = !net.isOnline
            }
        }
        viewModelScope.launch {
            container.speechController.speakingMessageId.collect { id -> _uiState.update { it.copy(speakingMessageId = id) } }
        }
        viewModelScope.launch {
            // Security: mDNS LAN advertisements are unauthenticated and strictly display-only.
            // Never auto-overwrite paired endpointUrl/tailscaleUrl from mDNS broadcasts.
            container.cloakNsdDiscovery.services.collect { svcs ->
                _uiState.update { it.copy(discoveredCloakServices = svcs) }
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
            var snapshotSeq = 0L
            var latestAppliedSeq = 0L
            container.database.chatThreadDao().observeAll().collectLatest { entities ->
                val currentSeq = ++snapshotSeq
                val decrypted = withContext(Dispatchers.Default) {
                    entities.mapNotNull { entity ->
                        if (chatStore.isThreadDeleted(entity.id)) return@mapNotNull null
                        val plain = container.secureVaultStore.decryptBlob(entity.encryptedPayload, "chat:${entity.id}")
                            ?: return@mapNotNull null
                        val thread = runCatching { host.json.decodeFromString<ChatThread>(plain) }.getOrNull()
                            ?: return@mapNotNull null
                        entity.encryptedPayload to thread
                    }
                }
                val sweepsToPersist = LinkedHashMap<String, ChatThread>()
                _uiState.update { state ->
                    sweepsToPersist.clear()
                    if (currentSeq < latestAppliedSeq) return@update state
                    latestAppliedSeq = currentSeq

                    val streamingId = chatStore.activeStreamingThreadId
                    val currentById = state.threads.associateBy { it.id }
                    val mergedById = LinkedHashMap<String, ChatThread>()

                    for ((encryptedPayload, dbThread) in decrypted) {
                        if (chatStore.isThreadDeleted(dbThread.id)) continue
                        val inMemory = currentById[dbThread.id]
                        val resolved = when {
                            // Never let an older async Room snapshot overwrite a newer in-memory mutation.
                            chatStore.isStaleRoomEntity(dbThread.id, encryptedPayload) && inMemory != null -> inMemory
                            dbThread.id == streamingId && inMemory != null -> inMemory
                            dbThread.id != streamingId && dbThread.messages.any { it.isStreaming } -> {
                                if (!chatStore.hasLocalMutation(dbThread.id)) {
                                    // P7: Sweep stale `isStreaming == true` messages left behind by prior process death.
                                    val fixed = dbThread.copy(
                                        messages = dbThread.messages.map { m ->
                                            if (m.isStreaming) m.copy(isStreaming = false, wasStopped = true) else m
                                        }
                                    )
                                    sweepsToPersist[fixed.id] = fixed
                                    fixed
                                } else {
                                    inMemory ?: dbThread.copy(
                                        messages = dbThread.messages.map { m ->
                                            if (!m.isStreaming) m
                                            else m.copy(isStreaming = false, wasStopped = true)
                                        }
                                    )
                                }
                            }
                            else -> dbThread
                        }
                        mergedById[resolved.id] = resolved
                    }

                    // Preserve newly created in-memory threads whose first Room upsert hasn't emitted yet.
                    val pendingNewThreads = state.threads.filter { t ->
                        t.id !in mergedById &&
                            !chatStore.isThreadDeleted(t.id) &&
                            (chatStore.hasLocalMutation(t.id) || t.id == streamingId)
                    }
                    val merged = pendingNewThreads + mergedById.values
                    val resolvedList = if (merged.isEmpty()) listOf(chatStore.createDefaultThread(state.preferences)) else merged
                    val activeId = state.activeThreadId?.takeIf { id -> resolvedList.any { it.id == id } }
                        ?: resolvedList.first().id
                    state.copy(threads = resolvedList, activeThreadId = activeId)
                }
                sweepsToPersist.values.forEach { fixed ->
                    val rev = chatStore.markThreadMutated(fixed.id)
                    viewModelScope.launch { chatStore.persistThread(fixed, revision = rev) }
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
            val hasSealedGuardian = container.secureVaultStore.hasGuardianBundle()
            val guardianJson = container.secureVaultStore.loadGuardianBundleJson()
            val guardianBundle = guardianJson?.let { raw ->
                withContext(Dispatchers.Default) {
                    runCatching { host.json.decodeFromString<CloakVaultGuardianBundle>(raw) }.getOrNull()
                }
            }
            val modelStates = withContext(Dispatchers.IO) {
                DefaultModels.curatedModels
                    .filter { it.route == InferenceRoute.ON_DEVICE }
                    .map { container.onDeviceInferenceEngine.inspectState(it) }
            }
            chatStore.hydrateOfflineOutbox()
            // P16: Drain any queued offline prompts if the app launches already online.
            if (_uiState.value.networkStatus.isOnline) {
                chatStore.drainOfflineOutboxIfOnline()
            }
            _uiState.update {
                it.copy(
                    veniceKeySaved = veniceSet,
                    boundlessKeySaved = boundlessSet,
                    userMdContent = userMd,
                    memoryMdContent = memoryMd,
                    cloakGuardianBundle = guardianBundle,
                    hasSealedGuardianBackup = hasSealedGuardian,
                    localModelStates = modelStates,
                )
            }
        }
    }

    // --- Delegated Coordinator Facade ---

    fun onAppBackgrounded() = walletStore.onAppBackgrounded()
    fun onAppForegrounded() = walletStore.onAppForegrounded()
    fun unlockAppWithBiometrics(activity: FragmentActivity?) = walletStore.unlockAppWithBiometrics(activity)

    fun signInWithPasskey(activity: Activity?) = walletStore.signInWithPasskey(activity)
    fun signInWithGoogle() = walletStore.signInWithGoogle()
    fun sendEmailOtp(email: String) = walletStore.sendEmailOtp(email)
    fun verifyEmailOtp(email: String, code: String) = walletStore.verifyEmailOtp(email, code)
    fun sendSmsOtp(phone: String) = walletStore.sendSmsOtp(phone)
    fun verifySmsOtp(phone: String, code: String) = walletStore.verifySmsOtp(phone, code)
    fun resetOtpFlow() = walletStore.resetOtpFlow()
    fun startLocalWorkspaceSession() = walletStore.startLocalWorkspaceSession()
    fun signOut() = walletStore.signOut()

    fun refreshAllLiveData() = walletStore.refreshAllLiveData()
    fun refreshCloudStatus() = walletStore.refreshCloudStatus()
    fun openCloakRefill(target: CloakRefillTarget) = walletStore.openCloakRefill(target)
    fun sendBaseUsdc(activity: FragmentActivity?, recipient: EvmAddress, amount: BaseUSDC, memo: String) =
        walletStore.sendBaseUsdc(activity, recipient, amount, memo)
    fun startHostedRamp(direction: RampDirection, amount: BaseUSDC, paymentMethod: String) =
        walletStore.startHostedRamp(direction, amount, paymentMethod)
    fun signOfframpTransfer(activity: FragmentActivity?, ramp: RampTransaction) =
        walletStore.signOfframpTransfer(activity, ramp)
    fun openCoinbaseApp() = walletStore.openCoinbaseApp()
    fun topUpVeniceX402(activity: FragmentActivity?, amount: BaseUSDC) = walletStore.topUpVeniceX402(activity, amount)
    fun exportActivityCsv() = walletStore.exportActivityCsv()
    fun exportActivityJson() = walletStore.exportActivityJson()
    fun saveSpendPolicy(policy: RegentSpendPolicy) = walletStore.saveSpendPolicy(policy)
    fun approvePaymentRequest(activity: FragmentActivity?, request: PaymentRequestRecord) =
        walletStore.approvePaymentRequest(activity, request)
    fun declinePaymentRequest(request: PaymentRequestRecord) = walletStore.declinePaymentRequest(request)

    fun openModal(modal: ActiveModalSheet) = routerStore.openModal(modal)
    fun dismissModal() = routerStore.dismissModal()
    fun postSnackbar(message: String) = host.postSnackbar(message)
    fun clearSnackbar() = routerStore.clearSnackbar()
    fun setSelectedTab(index: Int) = routerStore.setSelectedTab(index)
    fun openExternalUrl(url: String) = routerStore.openExternalUrl(url)
    fun shareText(subject: String, text: String) = routerStore.shareText(subject, text)
    fun handleAppDeepLink(rawUri: String) = routerStore.handleAppDeepLink(rawUri)
    fun handleQrOrDeepLink(rawPayload: String) = routerStore.handleQrOrDeepLink(rawPayload)
    fun handleIncomingShareText(sharedText: String) = routerStore.handleIncomingShareText(sharedText)
    fun handleIncomingProcessText(selectedText: String) = routerStore.handleIncomingProcessText(selectedText)
    fun switchToOnDeviceNow() = chatStore.switchToOnDeviceNow()
    fun runQueuedPromptLocally(promptId: String) = chatStore.runQueuedPromptLocally(promptId)
    fun removeQueuedPrompt(promptId: String) = chatStore.removeQueuedPrompt(promptId)
    fun submitQrAuthDecision(activity: FragmentActivity?, challengeId: String, approved: Boolean) =
        routerStore.submitQrAuthDecision(activity, challengeId, approved)

    fun generateAgentPairingCode(name: String, kind: AgentKind) = agentsStore.generateAgentPairingCode(name, kind)
    fun discardActivePairingCode() = agentsStore.discardActivePairingCode()
    fun confirmAgentPairingCode(code: String) = agentsStore.confirmAgentPairingCode(code)
    fun addAgentAddress(name: String, kind: AgentKind, walletAddress: EvmAddress) =
        agentsStore.addAgentAddress(name, kind, walletAddress)
    fun renameAgent(agent: AgentRecord, newName: String) = agentsStore.renameAgent(agent, newName)
    fun toggleAgentPause(agent: AgentRecord) = agentsStore.toggleAgentPause(agent)
    fun deleteAgent(agent: AgentRecord) = agentsStore.deleteAgent(agent)
    fun refreshWritingOrders() = agentsStore.refreshWritingOrders()
    fun createWritingModelDraft() = agentsStore.createWritingModelDraft()
    fun refreshTechtreeUpliftOrders() = agentsStore.refreshTechtreeUpliftOrders()
    fun downloadTechtreeUpliftPackage(order: TechtreeUpliftOrder) = agentsStore.downloadTechtreeUpliftPackage(order)

    fun updateComposerText(text: String) = chatStore.updateComposerText(text)
    fun selectThread(threadId: String) = chatStore.selectThread(threadId)
    fun createNewThread() = chatStore.createNewThread()
    fun deleteThread(threadId: String) = chatStore.deleteThread(threadId)
    fun attachDocument(uri: Uri) = chatStore.attachDocument(uri)
    fun removeAttachment(id: String) = chatStore.removeAttachment(id)
    fun toggleReadAloud(messageId: String, text: String) = chatStore.toggleReadAloud(messageId, text)
    fun sendChatPrompt(allowTripwireOverride: Boolean = false) = chatStore.sendChatPrompt(allowTripwireOverride)
    fun approveReviewedCloudSend() = chatStore.approveReviewedCloudSend()
    fun dismissTripwireWarning() = chatStore.dismissTripwireWarning()
    fun stopChatStreaming() = chatStore.stopChatStreaming()
    fun saveLocalMemoryDoc(key: String, content: String) = chatStore.saveLocalMemoryDoc(key, content)
    fun downloadLocalModel(
        modelId: String,
        networkPolicy: DownloadNetworkPolicy = DownloadNetworkPolicy.WIFI_ONLY,
    ) = chatStore.downloadLocalModel(modelId, networkPolicy)
    fun waitForWifiModelDownload(modelId: String) = chatStore.waitForWifiModelDownload(modelId)
    fun cancelLocalModelDownload(modelId: String) = chatStore.cancelLocalModelDownload(modelId)
    fun checkLocalModel(modelId: String) = chatStore.checkLocalModel(modelId)
    fun importLocalModel(modelId: String, uri: Uri) = chatStore.importLocalModel(modelId, uri)
    fun deleteLocalModel(modelId: String) = chatStore.deleteLocalModel(modelId)
    fun clearExitDiagnostics() = chatStore.clearExitDiagnostics()

    suspend fun submitFeedback(request: FeedbackSubmissionRequest): Result<FeedbackSubmissionReceipt> =
        runCatching {
            val policy = _uiState.value.preferences.privacyState.allowedConnectionsPolicy
            container.feedbackSubmitter.submit(request, connectionsPolicy = policy)
        }

    fun handleScannerResult(scanner: ActiveModalSheet, payload: String) {
        val current = host.state
        if (current.activeModal != scanner || current.isAppLocked) return
        if (scanner is ActiveModalSheet.ScanCloak && current.preferences.pairedCloakDevice != null) {
            openModal(ActiveModalSheet.CloakControlDeck)
        } else {
            handleQrOrDeepLink(payload)
        }
    }

    fun selectDiscoveredComputer(computer: DiscoveredCloakService) {
        if (computer !in container.cloakNsdDiscovery.services.value) {
            host.postSnackbar("Computer no longer nearby. Scan again.")
            return
        }
        if (host.state.preferences.pairedCloakDevice == null) openModal(ActiveModalSheet.ScanCloak(computer))
    }

    fun startLanDiscovery() = cloakStore.startLanDiscovery()
    fun stopLanDiscovery() = cloakStore.stopLanDiscovery()
    fun syncCloakWallets() = cloakStore.syncCloakWallets()
    fun refreshCloakModels() = cloakStore.refreshCloakModels()
    fun selectCloakMeshModel(modelId: String?) = cloakStore.selectCloakMeshModel(modelId)
    fun discoverOpenFaceModels(query: String = "", verifiedOnly: Boolean = true) =
        cloakStore.discoverOpenFaceModels(query = query, verifiedOnly = verifiedOnly)
    fun stageOpenFaceModel(
        model: com.regentslabs.mobile.core.model.OpenFaceDiscoverModel,
        quantOption: com.regentslabs.mobile.core.model.OpenFaceDiscoverQuantOption? = null,
    ) = cloakStore.stageOpenFaceModel(model = model, quantOption = quantOption)

    // Priority #7: Aztec / zk.money + Revolut zkTLS Handoff
    fun refreshAztecHandoffs() = cloakStore.refreshAztecHandoffs()
    fun prepareAztecRevolutIntent(
        action: com.regentslabs.mobile.core.model.AztecHandoffAction,
        network: com.regentslabs.mobile.core.model.AztecNetworkKind,
        fiatCurrency: com.regentslabs.mobile.core.model.AztecFiatCurrency,
        fiatAmountMinor: Int,
        targetAsset: com.regentslabs.mobile.core.model.AztecTargetAsset,
        zkTlsScheme: com.regentslabs.mobile.core.model.AztecZkTlsScheme,
        revolutRevtag: String? = null,
        memoTag: String? = null,
        forceSandboxWalkthrough: Boolean = false,
    ) = cloakStore.prepareAztecRevolutIntent(
        action = action,
        network = network,
        fiatCurrency = fiatCurrency,
        fiatAmountMinor = fiatAmountMinor,
        targetAsset = targetAsset,
        zkTlsScheme = zkTlsScheme,
        revolutRevtag = revolutRevtag,
        memoTag = memoTag,
        forceSandboxWalkthrough = forceSandboxWalkthrough,
    )
    fun selectAztecHandoff(session: com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession) =
        cloakStore.selectAztecHandoff(session)
    fun markAztecRevolutPaymentInitiated(session: com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession) =
        cloakStore.markAztecRevolutPaymentInitiated(session)
    fun verifyLocalAztecZkTlsProof(
        session: com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession,
        rawProofPayloadText: String?,
        nullifierHashInput: String?,
        useSandboxPreviewProof: Boolean = false,
    ) = cloakStore.verifyLocalAztecZkTlsProof(
        session = session,
        rawProofPayloadText = rawProofPayloadText,
        nullifierHashInput = nullifierHashInput,
        useSandboxPreviewProof = useSandboxPreviewProof,
    )
    fun submitVerifiedAztecProof(session: com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession) =
        cloakStore.submitVerifiedAztecProof(session)
    fun clearActiveAztecHandoff() = cloakStore.clearActiveAztecHandoff()
    fun setCloakAppsPaused(paused: Boolean) = cloakStore.setCloakAppsPaused(paused)
    fun setCloakEarnServing(provider: String, start: Boolean) = cloakStore.setCloakEarnServing(provider, start)
    fun lockCloakDesktopToLocalOnly() = cloakStore.lockCloakDesktopToLocalOnly()
    fun syncCloakGuardianVault(activity: FragmentActivity? = null) = cloakStore.syncCloakGuardianVault(activity)
    fun verifyGuardianBiometric(activity: FragmentActivity?) = cloakStore.verifyGuardianBiometric(activity)
    fun deleteGuardianBackup() = cloakStore.deleteGuardianBackup()
    fun pushActiveThreadToCloakDesktop() = cloakStore.pushActiveThreadToCloakDesktop()
    fun pullCloakTranscript(transcript: CloakTranscript) = cloakStore.pullCloakTranscript(transcript)
    fun submitCloakApprovalDecision(activity: FragmentActivity?, approval: CloakPendingApproval, approved: Boolean) =
        cloakStore.submitCloakApprovalDecision(activity, approval, approved)
    fun unpairCloakDesktop() = cloakStore.unpairCloakDesktop()
    fun refreshScreenshotFolders() = cloakStore.refreshScreenshotFolders()
    fun searchScreenshots(query: String, folderId: String?) = cloakStore.searchScreenshots(query, folderId)
    fun loadScreenshotPreview(searchId: String, resultId: String) = cloakStore.loadScreenshotPreview(searchId, resultId)
    fun clearScreenshotSearch(searchId: String) = cloakStore.clearScreenshotSearch(searchId)

    // --- Preferences & Keystore Settings ---

    fun setMasterPrivacyEnabled(enabled: Boolean) {
        if (enabled) cloakStore.teardownForLocalOnly()
        viewModelScope.launch {
            container.preferencesRepository.updatePrivacyState { it.withMasterEnabled(enabled) }
        }
    }

    fun setPrivacySubsystem(subsystem: RegentPrivacySubsystem, enabled: Boolean) {
        if (enabled && subsystem == RegentPrivacySubsystem.CLOAK_LOCAL_ONLY) {
            cloakStore.teardownForLocalOnly()
        }
        viewModelScope.launch {
            container.preferencesRepository.updatePrivacyState { it.withSubsystem(subsystem, enabled) }
        }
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
        if (enabled && !com.regentslabs.mobile.data.security.BiometricGate.isAvailable(container.application)) {
            host.postSnackbar("Set up a biometric or device screen lock in Android Settings before enabling App Lock.")
            return
        }
        viewModelScope.launch {
            container.preferencesRepository.setBiometricAppLock(enabled)
            if (!enabled) {
                _uiState.update { it.copy(isAppLocked = false) }
                routerStore.flushDeferredActionsAfterUnlock()
            }
        }
    }

    fun setReduceMotionOverride(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setReducedMotionOverride(enabled) }
    }

    fun setAppearance(appearance: com.regentslabs.mobile.ui.theme.RegentAppearance) {
        viewModelScope.launch { container.preferencesRepository.setAppearance(appearance) }
    }

    fun markNotificationPermissionRequested() {
        if (_uiState.value.preferences.notificationPermissionRequested) return
        viewModelScope.launch { container.preferencesRepository.setNotificationPermissionRequested(true) }
    }

    fun setActiveRouteAndModel(route: InferenceRoute, modelId: String) {
        val wasLocal = !_uiState.value.preferences.activeRoute.isCloud
        val switchingToCloudWithFiles = wasLocal && route.isCloud && _uiState.value.pendingAttachments.isNotEmpty()
        if (switchingToCloudWithFiles) {
            // P11: Never silently carry files attached on a local route over to a cloud route.
            _uiState.update { it.copy(pendingAttachments = emptyList()) }
            host.postSnackbar("Cleared local attachments before switching to ${route.displayName}")
        }
        viewModelScope.launch { container.preferencesRepository.setActiveRouteAndModel(route, modelId) }
    }

    fun dismissExpressFundingBanner() {
        viewModelScope.launch { container.preferencesRepository.setExpressFundingDismissed(true) }
    }

    fun setDismissedTrioSetupGuide(dismissed: Boolean, notify: Boolean = true) {
        viewModelScope.launch {
            container.preferencesRepository.setDismissedTrioSetupGuide(dismissed)
            if (notify) {
                host.postSnackbar(
                    if (dismissed) {
                        "Setup guide hidden. Reopen anytime from Control Deck or ? Help."
                    } else {
                        "Setup card restored on Chat."
                    },
                )
            }
        }
    }

    fun saveCustomPrivateEntities(entities: List<String>) {
        viewModelScope.launch {
            container.preferencesRepository.setCustomPrivateEntities(entities)
            host.postSnackbar("Saved ${entities.size} custom shielded term(s)")
        }
    }

    fun saveVeniceApiKey(apiKey: String) {
        viewModelScope.launch {
            runCatching {
                container.secureVaultStore.putSecret(SecureVaultStore.KEY_VENICE_API_KEY, apiKey)
            }.onSuccess {
                _uiState.update { it.copy(veniceKeySaved = true) }
                host.postSnackbar("Venice API key sealed in Android Keystore")
                walletStore.refreshCloudStatus()
            }.onFailure { err ->
                host.postSnackbar("Could not seal Venice API key: ${err.message ?: "Keystore unavailable"}")
            }
        }
    }

    fun saveBoundlessConfig(gatewayUrl: String, apiKey: String) {
        viewModelScope.launch {
            val trimmedUrl = gatewayUrl.trim()
            if (trimmedUrl.isNotEmpty() && !trimmedUrl.startsWith("https://", ignoreCase = true)) {
                host.postSnackbar("Boundless gateway URL must start with https://")
                return@launch
            }
            val result = runCatching {
                if (trimmedUrl.isNotEmpty()) {
                    container.preferencesRepository.setBoundlessGatewayUrl(trimmedUrl)
                }
                if (apiKey.isNotBlank()) {
                    container.secureVaultStore.putSecret(SecureVaultStore.KEY_BOUNDLESS_API_KEY, apiKey)
                    _uiState.update { it.copy(boundlessKeySaved = true) }
                }
            }
            if (result.isSuccess) {
                host.postSnackbar("Boundless MPP settings saved")
            } else {
                host.postSnackbar("Could not save Boundless settings: ${result.exceptionOrNull()?.message ?: "Storage error"}")
            }
        }
    }

    override fun onCleared() {
        chatStore.cancelActiveJobs()
        container.closeInferenceEngineIfInitialized()
        container.cloakNsdDiscovery.stopDiscovery()
        container.speechController.shutdown()
    }

    class Factory(private val container: RegentsAppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            RegentsAppViewModel(container) as T
    }
}
