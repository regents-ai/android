package com.regentslabs.mobile.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.regentslabs.mobile.BuildConfig
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyState
import com.regentslabs.mobile.data.auth.RegentsAuthStatus
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.ui.components.CommandPaletteAction
import com.regentslabs.mobile.ui.components.RegentBackdrop
import com.regentslabs.mobile.ui.components.RegentBackdropStyle
import com.regentslabs.mobile.ui.components.RegentCommandPaletteSheet
import com.regentslabs.mobile.ui.components.RegentPrivacyCurtain
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.features.agents.AgentSpendPolicySheet
import com.regentslabs.mobile.ui.features.agents.AgentsTabScreen
import com.regentslabs.mobile.ui.features.agents.PairAgentSheet
import com.regentslabs.mobile.ui.features.agents.ScreenshotSearchScreen
import com.regentslabs.mobile.ui.features.agents.WritingModelTrainingScreen
import com.regentslabs.mobile.ui.features.auth.SignInScreen
import com.regentslabs.mobile.ui.features.chat.ChatTabScreen
import com.regentslabs.mobile.ui.features.chat.CloakControlDeckSheet
import com.regentslabs.mobile.ui.features.chat.InferenceInspectorSheet
import com.regentslabs.mobile.ui.features.chat.ModelPickerSheet
import com.regentslabs.mobile.ui.features.chat.PreSendCloudReviewSheet
import com.regentslabs.mobile.ui.features.chat.SamplingControlsSheet
import com.regentslabs.mobile.ui.features.chat.SentCloudReceiptSheet
import com.regentslabs.mobile.ui.features.cloak.CloakVaultGuardianScreen
import com.regentslabs.mobile.ui.features.requests.RequestsTabScreen
import com.regentslabs.mobile.ui.features.scanner.UniversalQrScannerSheet
import com.regentslabs.mobile.ui.features.settings.SettingsScreen
import com.regentslabs.mobile.ui.features.shared.RegentApprovalSheet
import com.regentslabs.mobile.ui.features.wallet.ConnectedVaultsSheet
import com.regentslabs.mobile.ui.features.wallet.ReceiveUsdcSheet
import com.regentslabs.mobile.ui.features.wallet.RegentFundingSheet
import com.regentslabs.mobile.ui.features.wallet.RegentTransferSheet
import com.regentslabs.mobile.ui.features.wallet.UnifiedActivityScreen
import com.regentslabs.mobile.ui.features.wallet.WalletTabScreen
import com.regentslabs.mobile.ui.theme.RegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentTheme
import com.regentslabs.mobile.ui.theme.RegentType
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentApprovalTarget
import com.regentslabs.mobile.viewmodel.RegentFundingMode
import com.regentslabs.mobile.viewmodel.RegentTransferMode
import com.regentslabs.mobile.viewmodel.RegentsAppViewModel
import com.regentslabs.mobile.viewmodel.RegentsUiEffect
import kotlinx.serialization.Serializable

sealed interface RegentsNavKey : NavKey {
    @Serializable data object MainTabs : RegentsNavKey
    @Serializable data object Settings : RegentsNavKey
    @Serializable data object UnifiedActivity : RegentsNavKey
    @Serializable data object ScreenshotSearch : RegentsNavKey
    @Serializable data object WritingTraining : RegentsNavKey
    @Serializable data object GuardianVault : RegentsNavKey
}

private data class TabItem(
    val index: Int,
    val title: String,
    val icon: ImageVector,
    val chapter: RegentChapter,
)

private val PrimaryTabs = listOf(
    TabItem(0, "Chat", Icons.AutoMirrored.Rounded.Chat, RegentChapter.LILAC),
    TabItem(1, "Wallet", Icons.Rounded.AccountBalanceWallet, RegentChapter.LIME),
    TabItem(2, "Agents", Icons.Rounded.SmartToy, RegentChapter.CORAL),
    TabItem(3, "Requests", Icons.Rounded.Inbox, RegentChapter.LILAC),
)

@Composable
fun RegentsRootApp(
    viewModel: RegentsAppViewModel,
    activity: FragmentActivity?,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val backStack = rememberNavBackStack(RegentsNavKey.MainTabs)

    val currentKey = backStack.lastOrNull() ?: RegentsNavKey.MainTabs
    val selectedTabIndex = state.preferences.selectedTabIndex.coerceIn(0, 3)
    val activeChapter = when (currentKey) {
        RegentsNavKey.MainTabs -> RegentChapter.forTabIndex(selectedTabIndex)
        RegentsNavKey.UnifiedActivity -> RegentChapter.LIME
        RegentsNavKey.ScreenshotSearch, RegentsNavKey.WritingTraining -> RegentChapter.CORAL
        else -> RegentChapter.LILAC
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is RegentsUiEffect.SwitchTab -> {
                    while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                    viewModel.setSelectedTab(effect.tabIndex)
                }
                is RegentsUiEffect.NavigateToSecondary -> {
                    val dest = when (effect.routeName) {
                        "settings" -> RegentsNavKey.Settings
                        "activity" -> RegentsNavKey.UnifiedActivity
                        "screenshots" -> RegentsNavKey.ScreenshotSearch
                        "writing" -> RegentsNavKey.WritingTraining
                        "guardian" -> RegentsNavKey.GuardianVault
                        else -> null
                    }
                    if (dest != null && backStack.lastOrNull() != dest) backStack.add(dest)
                }
                else -> Unit
            }
        }
    }

    RegentTheme(
        chapter = activeChapter,
        reduceMotionOverride = state.preferences.reducedMotionOverride,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (state.authStatus) {
                RegentsAuthStatus.Loading -> {
                    RegentBackdrop(chapter = RegentChapter.LILAC)
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = RegentChapter.LILAC.key)
                    }
                }

                RegentsAuthStatus.SignedOut -> {
                    SignInScreen(
                        privyConfigured = state.privyConfigured,
                        isBusy = state.authBusy,
                        otpSentTarget = state.otpSentTarget,
                        errorMessage = state.authError,
                        onPasskeySignIn = { viewModel.signInWithPasskey(activity) },
                        onGoogleSignIn = { viewModel.signInWithGoogle() },
                        onSendEmailOtp = viewModel::sendEmailOtp,
                        onVerifyEmailOtp = viewModel::verifyEmailOtp,
                        onSendSmsOtp = viewModel::sendSmsOtp,
                        onVerifySmsOtp = viewModel::verifySmsOtp,
                        onScanQr = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                        onContinueLocalSession = viewModel::startLocalWorkspaceSession,
                        onResetOtp = viewModel::resetOtpFlow,
                    )
                }

                is RegentsAuthStatus.Authenticated -> {
                    val backdropStyle = when {
                        currentKey != RegentsNavKey.MainTabs -> RegentBackdropStyle.PLAIN
                        selectedTabIndex == 0 && state.activeThread?.messages?.isNotEmpty() == true -> RegentBackdropStyle.PLAIN
                        else -> RegentBackdropStyle.GLOWS
                    }
                    RegentBackdrop(chapter = activeChapter, style = backdropStyle)

                    Scaffold(
                        containerColor = Color.Transparent,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            if (currentKey == RegentsNavKey.MainTabs) {
                                RegentsMainTopBar(
                                    title = PrimaryTabs[selectedTabIndex].title,
                                    privacyState = state.preferences.privacyState,
                                    isOnline = state.networkStatus.isOnline,
                                    accent = activeChapter.key,
                                    onOpenCommandPalette = { viewModel.openModal(ActiveModalSheet.CommandPalette) },
                                    onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                                    onOpenSettings = { backStack.add(RegentsNavKey.Settings) },
                                )
                            }
                        },
                        bottomBar = {
                            if (currentKey == RegentsNavKey.MainTabs) {
                                RegentsBottomTabBar(
                                    selectedIndex = selectedTabIndex,
                                    pendingRequestsCount = state.pendingApprovalsCount,
                                    onSelect = viewModel::setSelectedTab,
                                )
                            }
                        },
                    ) { innerPadding ->
                        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                            NavDisplay(
                                backStack = backStack,
                                onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                                entryProvider = entryProvider {
                                    entry<RegentsNavKey.MainTabs> {
                                        when (selectedTabIndex) {
                                            0 -> ChatTabScreen(
                                                threads = state.threads,
                                                activeThread = state.activeThread,
                                                composerTextFlow = viewModel.composerText,
                                                streamingOverlayFlow = viewModel.streamingOverlay,
                                                pendingAttachments = state.pendingAttachments,
                                                activeRoute = state.preferences.activeRoute,
                                                activeModelId = state.preferences.activeModelId,
                                                activeModelName = state.availableModels
                                                    .firstOrNull { it.id == state.preferences.activeModelId }?.displayName
                                                    ?: state.preferences.activeModelId,
                                                privacyShieldEnabled = state.preferences.privacyShieldEnabled,
                                                strictModeForcesShield = state.preferences.privacyState.isMasterEnabled,
                                                reviewBeforeCloudSend = state.preferences.reviewBeforeCloudSend,
                                                isStreaming = state.isStreamingChat,
                                                speakingMessageId = state.speakingMessageId,
                                                pairedCloak = state.preferences.pairedCloakDevice,
                                                cloakMeshModels = state.cloakMeshModels,
                                                pendingTripwireHits = state.pendingTripwireHits,
                                                onComposerChange = viewModel::updateComposerText,
                                                onSelectThread = viewModel::selectThread,
                                                onNewThread = viewModel::createNewThread,
                                                onDeleteThread = viewModel::deleteThread,
                                                onSendPrompt = { viewModel.sendChatPrompt(false) },
                                                onConfirmTripwireOverride = { viewModel.sendChatPrompt(true) },
                                                onDismissTripwire = viewModel::dismissTripwireWarning,
                                                onStopStreaming = viewModel::stopChatStreaming,
                                                onAttachDocument = viewModel::attachDocument,
                                                onRemoveAttachment = viewModel::removeAttachment,
                                                onToggleReadAloud = viewModel::toggleReadAloud,
                                                onOpenModelPicker = { viewModel.openModal(ActiveModalSheet.ModelPicker) },
                                                onOpenCloakDeck = { viewModel.openModal(ActiveModalSheet.CloakControlDeck) },
                                                onOpenInspector = { viewModel.openModal(ActiveModalSheet.InferenceInspector) },
                                                onOpenSamplingControls = { viewModel.openModal(ActiveModalSheet.SamplingControls) },
                                                onOpenSentReceipt = { receipt ->
                                                    viewModel.openModal(ActiveModalSheet.SentCloudReceiptDetail(receipt))
                                                },
                                                onTogglePrivacyShield = viewModel::setPrivacyShieldEnabled,
                                                onSelectCloakMeshModel = viewModel::selectCloakMeshModel,
                                            )

                                            1 -> WalletTabScreen(
                                                smartAccountAddress = state.smartAccountAddress,
                                                smartAccountUsdc = state.smartAccountUsdc,
                                                connectedVaults = state.connectedVaults,
                                                cloakWallets = state.cloakWallets,
                                                veniceBalance = state.veniceBalance,
                                                recentActivity = state.activityFeed,
                                                hideBalances = state.preferences.privacyState.hideBalances,
                                                showExpressFundingBanner = !state.preferences.expressFundingDismissed,
                                                isRefreshing = state.isRefreshing,
                                                settlementBurstKey = state.settlementBurstKey,
                                                onRefresh = viewModel::refreshAllLiveData,
                                                onOpenSend = { viewModel.openModal(ActiveModalSheet.Transfer(RegentTransferMode.DirectSend())) },
                                                onOpenReceive = { viewModel.openModal(ActiveModalSheet.ReceiveUsdc) },
                                                onOpenOnramp = { viewModel.openModal(ActiveModalSheet.Funding(RegentFundingMode.Ramp(RampDirection.BUY))) },
                                                onOpenOfframp = { viewModel.openModal(ActiveModalSheet.Funding(RegentFundingMode.Ramp(RampDirection.SELL))) },
                                                onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                                                onOpenConnectedVaults = { viewModel.openModal(ActiveModalSheet.ConnectedVaults) },
                                                onOpenVeniceTopUp = { viewModel.openModal(ActiveModalSheet.Transfer(RegentTransferMode.VeniceTopUp)) },
                                                onOpenFullActivity = { backStack.add(RegentsNavKey.UnifiedActivity) },
                                                onOpenBaseScanUrl = viewModel::openExternalUrl,
                                                onDismissExpressFunding = viewModel::dismissExpressFundingBanner,
                                            )

                                            2 -> AgentsTabScreen(
                                                agents = state.agents,
                                                globalSpendPolicy = state.globalSpendPolicy,
                                                agentPolicies = state.agentPolicies,
                                                pairedCloak = state.preferences.pairedCloakDevice,
                                                writingOrdersCount = state.writingOrders.size,
                                                hideBalances = state.preferences.privacyState.hideBalances,
                                                onOpenPairAgent = { viewModel.openModal(ActiveModalSheet.PairAgent()) },
                                                onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                                                onOpenSpendPolicy = { agent -> viewModel.openModal(ActiveModalSheet.AgentSpendPolicy(agent)) },
                                                onToggleAgentPause = viewModel::toggleAgentPause,
                                                onDeleteAgent = viewModel::deleteAgent,
                                                onOpenScreenshotSearch = {
                                                    viewModel.refreshScreenshotFolders()
                                                    backStack.add(RegentsNavKey.ScreenshotSearch)
                                                },
                                                onOpenWritingTraining = {
                                                    viewModel.refreshWritingOrders()
                                                    backStack.add(RegentsNavKey.WritingTraining)
                                                },
                                            )

                                            else -> RequestsTabScreen(
                                                paymentRequests = state.paymentRequests,
                                                cloakApprovals = state.cloakApprovals,
                                                hideBalances = state.preferences.privacyState.hideBalances,
                                                onRefresh = viewModel::refreshAllLiveData,
                                                onSelectPaymentRequest = { req ->
                                                    viewModel.openModal(ActiveModalSheet.Transfer(RegentTransferMode.PaymentRequest(req)))
                                                },
                                                onSelectCloakApproval = { app ->
                                                    viewModel.openModal(ActiveModalSheet.Approval(RegentApprovalTarget.CloakRemote(app)))
                                                },
                                            )
                                        }
                                    }

                                    entry<RegentsNavKey.Settings> {
                                        SettingsScreen(
                                            account = state.currentAccount,
                                            isPreviewSession = state.isPreviewSession,
                                            preferences = state.preferences,
                                            biometricStatusLabel = BiometricGate.capabilityLabel(context),
                                            hasGuardianBackup = state.cloakGuardianBundle != null || state.hasSealedGuardianBackup,
                                            telemetry = state.telemetry ?: return@entry,
                                            localModelStates = state.localModelStates,
                                            userMdContent = state.userMdContent,
                                            memoryMdContent = state.memoryMdContent,
                                            veniceKeySaved = state.veniceKeySaved,
                                            boundlessKeySaved = state.boundlessKeySaved,
                                            exitDiagnostics = state.exitDiagnostics,
                                            onMasterPrivacyChange = viewModel::setMasterPrivacyEnabled,
                                            onPrivacySubsystemChange = viewModel::setPrivacySubsystem,
                                            onPrivacyShieldChange = viewModel::setPrivacyShieldEnabled,
                                            onReviewCloudChange = viewModel::setReviewBeforeCloudSend,
                                            onBiometricLockChange = viewModel::setBiometricAppLock,
                                            onReduceMotionChange = viewModel::setReduceMotionOverride,
                                            onSaveCustomEntities = viewModel::saveCustomPrivateEntities,
                                            onSaveLocalMemory = viewModel::saveLocalMemoryDoc,
                                            onSaveVeniceKey = viewModel::saveVeniceApiKey,
                                            onSaveBoundlessConfig = viewModel::saveBoundlessConfig,
                                            onDownloadLocalModel = viewModel::downloadLocalModel,
                                            onCancelLocalModelDownload = viewModel::cancelLocalModelDownload,
                                            onDeleteLocalModel = viewModel::deleteLocalModel,
                                            onClearDiagnostics = viewModel::clearExitDiagnostics,
                                            onOpenGuardian = { backStack.add(RegentsNavKey.GuardianVault) },
                                            onSignOut = {
                                                while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                                                viewModel.signOut()
                                            },
                                            onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                                        )
                                    }

                                    entry<RegentsNavKey.UnifiedActivity> {
                                        UnifiedActivityScreen(
                                            items = state.activityFeed,
                                            hideBalances = state.preferences.privacyState.hideBalances,
                                            onExportCsv = viewModel::exportActivityCsv,
                                            onExportJson = viewModel::exportActivityJson,
                                            onOpenBaseScanUrl = viewModel::openExternalUrl,
                                            onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                                        )
                                    }

                                    entry<RegentsNavKey.ScreenshotSearch> {
                                        ScreenshotSearchScreen(
                                            pairedDevice = state.preferences.pairedCloakDevice,
                                            folders = state.screenshotFolders,
                                            session = state.screenshotSearchSession,
                                            previewBytesByResultId = state.screenshotPreviews,
                                            isSearching = state.isSubmittingAction,
                                            onRefreshFolders = viewModel::refreshScreenshotFolders,
                                            onSearch = viewModel::searchScreenshots,
                                            onLoadPreview = viewModel::loadScreenshotPreview,
                                            onClearSearch = viewModel::clearScreenshotSearch,
                                            onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                                        )
                                    }

                                    entry<RegentsNavKey.WritingTraining> {
                                        WritingModelTrainingScreen(
                                            orders = state.writingOrders,
                                            siteHost = BuildConfig.REGENTS_WRITING_ORDER_HOST,
                                            isBusy = state.isSubmittingAction,
                                            onRefresh = viewModel::refreshWritingOrders,
                                            onCreateDraftOrder = viewModel::createWritingModelDraft,
                                            onOpenOrderUrl = viewModel::openExternalUrl,
                                            onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                                        )
                                    }

                                    entry<RegentsNavKey.GuardianVault> {
                                        CloakVaultGuardianScreen(
                                            pairedDevice = state.preferences.pairedCloakDevice,
                                            bundle = state.cloakGuardianBundle,
                                            hasSealedBackup = state.hasSealedGuardianBackup,
                                            isSyncing = state.isSubmittingAction,
                                            statusMessage = state.cloakGuardianStatus,
                                            onSyncNow = { viewModel.syncCloakGuardianVault(activity) },
                                            onVerifyBiometric = { viewModel.verifyGuardianBiometric(activity) },
                                            onDeleteBackup = viewModel::deleteGuardianBackup,
                                            onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // Coordinated Single Modal Sheet Host
            when (val modal = state.activeModal) {
                ActiveModalSheet.UniversalScanner -> UniversalQrScannerSheet(
                    onPayloadScanned = viewModel::handleQrOrDeepLink,
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.CommandPalette -> RegentCommandPaletteSheet(
                    actions = buildList {
                        add(CommandPaletteAction("scan", "Scan Universal QR", "Sign in, pair Cloak/agents, or pay Base USDC", "Action", Icons.Rounded.QrCodeScanner) {
                            viewModel.openModal(ActiveModalSheet.UniversalScanner)
                        })
                        add(CommandPaletteAction("send", "Send Base USDC", "Slide-to-Sign ERC-20 transfer on Base 8453", "Wallet", Icons.Rounded.Payments) {
                            viewModel.openModal(ActiveModalSheet.Transfer(RegentTransferMode.DirectSend()))
                        })
                        add(CommandPaletteAction("sampling", "Sampling & Security Rail", "Temperature, presets, system prompt & guarantees", "Chat", Icons.Rounded.Tune) {
                            viewModel.openModal(ActiveModalSheet.SamplingControls)
                        })
                        add(CommandPaletteAction("cloak", "Cloak Control Deck", "Pair desktop, push/pull threads & LAN scan", "Cloak", Icons.Rounded.Computer) {
                            viewModel.openModal(ActiveModalSheet.CloakControlDeck)
                        })
                        add(CommandPaletteAction("screenshots", "Cloak Screenshot Search", "Search local desktop screenshots privately", "Cloak", Icons.Rounded.ImageSearch) {
                            viewModel.refreshScreenshotFolders()
                            backStack.add(RegentsNavKey.ScreenshotSearch)
                        })
                        add(CommandPaletteAction("guardian", "Cloak Vault Guardian", "Verify, sync & export .cloakvault QR offline", "Security", Icons.Rounded.Shield) {
                            backStack.add(RegentsNavKey.GuardianVault)
                        })
                        add(CommandPaletteAction("writing", "Writing Model Training", "Techtree tweet-writer-v5 orders", "Agents", Icons.Rounded.EditNote) {
                            viewModel.refreshWritingOrders()
                            backStack.add(RegentsNavKey.WritingTraining)
                        })
                        add(CommandPaletteAction("settings", "Settings & Privacy", "4-shield Privacy Mode, Keystore keys & memory", "System", Icons.Rounded.Settings) {
                            backStack.add(RegentsNavKey.Settings)
                        })
                    },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.ModelPicker -> state.telemetry?.let { tel ->
                    ModelPickerSheet(
                        models = state.availableModels,
                        activeRoute = state.preferences.activeRoute,
                        activeModelId = state.preferences.activeModelId,
                        pairedCloak = state.preferences.pairedCloakDevice,
                        telemetry = tel,
                        veniceConfigured = state.veniceKeySaved,
                        onSelect = viewModel::setActiveRouteAndModel,
                        onDismiss = viewModel::dismissModal,
                    )
                }

                ActiveModalSheet.SamplingControls -> SamplingControlsSheet(
                    parameters = state.preferences.inferenceParameters,
                    selectedPresetId = state.preferences.systemPromptPresetId,
                    guarantees = state.activeGuarantees,
                    onUpdateParameters = viewModel::updateInferenceParameters,
                    onSelectSystemPreset = viewModel::selectSystemPromptPreset,
                    onDismiss = viewModel::dismissModal,
                )

                is ActiveModalSheet.PreSendCloudReview -> PreSendCloudReviewSheet(
                    prepared = modal.prepared,
                    onApproveAndSend = viewModel::approveReviewedCloudSend,
                    onDismiss = viewModel::dismissModal,
                )

                is ActiveModalSheet.SentCloudReceiptDetail -> SentCloudReceiptSheet(
                    receipt = modal.receipt,
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.CloakControlDeck -> CloakControlDeckSheet(
                    pairedDevice = state.preferences.pairedCloakDevice,
                    controlStatus = state.cloakControlStatus,
                    meshModels = state.cloakMeshModels,
                    activeRoute = state.preferences.activeRoute,
                    activeModelId = state.preferences.activeModelId,
                    discoveredServices = state.discoveredCloakServices,
                    isScanningLan = state.isScanningLan,
                    isBusy = state.isSubmittingAction,
                    incomingTranscripts = state.incomingCloakTranscripts,
                    canPushActiveThread = state.activeThread?.messages?.isNotEmpty() == true,
                    onStartScanLan = viewModel::startLanDiscovery,
                    onPairViaQr = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                    onSyncWallets = viewModel::syncCloakWallets,
                    onSyncGuardian = { viewModel.syncCloakGuardianVault(activity) },
                    onRefreshModels = viewModel::refreshCloakModels,
                    onSelectMeshModel = viewModel::selectCloakMeshModel,
                    onToggleAppsPaused = viewModel::setCloakAppsPaused,
                    onToggleEarnServing = viewModel::setCloakEarnServing,
                    onLockLocalOnly = viewModel::lockCloakDesktopToLocalOnly,
                    onPushActiveThread = viewModel::pushActiveThreadToCloakDesktop,
                    onPullTranscript = viewModel::pullCloakTranscript,
                    onOpenScreenshotSearch = {
                        viewModel.refreshScreenshotFolders()
                        backStack.add(RegentsNavKey.ScreenshotSearch)
                    },
                    onUnpair = viewModel::unpairCloakDesktop,
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.InferenceInspector -> state.telemetry?.let { tel ->
                    InferenceInspectorSheet(
                        route = state.preferences.activeRoute,
                        modelId = state.preferences.activeModelId,
                        telemetry = tel,
                        redactionEntries = state.redactionSnapshot,
                        veniceBalance = state.veniceBalance,
                        boundlessGatewayUrl = state.preferences.boundlessGatewayUrl,
                        onRefreshCloudStatus = viewModel::refreshCloudStatus,
                        onDismiss = viewModel::dismissModal,
                    )
                }

                is ActiveModalSheet.Transfer -> {
                    val policy = (modal.mode as? RegentTransferMode.PaymentRequest)?.let {
                        state.agentPolicies[it.request.agentId] ?: state.globalSpendPolicy
                    }
                    RegentTransferSheet(
                        mode = modal.mode,
                        smartAccountUsdc = state.smartAccountUsdc,
                        connectedVaults = state.connectedVaults,
                        agents = state.agents,
                        veniceBalance = state.veniceBalance,
                        applicableSpendPolicy = policy,
                        isSubmitting = state.isSubmittingAction,
                        settlementBurstKey = state.settlementBurstKey,
                        onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                        onOpenFundingForShortfall = { required, reason ->
                            viewModel.openModal(ActiveModalSheet.Funding(RegentFundingMode.Shortfall(required, reason)))
                        },
                        onSendUsdc = { to, amt, memo -> viewModel.sendBaseUsdc(activity, to, amt, memo) },
                        onTopUpVenice = { amt -> viewModel.topUpVeniceX402(activity, amt) },
                        onApprovePaymentRequest = { req -> viewModel.approvePaymentRequest(activity, req) },
                        onDeclinePaymentRequest = viewModel::declinePaymentRequest,
                        onDismiss = viewModel::dismissModal,
                    )
                }

                is ActiveModalSheet.Funding -> RegentFundingSheet(
                    mode = modal.mode,
                    smartAccountAddress = state.smartAccountAddress,
                    buyOptions = state.buyRampOptions,
                    sellOptions = state.sellRampOptions,
                    recentSessions = state.rampSessions,
                    isSubmitting = state.isSubmittingAction,
                    onStartHostedCheckout = { dir, amt, method -> viewModel.startHostedRamp(dir, amt, method) },
                    onSignOfframpTransfer = { ramp -> viewModel.signOfframpTransfer(activity, ramp) },
                    onOpenCoinbaseApp = viewModel::openCoinbaseApp,
                    onOpenReceiveQr = { viewModel.openModal(ActiveModalSheet.ReceiveUsdc) },
                    onDismiss = viewModel::dismissModal,
                )

                is ActiveModalSheet.Approval -> RegentApprovalSheet(
                    target = modal.target,
                    isSubmitting = state.isSubmittingAction,
                    settlementBurstKey = state.settlementBurstKey,
                    onQrDecision = { challenge, approved ->
                        viewModel.submitQrAuthDecision(activity, challenge.challengeId, approved)
                    },
                    onCloakDecision = { app, approved ->
                        viewModel.submitCloakApprovalDecision(activity, app, approved)
                    },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.ReceiveUsdc -> state.smartAccountAddress?.let { addr ->
                    ReceiveUsdcSheet(
                        smartAccountAddress = addr,
                        onShareAddress = { viewModel.shareText("Base USDC Address", it) },
                        onDismiss = viewModel::dismissModal,
                    )
                }

                ActiveModalSheet.ConnectedVaults -> ConnectedVaultsSheet(
                    smartAccountAddress = state.smartAccountAddress,
                    smartAccountUsdc = state.smartAccountUsdc,
                    connectedVaults = state.connectedVaults,
                    cloakWallets = state.cloakWallets,
                    cloakControlStatus = state.cloakControlStatus,
                    hideBalances = state.preferences.privacyState.hideBalances,
                    onRefreshCloakWallets = viewModel::syncCloakWallets,
                    onToggleCloakAppsPaused = viewModel::setCloakAppsPaused,
                    onRefillCloakTarget = viewModel::openCloakRefill,
                    onDismiss = viewModel::dismissModal,
                )

                is ActiveModalSheet.PairAgent -> PairAgentSheet(
                    initialCode = modal.initialCode,
                    generatedCode = state.generatedPairingCode,
                    isBusy = state.isSubmittingAction,
                    onConfirmCode = viewModel::confirmAgentPairingCode,
                    onGenerateCode = viewModel::generateAgentPairingCode,
                    onDismiss = viewModel::dismissModal,
                )

                is ActiveModalSheet.AgentSpendPolicy -> {
                    val policy = modal.agent?.id?.let { state.agentPolicies[it] } ?: state.globalSpendPolicy
                    AgentSpendPolicySheet(
                        agent = modal.agent,
                        currentPolicy = policy,
                        isSaving = state.isSubmittingAction,
                        onSave = viewModel::saveSpendPolicy,
                        onDismiss = viewModel::dismissModal,
                    )
                }

                null -> Unit
            }

            if (state.isAppLocked) {
                RegentPrivacyCurtain(onUnlock = { viewModel.unlockAppWithBiometrics(activity) })
            }
        }
    }
}

@Composable
private fun RegentsMainTopBar(
    title: String,
    privacyState: RegentUniversalPrivacyState,
    isOnline: Boolean,
    accent: Color,
    onOpenCommandPalette: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = title, style = RegentType.Display, color = accent)
            if (privacyState.activeCount > 0) {
                RegentStatusPill(
                    label = if (privacyState.isMasterEnabled) "PRIVACY" else "${privacyState.activeCount}/4",
                    color = RegentColors.Success,
                )
            }
            if (!isOnline) {
                RegentStatusPill(label = "OFFLINE", color = RegentColors.Warning)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onOpenCommandPalette) {
                Icon(Icons.Rounded.Search, contentDescription = "Command palette", tint = RegentColors.Prose)
            }
            IconButton(onClick = onOpenScanner) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Scan Universal QR", tint = accent)
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = RegentColors.Prose)
            }
        }
    }
}

@Composable
private fun RegentsBottomTabBar(
    selectedIndex: Int,
    pendingRequestsCount: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(RegentColors.Bg.copy(alpha = 0.96f))
            .border(1.dp, RegentColors.Border)
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryTabs.forEach { tab ->
            val selected = tab.index == selectedIndex
            val tint = if (selected) tab.chapter.key else RegentColors.TextMuted
            Column(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) tab.chapter.keyTintFill else Color.Transparent)
                    .clickable { onSelect(tab.index) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BadgedBox(
                    badge = {
                        if (tab.index == 3 && pendingRequestsCount > 0) {
                            Badge(containerColor = tab.chapter.key, contentColor = RegentColors.OnAccent) {
                                Text("$pendingRequestsCount")
                            }
                        }
                    }
                ) {
                    Icon(imageVector = tab.icon, contentDescription = tab.title, tint = tint, modifier = Modifier.size(22.dp))
                }
                Text(text = tab.title, style = RegentType.Caption, color = tint)
            }
        }
    }
}
