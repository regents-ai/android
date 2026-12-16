package com.regentslabs.mobile.ui.navigation

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.regentslabs.mobile.BuildConfig
import com.regentslabs.mobile.debug.DebugUiStressToggleBar
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RegentHelpTopic
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.qr.RegentUniversalQR
import com.regentslabs.mobile.data.hardware.NotificationAccessState
import com.regentslabs.mobile.data.hardware.NotificationPromptGuard
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.hardware.RegentsNotificationCoordinator
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.ui.components.CommandPaletteAction
import com.regentslabs.mobile.ui.components.RegentBackdrop
import com.regentslabs.mobile.ui.components.RegentBackdropStyle
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentCommandPaletteSheet
import com.regentslabs.mobile.ui.components.RegentPrivacyCurtain
import com.regentslabs.mobile.ui.features.agents.AddAgentAddressSheet
import com.regentslabs.mobile.ui.features.agents.AgentSpendPolicySheet
import com.regentslabs.mobile.ui.features.agents.AgentsTabScreen
import com.regentslabs.mobile.ui.features.agents.PairAgentSheet
import com.regentslabs.mobile.ui.features.agents.ScreenshotSearchScreen
import com.regentslabs.mobile.ui.features.agents.WritingModelTrainingScreen
import com.regentslabs.mobile.ui.features.auth.RegentsAccountDetailSheet
import com.regentslabs.mobile.ui.features.auth.SignInSheet
import com.regentslabs.mobile.ui.features.chat.ChatTabScreen
import com.regentslabs.mobile.ui.features.chat.CloakControlDeckSheet
import com.regentslabs.mobile.ui.features.chat.CloakMeshModelDetailSheet
import com.regentslabs.mobile.ui.features.chat.InferenceInspectorSheet
import com.regentslabs.mobile.ui.features.chat.ModelPickerSheet
import com.regentslabs.mobile.ui.features.chat.OpenFaceDesktopBrowseSheet
import com.regentslabs.mobile.ui.features.chat.PreSendCloudReviewSheet
import com.regentslabs.mobile.ui.features.chat.SamplingControlsSheet
import com.regentslabs.mobile.ui.features.chat.SentCloudReceiptSheet
import com.regentslabs.mobile.ui.features.chat.ThreadListSheet
import com.regentslabs.mobile.ui.features.cloak.CloakVaultGuardianScreen
import com.regentslabs.mobile.ui.features.help.HelpAndFeedbackSheet
import com.regentslabs.mobile.ui.features.help.RegentHelpButton
import com.regentslabs.mobile.ui.features.help.captureWindowScreenshot
import com.regentslabs.mobile.ui.features.requests.RequestsTabScreen
import com.regentslabs.mobile.ui.features.scanner.UniversalQrScannerSheet
import com.regentslabs.mobile.ui.features.settings.LocalModelControls
import com.regentslabs.mobile.ui.features.settings.SettingsScreen
import com.regentslabs.mobile.ui.features.shared.RegentApprovalSheet
import com.regentslabs.mobile.ui.features.shared.RegentTrioConnectSheet
import com.regentslabs.mobile.ui.features.shared.nearbyComputers
import com.regentslabs.mobile.ui.features.wallet.AztecZkMoneySheet
import com.regentslabs.mobile.ui.features.wallet.ConnectedVaultsSheet
import com.regentslabs.mobile.ui.features.wallet.ReceiveUsdcSheet
import com.regentslabs.mobile.ui.features.wallet.RegentFundingSheet
import com.regentslabs.mobile.ui.features.wallet.RegentTransferSheet
import com.regentslabs.mobile.ui.features.wallet.UnifiedActivityScreen
import com.regentslabs.mobile.ui.features.wallet.WalletTabScreen
import com.regentslabs.mobile.ui.theme.RegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentTheme
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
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
    TabItem(2, "Agents", Icons.Rounded.Memory, RegentChapter.CORAL),
    TabItem(3, "Requests", Icons.Rounded.Notifications, RegentChapter.LILAC),
)

@Composable
fun RegentsRootApp(
    viewModel: RegentsAppViewModel,
    activity: FragmentActivity?,
    onExternalEffect: (RegentsUiEffect.External) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val debugStressPreset by viewModel.debugStressPreset.collectAsStateWithLifecycle()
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

    val activeModelName = state.availableModels
        .firstOrNull { it.id == state.preferences.activeModelId }?.displayName
        ?: state.preferences.activeModelId
    val compactModelTitle = remember(activeModelName) {
        activeModelName.substringBefore(" (").trim().ifBlank { activeModelName }
    }

    val currentHelpTopic = when (currentKey) {
        RegentsNavKey.MainTabs -> when (selectedTabIndex) {
            0 -> RegentHelpTopic.CHAT
            1 -> RegentHelpTopic.WALLET
            2 -> RegentHelpTopic.AGENTS
            else -> RegentHelpTopic.REQUESTS
        }
        RegentsNavKey.Settings -> RegentHelpTopic.SETTINGS
        RegentsNavKey.UnifiedActivity -> RegentHelpTopic.UNIFIED_ACTIVITY
        RegentsNavKey.ScreenshotSearch -> RegentHelpTopic.SCREENSHOT_SEARCH
        RegentsNavKey.WritingTraining -> RegentHelpTopic.WRITING_TRAINING
        RegentsNavKey.GuardianVault -> RegentHelpTopic.GUARDIAN_VAULT
        else -> RegentHelpTopic.CHAT
    }

    var activeHelpOverlay by remember { mutableStateOf<ActiveModalSheet.HelpAndFeedback?>(null) }

    fun openHelpFor(topic: RegentHelpTopic = currentHelpTopic) {
        captureWindowScreenshot(activity) { png ->
            activeHelpOverlay = ActiveModalSheet.HelpAndFeedback(topic = topic, initialScreenPng = png)
        }
    }

    val hasLocalModelInstalled = remember(state.localModelStates) {
        state.localModelStates.any { it.hasUsableFile }
    }

    // Request POST_NOTIFICATIONS contextually only on user-initiated transfers, pairing, or explicit alert opt-ins
    // (never in MainActivity.onCreate(), keeping API 36 cold launch completely prompt-free).
    val coroutineScope = rememberCoroutineScope()
    var notificationRefreshTick by remember { mutableIntStateOf(0) }
    val promptGuard = remember { NotificationPromptGuard() }
    val windowInfo = LocalWindowInfo.current
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        promptGuard.onPause()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        promptGuard.onResume(SystemClock.elapsedRealtime())
        notificationRefreshTick += 1
    }
    var requestedNotificationsThisRun by rememberSaveable { mutableStateOf(false) }
    var promptedNotificationsThisSession by rememberSaveable { mutableStateOf(false) }
    var shownNotificationBlockedHint by rememberSaveable { mutableStateOf(false) }
    val hasRequestedNotificationPermission =
        requestedNotificationsThisRun || state.preferences.notificationPermissionRequested
    val notificationAccessState = remember(
        context,
        activity,
        notificationRefreshTick,
        hasRequestedNotificationPermission,
    ) {
        RegentsNotificationCoordinator.currentAccessState(
            context = context,
            activity = activity,
            hasRequestedPermissionBefore = hasRequestedNotificationPermission,
        )
    }
    val latestNotificationAccessState by rememberUpdatedState(notificationAccessState)
    val latestHasRequestedNotificationPermission by rememberUpdatedState(hasRequestedNotificationPermission)
    LaunchedEffect(windowInfo) {
        snapshotFlow { windowInfo.isWindowFocused }
            .distinctUntilChanged()
            .collect { hasFocus ->
                val wasInFlight = promptGuard.inFlight
                promptGuard.onWindowFocusChanged(hasFocus, SystemClock.elapsedRealtime())
                if (hasFocus) {
                    val stateChanged = RegentsNotificationCoordinator.currentAccessState(
                        context = context,
                        activity = activity,
                        hasRequestedPermissionBefore = latestHasRequestedNotificationPermission,
                    ) != latestNotificationAccessState
                    if (wasInFlight || stateChanged) {
                        notificationRefreshTick += 1
                    }
                }
            }
    }

    fun openNotificationSettings() {
        if (!RegentsNotificationCoordinator.openAppNotificationSettings(context)) {
            Toast.makeText(context, "Open Android Settings to enable notifications for Regents.", Toast.LENGTH_LONG).show()
        }
    }

    fun showNotificationBlockedRecoverySnackbar(force: Boolean = false) {
        if (!force && shownNotificationBlockedHint) return
        shownNotificationBlockedHint = true
        coroutineScope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "Notifications are off. Enable them in Android Settings for progress & approval alerts.",
                actionLabel = "Settings",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                openNotificationSettings()
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        promptGuard.onResultCallback()
        requestedNotificationsThisRun = true
        viewModel.markNotificationPermissionRequested()
        notificationRefreshTick += 1
        if (!granted) {
            val updated = RegentsNotificationCoordinator.currentAccessState(
                context = context,
                activity = activity,
                hasRequestedPermissionBefore = true,
            )
            if (updated == NotificationAccessState.BLOCKED_IN_SETTINGS) {
                showNotificationBlockedRecoverySnackbar(force = true)
            }
        }
    }

    fun requestNotificationsIfNeeded(explicitUserTap: Boolean = false) {
        val nowMs = SystemClock.elapsedRealtime()
        if (promptGuard.isInFlight(nowMs)) return
        val current = RegentsNotificationCoordinator.currentAccessState(
            context = context,
            activity = activity,
            hasRequestedPermissionBefore = hasRequestedNotificationPermission,
        )
        if (current == NotificationAccessState.ENABLED) return
        if (current == NotificationAccessState.BLOCKED_IN_SETTINGS) {
            if (explicitUserTap) {
                openNotificationSettings()
            } else {
                showNotificationBlockedRecoverySnackbar(force = false)
            }
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!explicitUserTap && promptedNotificationsThisSession) return
        val priorPrompted = promptedNotificationsThisSession
        promptedNotificationsThisSession = true
        promptGuard.beginLaunch(nowMs)
        val launched = runCatching {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }.isSuccess
        if (!launched) {
            promptGuard.onLaunchFailed()
            promptedNotificationsThisSession = priorPrompted
        }
    }

    // A picker row can scroll out of composition while Files is open. Keep its target here.
    var importTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = importTarget
        importTarget = null
        val uri = result.data?.data
        if (id != null && result.resultCode == Activity.RESULT_OK && uri != null) {
            requestNotificationsIfNeeded()
            viewModel.importLocalModel(id, uri)
        }
    }
    val pendingModel = state.localModelStates.firstOrNull { it.downloading || it.waitingForWifi }
    val selectedModel = state.localModelStates.firstOrNull {
        state.preferences.activeRoute == InferenceRoute.ON_DEVICE && it.modelId == state.preferences.activeModelId
    }
    val chatTransfer = pendingModel
        ?: selectedModel?.takeIf { it.failure != null || (!it.installed && it.installedBytes > 0) }
        ?: state.localModelStates.firstOrNull { !it.installed && it.installedBytes > 0 }
        ?: state.localModelStates.firstOrNull { it.transferFailure != null }
    val deckModel = pendingModel ?: selectedModel ?: state.localModelStates.firstOrNull { it.installedFailure != null }
        ?: state.localModelStates.firstOrNull { it.failure != null }
        ?: state.localModelStates.firstOrNull { it.hasUsableFile } ?: state.localModelStates.firstOrNull()
    val modelControls: @Composable (String) -> Unit = { id ->
        val transfer = state.localModelStates.firstOrNull { it.modelId == id }
        val descriptor = DefaultModels.curatedModels.firstOrNull { it.id == id }
        val hardware = state.telemetry
        if (transfer != null && descriptor != null && hardware != null) {
            LocalModelControls(
                descriptor = descriptor,
                state = transfer,
                network = state.networkStatus,
                localOnly = state.preferences.privacyState.cloakLocalOnly,
                totalRamGb = hardware.totalRamGb,
                otherTransfer = pendingModel != null && pendingModel.modelId != id,
                onDownload = { modelId, policy ->
                    requestNotificationsIfNeeded()
                    viewModel.downloadLocalModel(modelId, policy)
                },
                onWait = { modelId ->
                    requestNotificationsIfNeeded()
                    viewModel.waitForWifiModelDownload(modelId)
                },
                onCancel = viewModel::cancelLocalModelDownload,
                onCheck = viewModel::checkLocalModel,
                onImport = { modelId ->
                    importTarget = modelId
                    try {
                        importFile.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                        })
                    } catch (_: ActivityNotFoundException) {
                        importTarget = null
                        Toast.makeText(context, "No file picker available.", Toast.LENGTH_LONG).show()
                    }
                },
                onDelete = viewModel::deleteLocalModel,
                onOpenUrl = viewModel::openExternalUrl,
                notificationAccessState = notificationAccessState,
                onOpenNotificationSettings = ::openNotificationSettings,
            )
        }
    }

    val backdropStyle = when {
        currentKey == RegentsNavKey.Settings -> RegentBackdropStyle.GLOWS
        currentKey != RegentsNavKey.MainTabs -> RegentBackdropStyle.PLAIN
        selectedTabIndex == 0 -> {
            if (state.activeThread?.messages.isNullOrEmpty()) RegentBackdropStyle.FIELD else RegentBackdropStyle.PLAIN
        }
        selectedTabIndex == 3 -> {
            if (!state.isSignedIn || (state.paymentRequests.isEmpty() && state.cloakApprovals.isEmpty())) {
                RegentBackdropStyle.FIELD
            } else {
                RegentBackdropStyle.GLOWS
            }
        }
        else -> RegentBackdropStyle.GLOWS
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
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
                    is RegentsUiEffect.External -> onExternalEffect(effect)
                }
            }
        }
    }

    RegentTheme(
        chapter = activeChapter,
        appearance = state.preferences.appearance,
        reduceMotionOverride = state.preferences.reducedMotionOverride,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Launches directly into RootTabView (Chat tab) without a blocking full-screen sign-in gate, matching iOS RegentsMobileApp.swift
            RegentBackdrop(
                chapter = activeChapter,
                style = backdropStyle,
                clearBottom = if (selectedTabIndex == 0) 136.dp else 80.dp,
            )

            Scaffold(
                containerColor = Color.Transparent,
                snackbarHost = {
                    SnackbarHost(snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = RegentColors.Surface,
                            contentColor = RegentColors.Chrome,
                            actionColor = activeChapter.key,
                            shape = RoundedCornerShape(RegentDimens.CardRadius),
                        )
                    }
                },
                topBar = {
                    if (currentKey == RegentsNavKey.MainTabs) {
                        RegentsMainTopBar(
                            selectedTabIndex = selectedTabIndex,
                            modelTitle = compactModelTitle,
                            isSignedIn = state.isSignedIn,
                            hideBalances = state.preferences.privacyState.hideBalances,
                            onOpenThreads = { viewModel.openModal(ActiveModalSheet.ThreadList) },
                            onOpenModelPicker = { viewModel.openModal(ActiveModalSheet.ModelPicker) },
                            onOpenCommandPalette = { viewModel.openModal(ActiveModalSheet.CommandPalette) },
                            onNewChat = viewModel::createNewThread,
                            onOpenCloakDeck = { viewModel.openModal(ActiveModalSheet.CloakControlDeck) },
                            onOpenSampling = { viewModel.openModal(ActiveModalSheet.SamplingControls) },
                            onOpenInspector = { viewModel.openModal(ActiveModalSheet.InferenceInspector) },
                            onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                            onToggleHideBalances = {
                                viewModel.setPrivacySubsystem(
                                    RegentPrivacySubsystem.BALANCE_SHIELD,
                                    !state.preferences.privacyState.hideBalances,
                                )
                            },
                            onOpenPairAgent = { viewModel.openModal(ActiveModalSheet.PairAgent()) },
                            onOpenAddAgentAddress = { viewModel.openModal(ActiveModalSheet.AddAgentAddress) },
                            onOpenGlobalGuardrails = { viewModel.openModal(ActiveModalSheet.AgentSpendPolicy(null)) },
                            onRefreshRequests = {
                                if (!state.isPreviewSession) requestNotificationsIfNeeded()
                                viewModel.refreshAllLiveData()
                            },
                            onOpenSettings = {
                                if (backStack.lastOrNull() != RegentsNavKey.Settings) backStack.add(RegentsNavKey.Settings)
                            },
                            onOpenHelp = { openHelpFor() },
                        )
                    }
                },
                bottomBar = {
                    if (currentKey == RegentsNavKey.MainTabs) {
                        RegentsBottomTabBar(
                            selectedIndex = selectedTabIndex,
                            pendingRequestsCount = if (state.isSignedIn) state.pendingApprovalsCount else 0,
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
                                        modifier = Modifier.consumeWindowInsets(innerPadding),
                                        threads = state.threads,
                                        activeThread = state.activeThread,
                                        composerTextFlow = viewModel.composerText,
                                        streamingOverlayFlow = viewModel.streamingOverlay,
                                        pendingAttachments = state.pendingAttachments,
                                        activeRoute = state.preferences.activeRoute,
                                        activeModelId = state.preferences.activeModelId,
                                        hasModelTransfer = chatTransfer != null,
                                        modelStatus = (chatTransfer ?: selectedModel)?.let { transfer ->
                                            val hardware = state.telemetry ?: return@let null
                                            val model = state.availableModels.firstOrNull {
                                                it.route == InferenceRoute.ON_DEVICE && it.id == transfer.modelId
                                            } ?: return@let null
                                            val status = when {
                                                transfer.downloading || transfer.waitingForWifi -> transfer.statusLabel
                                                transfer.installedFailure != null -> "Replace in Models"
                                                transfer.fromFile && transfer.failure != null -> "Retry import"
                                                transfer.installed && transfer.failure != null -> "Review in Models"
                                                transfer.failure != null -> "Retry in Models"
                                                transfer.installed -> return@let null
                                                transfer.installedBytes > 0 -> transfer.statusLabel
                                                hardware.totalRamGb >= OnDeviceInferenceEngine.requiredTotalRamGb(model) -> "Manage in Models"
                                                else -> return@let null
                                            }
                                            if (chatTransfer == null) "$status · $compactModelTitle"
                                            else "${model.displayName.substringBefore(" (")} · $status"
                                        },
                                        availableRamGb = state.telemetry?.availableRamGb,
                                        hasLocalMemory = state.userMdContent.isNotBlank() || state.memoryMdContent.isNotBlank(),
                                        privacyShieldEnabled = state.preferences.privacyShieldEnabled,
                                        strictModeForcesShield = state.preferences.privacyState.isMasterEnabled,
                                        reviewBeforeCloudSend = state.preferences.reviewBeforeCloudSend,
                                        isStreaming = state.isStreamingChat,
                                        speakingMessageId = state.speakingMessageId,
                                        pairedCloak = state.preferences.pairedCloakDevice,
                                        cloakMeshModels = state.cloakMeshModels,
                                        pendingTripwireHits = state.pendingTripwireHits,
                                        networkStatus = state.networkStatus,
                                        queuedOfflinePrompts = state.queuedOfflinePrompts,
                                        isSignedIn = state.isSignedIn,
                                        hasLocalModelInstalled = hasLocalModelInstalled,
                                        account = state.currentAccount,
                                        discoveredCloakServices = state.discoveredCloakServices,
                                        dismissedTrioSetupGuide = state.preferences.dismissedTrioSetupGuide,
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
                                        onOpenModelPicker = {
                                            viewModel.openModal(
                                                chatTransfer?.let { ActiveModalSheet.ModelTransfer(it.modelId) }
                                                    ?: ActiveModalSheet.ModelPicker,
                                            )
                                        },
                                        onOpenCloakDeck = { viewModel.openModal(ActiveModalSheet.CloakControlDeck) },
                                        onOpenInspector = { viewModel.openModal(ActiveModalSheet.InferenceInspector) },
                                        onOpenSamplingControls = { viewModel.openModal(ActiveModalSheet.SamplingControls) },
                                        onOpenSentReceipt = { receipt ->
                                            viewModel.openModal(ActiveModalSheet.SentCloudReceiptDetail(receipt))
                                        },
                                        onTogglePrivacyShield = viewModel::setPrivacyShieldEnabled,
                                        onSelectCloakMeshModel = viewModel::selectCloakMeshModel,
                                        onSwitchToOnDevice = viewModel::switchToOnDeviceNow,
                                        onRunQueuedLocally = viewModel::runQueuedPromptLocally,
                                        onRemoveQueuedPrompt = viewModel::removeQueuedPrompt,
                                        onOpenTrioSetup = { viewModel.openModal(ActiveModalSheet.TrioSetup) },
                                        onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                                        onDismissTrioCard = { viewModel.setDismissedTrioSetupGuide(dismissed = true, notify = true) },
                                    )

                                    1 -> WalletTabScreen(
                                        isSignedIn = state.isSignedIn,
                                        smartAccountAddress = state.smartAccountAddress,
                                        smartAccountUsdc = state.smartAccountUsdc,
                                        connectedVaults = state.connectedVaults,
                                        agents = state.agents,
                                        pairedCloak = state.preferences.pairedCloakDevice,
                                        cloakWallets = state.cloakWallets,
                                        cloakControlStatus = state.cloakControlStatus,
                                        cloakApprovals = state.cloakApprovals,
                                        veniceBalance = state.veniceBalance,
                                        recentActivity = state.activityFeed,
                                        hideBalances = state.preferences.privacyState.hideBalances,
                                        showExpressFundingBanner = !state.preferences.expressFundingDismissed,
                                        isRefreshing = state.isRefreshing,
                                        settlementBurstKey = state.settlementBurstKey,
                                        networkStatus = state.networkStatus,
                                        walletSnapshotCachedAtMs = state.walletSnapshotCachedAtMs,
                                        onOpenSignIn = { viewModel.openModal(ActiveModalSheet.SignIn) },
                                        onRefresh = viewModel::refreshAllLiveData,
                                        onOpenSend = { viewModel.openModal(ActiveModalSheet.Transfer(RegentTransferMode.DirectSend())) },
                                        onOpenReceive = { viewModel.openModal(ActiveModalSheet.ReceiveUsdc) },
                                        onOpenOnramp = { viewModel.openModal(ActiveModalSheet.Funding(RegentFundingMode.Ramp(RampDirection.BUY))) },
                                        onOpenOfframp = { viewModel.openModal(ActiveModalSheet.Funding(RegentFundingMode.Ramp(RampDirection.SELL))) },
                                        onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                                        onOpenConnectedVaults = { viewModel.openModal(ActiveModalSheet.ConnectedVaults) },
                                        onOpenVeniceTopUp = { viewModel.openModal(ActiveModalSheet.Transfer(RegentTransferMode.VeniceTopUp)) },
                                        onOpenFullActivity = {
                                            if (backStack.lastOrNull() != RegentsNavKey.UnifiedActivity) backStack.add(RegentsNavKey.UnifiedActivity)
                                        },
                                        onOpenCloakHandoff = { viewModel.openModal(ActiveModalSheet.CloakControlDeck) },
                                        onOpenAztecZkMoney = { viewModel.openModal(ActiveModalSheet.AztecZkMoney) },
                                        onOpenGuardian = {
                                            if (backStack.lastOrNull() != RegentsNavKey.GuardianVault) backStack.add(RegentsNavKey.GuardianVault)
                                        },
                                        onToggleCloakAppsPaused = viewModel::setCloakAppsPaused,
                                        onRefillCloakTarget = viewModel::openCloakRefill,
                                        onSelectCloakApproval = { app ->
                                            viewModel.openModal(ActiveModalSheet.Approval(RegentApprovalTarget.CloakRemote(app)))
                                        },
                                        onOpenBaseScanUrl = viewModel::openExternalUrl,
                                        onDismissExpressFunding = viewModel::dismissExpressFundingBanner,
                                    )

                                    2 -> AgentsTabScreen(
                                        isSignedIn = state.isSignedIn,
                                        agents = state.agents,
                                        globalSpendPolicy = state.globalSpendPolicy ?: com.regentslabs.mobile.core.model.RegentSpendPolicy(),
                                        agentPolicies = state.agentPolicies,
                                        pairedCloak = state.preferences.pairedCloakDevice,
                                        writingOrdersCount = state.writingOrders.size,
                                        hideBalances = state.preferences.privacyState.hideBalances,
                                        networkStatus = state.networkStatus,
                                        walletSnapshotCachedAtMs = state.walletSnapshotCachedAtMs,
                                        onOpenSignIn = { viewModel.openModal(ActiveModalSheet.SignIn) },
                                        onOpenPairAgent = { viewModel.openModal(ActiveModalSheet.PairAgent()) },
                                        onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                                        onSendUsdcToAgent = { agent ->
                                            viewModel.openModal(
                                                ActiveModalSheet.Transfer(
                                                    RegentTransferMode.DirectSend(initialRecipient = agent.walletAddress),
                                                ),
                                            )
                                        },
                                        onOpenSpendPolicy = { agent -> viewModel.openModal(ActiveModalSheet.AgentSpendPolicy(agent)) },
                                        onRenameAgent = viewModel::renameAgent,
                                        onToggleAgentPause = viewModel::toggleAgentPause,
                                        onDeleteAgent = viewModel::deleteAgent,
                                        onOpenScreenshotSearch = {
                                            viewModel.refreshScreenshotFolders()
                                            if (backStack.lastOrNull() != RegentsNavKey.ScreenshotSearch) backStack.add(RegentsNavKey.ScreenshotSearch)
                                        },
                                        onOpenWritingTraining = {
                                            viewModel.refreshWritingOrders()
                                            if (backStack.lastOrNull() != RegentsNavKey.WritingTraining) backStack.add(RegentsNavKey.WritingTraining)
                                        },
                                        onOpenCloakOrTrio = {
                                            viewModel.openModal(
                                                if (state.preferences.pairedCloakDevice?.confirmed == true) {
                                                    ActiveModalSheet.CloakControlDeck
                                                } else {
                                                    ActiveModalSheet.TrioSetup
                                                },
                                            )
                                        },
                                    )

                                    else -> RequestsTabScreen(
                                        isSignedIn = state.isSignedIn,
                                        paymentRequests = state.paymentRequests,
                                        cloakApprovals = state.cloakApprovals,
                                        hideBalances = state.preferences.privacyState.hideBalances,
                                        networkStatus = state.networkStatus,
                                        walletSnapshotCachedAtMs = state.walletSnapshotCachedAtMs,
                                        notificationAccessState = notificationAccessState,
                                        onRequestNotificationPermission = { requestNotificationsIfNeeded(explicitUserTap = true) },
                                        onOpenNotificationSettings = ::openNotificationSettings,
                                        onOpenSignIn = { viewModel.openModal(ActiveModalSheet.SignIn) },
                                        onViewAgents = { viewModel.setSelectedTab(2) },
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
                                    isSignedIn = state.isSignedIn,
                                    isPreviewSession = state.isPreviewSession,
                                    preferences = state.preferences,
                                    biometricStatusLabel = BiometricGate.capabilityLabel(context),
                                    hasGuardianBackup = state.cloakGuardianBundle != null || state.hasSealedGuardianBackup,
                                    telemetry = state.telemetry ?: return@entry,
                                    networkStatus = state.networkStatus,
                                    localModelStates = state.localModelStates,
                                    userMdContent = state.userMdContent,
                                    memoryMdContent = state.memoryMdContent,
                                    veniceKeySaved = state.veniceKeySaved,
                                    boundlessKeySaved = state.boundlessKeySaved,
                                    exitDiagnostics = state.exitDiagnostics,
                                    onMasterPrivacyChange = viewModel::setMasterPrivacyEnabled,
                                    onPrivacySubsystemChange = viewModel::setPrivacySubsystem,
                                    onAppearanceChange = viewModel::setAppearance,
                                    onPrivacyShieldChange = viewModel::setPrivacyShieldEnabled,
                                    onReviewCloudChange = viewModel::setReviewBeforeCloudSend,
                                    onBiometricLockChange = viewModel::setBiometricAppLock,
                                    onReduceMotionChange = viewModel::setReduceMotionOverride,
                                    onSaveCustomEntities = viewModel::saveCustomPrivateEntities,
                                    onSaveLocalMemory = viewModel::saveLocalMemoryDoc,
                                    onSaveVeniceKey = viewModel::saveVeniceApiKey,
                                    onSaveBoundlessConfig = viewModel::saveBoundlessConfig,
                                    modelControls = modelControls,
                                    notificationAccessState = notificationAccessState,
                                    onRequestNotificationPermission = { requestNotificationsIfNeeded(explicitUserTap = true) },
                                    onOpenNotificationSettings = ::openNotificationSettings,
                                    onClearDiagnostics = viewModel::clearExitDiagnostics,
                                    onOpenGuardian = {
                                        if (backStack.lastOrNull() != RegentsNavKey.GuardianVault) backStack.add(RegentsNavKey.GuardianVault)
                                    },
                                    onOpenTrioSetup = { viewModel.openModal(ActiveModalSheet.TrioSetup) },
                                    onOpenAccountDetail = { viewModel.openModal(ActiveModalSheet.AccountDetail) },
                                    onOpenSignIn = { viewModel.openModal(ActiveModalSheet.SignIn) },
                                    onSignOut = {
                                        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                                        viewModel.signOut()
                                    },
                                    onOpenHelp = { openHelpFor(RegentHelpTopic.SETTINGS) },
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
                                    onOpenHelp = { openHelpFor(RegentHelpTopic.UNIFIED_ACTIVITY) },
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
                                    onOpenHelp = { openHelpFor(RegentHelpTopic.SCREENSHOT_SEARCH) },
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
                                    onOpenHelp = { openHelpFor(RegentHelpTopic.WRITING_TRAINING) },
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
                                    onOpenHelp = { openHelpFor(RegentHelpTopic.GUARDIAN_VAULT) },
                                    onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                                )
                            }
                        },
                    )
                }
            }

            val guide = state.activeModal == ActiveModalSheet.TrioSetup
            val deck = state.activeModal == ActiveModalSheet.CloakControlDeck
            // The guide scans automatically. The deck waits for a tap. A failed scan can be retried.
            var scanAttempt by rememberSaveable(guide, deck) { mutableIntStateOf(if (guide) 1 else 0) }
            if ((guide || deck) && scanAttempt > 0 && !state.isAppLocked && state.preferences.pairedCloakDevice == null) {
                LifecycleStartEffect(viewModel, scanAttempt) {
                    viewModel.startLanDiscovery()
                    onStopOrDispose { viewModel.stopLanDiscovery() }
                }
            }
            val nearby: LazyListScope.() -> Unit = {
                nearbyComputers(
                    computers = if (state.isScanningLan && scanAttempt > 0) state.discoveredCloakServices else emptyList(),
                    scanning = state.isScanningLan,
                    requested = scanAttempt > 0,
                    onToggleScan = { scanAttempt = if (state.isScanningLan) 0 else scanAttempt + 1 },
                    onSelect = viewModel::selectDiscoveredComputer,
                )
            }

            // Coordinated Single Modal Sheet Host
            when (val modal = state.activeModal) {
                ActiveModalSheet.SignIn -> SignInSheet(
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
                    onOpenHelp = { openHelpFor(RegentHelpTopic.SIGN_IN) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.ThreadList -> ThreadListSheet(
                    threads = state.threads,
                    activeThreadId = state.activeThread?.id,
                    onSelectThread = viewModel::selectThread,
                    onNewThread = viewModel::createNewThread,
                    onDeleteThread = viewModel::deleteThread,
                    onOpenHelp = { openHelpFor(RegentHelpTopic.CHAT) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.UniversalScanner, is ActiveModalSheet.ScanCloak -> if (!state.isAppLocked) key(modal) {
                    UniversalQrScannerSheet(
                        targetComputer = (modal as? ActiveModalSheet.ScanCloak)?.computer,
                        onPayloadScanned = { payload ->
                            val parsed = RegentUniversalQR.parse(payload)
                            if (parsed is RegentUniversalQR.Payload.CloakPairing ||
                                parsed is RegentUniversalQR.Payload.AgentPairing
                            ) {
                                requestNotificationsIfNeeded()
                            }
                            viewModel.handleScannerResult(modal, payload)
                        },
                        onOpenHelp = { openHelpFor(RegentHelpTopic.TRIO_SETUP) },
                        onDismiss = viewModel::dismissModal,
                    )
                }

                ActiveModalSheet.CommandPalette -> RegentCommandPaletteSheet(
                    actions = buildList {
                        add(CommandPaletteAction("scan", "Scan Universal QR", "Sign in, pair Cloak/agents, or pay Base USDC", "Action", Icons.Rounded.QrCodeScanner) {
                            viewModel.openModal(ActiveModalSheet.UniversalScanner)
                        })
                        add(CommandPaletteAction("send", "Send Base USDC", "Slide-to-Sign ERC-20 transfer on Base 8453", "Wallet", Icons.Rounded.Payments) {
                            if (state.isSignedIn) {
                                viewModel.openModal(ActiveModalSheet.Transfer(RegentTransferMode.DirectSend()))
                            } else {
                                viewModel.openModal(ActiveModalSheet.SignIn)
                            }
                        })
                        add(CommandPaletteAction("trio", "Connect Phone, Desktop & Web", "3-step guide to pair Cloak Desktop and regents.sh", "Guide", Icons.Rounded.Devices) {
                            viewModel.openModal(ActiveModalSheet.TrioSetup)
                        })
                        add(CommandPaletteAction("sampling", "Sampling & Security Rail", "Temperature, presets, system prompt & guarantees", "Chat", Icons.Rounded.Tune) {
                            viewModel.openModal(ActiveModalSheet.SamplingControls)
                        })
                        add(CommandPaletteAction("cloak", "Cloak Control Deck", "Pair desktop, push/pull threads & LAN scan", "Cloak", Icons.Rounded.Computer) {
                            viewModel.openModal(ActiveModalSheet.CloakControlDeck)
                        })
                        add(CommandPaletteAction("aztec", "Aztec · zk.money (Revolut)", "Preview Revolut zkTLS private funding & shielded notes", "Wallet", Icons.Rounded.Shield) {
                            viewModel.openModal(ActiveModalSheet.AztecZkMoney)
                        })
                        add(CommandPaletteAction("screenshots", "Cloak Screenshot Search", "Search local desktop screenshots privately", "Cloak", Icons.Rounded.ImageSearch) {
                            viewModel.refreshScreenshotFolders()
                            if (backStack.lastOrNull() != RegentsNavKey.ScreenshotSearch) backStack.add(RegentsNavKey.ScreenshotSearch)
                        })
                        add(CommandPaletteAction("guardian", "Cloak Vault Guardian", "Verify, sync & export .cloakvault QR offline", "Security", Icons.Rounded.Shield) {
                            if (backStack.lastOrNull() != RegentsNavKey.GuardianVault) backStack.add(RegentsNavKey.GuardianVault)
                        })
                        add(CommandPaletteAction("settings", "Settings & Privacy", "4-shield Privacy Mode, Keystore keys & memory", "System", Icons.Rounded.Settings) {
                            if (backStack.lastOrNull() != RegentsNavKey.Settings) backStack.add(RegentsNavKey.Settings)
                        })
                        add(CommandPaletteAction("help", "Help & Send Feedback", "Guide for this view + direct feedback & screenshot", "System", Icons.AutoMirrored.Rounded.HelpOutline) {
                            openHelpFor()
                        })
                    },
                    onOpenHelp = { openHelpFor(RegentHelpTopic.CHAT) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.ModelPicker, is ActiveModalSheet.ModelTransfer -> state.telemetry?.let { tel ->
                    ModelPickerSheet(
                        transferModelId = (modal as? ActiveModalSheet.ModelTransfer)?.modelId,
                        modelControls = modelControls,
                        models = state.availableModels,
                        cloakMeshModels = state.cloakMeshModels,
                        activeRoute = state.preferences.activeRoute,
                        activeModelId = state.preferences.activeModelId,
                        pairedCloak = state.preferences.pairedCloakDevice,
                        telemetry = tel,
                        veniceConfigured = state.veniceKeySaved,
                        supportsOpenFaceBrowse = state.supportsOpenFaceBrowse,
                        onSelect = viewModel::setActiveRouteAndModel,
                        onInspectMeshModel = { meshModel ->
                            viewModel.openModal(ActiveModalSheet.CloakMeshModelDetail(meshModel))
                        },
                        onOpenOpenFaceBrowse = {
                            viewModel.openModal(ActiveModalSheet.OpenFaceDesktopBrowse)
                        },
                        onOpenHelp = { openHelpFor(RegentHelpTopic.MODEL_PICKER) },
                        onDismiss = viewModel::dismissModal,
                    )
                }

                is ActiveModalSheet.CloakMeshModelDetail -> CloakMeshModelDetailSheet(
                    model = modal.model,
                    pairedCloak = state.preferences.pairedCloakDevice,
                    isSelected = state.preferences.activeRoute == InferenceRoute.CLOAK_DESKTOP &&
                        state.preferences.activeModelId == modal.model.id,
                    onSelectModel = viewModel::selectCloakMeshModel,
                    onCopyValue = { label, _ -> viewModel.postSnackbar("Copied $label") },
                    onOpenHelp = { openHelpFor(RegentHelpTopic.MODEL_PICKER) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.OpenFaceDesktopBrowse -> OpenFaceDesktopBrowseSheet(
                    pairedCloak = state.preferences.pairedCloakDevice,
                    connectionsPolicy = state.preferences.privacyState.allowedConnectionsPolicy,
                    discoverResponse = state.openFaceDiscoverResponse,
                    isLoading = state.openFaceDiscoverLoading,
                    errorMessage = state.openFaceDiscoverError,
                    isUnsupported = state.openFaceDiscoverUnsupported,
                    needsRebrowse = state.openFaceNeedsRebrowse,
                    stagingModelIds = state.openFaceStagingModelIds,
                    stagedMessages = state.openFaceStagedMessages,
                    onSearch = viewModel::discoverOpenFaceModels,
                    onStageModel = viewModel::stageOpenFaceModel,
                    onOpenHelp = { openHelpFor(RegentHelpTopic.MODEL_PICKER) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.AztecZkMoney -> AztecZkMoneySheet(
                    pairedCloak = state.preferences.pairedCloakDevice,
                    aztecSummary = state.cloakWallets?.aztec,
                    supportsLiveAztecZkTls = state.supportsAztecZkTls,
                    connectionsPolicy = state.preferences.privacyState.allowedConnectionsPolicy,
                    hideBalances = state.preferences.privacyState.hideBalances,
                    handoffs = state.aztecHandoffs,
                    activeHandoff = state.activeAztecHandoff,
                    isLoading = state.aztecHandoffLoading,
                    errorMessage = state.aztecHandoffError,
                    proofBusy = state.aztecProofBusy,
                    verifiedProof = state.aztecVerifiedProof,
                    proofErrors = state.aztecProofErrors,
                    onRefresh = viewModel::refreshAztecHandoffs,
                    onPrepareIntent = viewModel::prepareAztecRevolutIntent,
                    onSelectHandoff = viewModel::selectAztecHandoff,
                    onClearActiveHandoff = viewModel::clearActiveAztecHandoff,
                    onMarkRevolutInitiated = viewModel::markAztecRevolutPaymentInitiated,
                    onVerifyLocalProof = viewModel::verifyLocalAztecZkTlsProof,
                    onSubmitProofForApproval = viewModel::submitVerifiedAztecProof,
                    onOpenRevolutPayUrl = viewModel::openExternalUrl,
                    onCopyValue = { label, _ -> viewModel.postSnackbar("Copied $label") },
                    onOpenHelp = { openHelpFor(RegentHelpTopic.AZTEC_ZKMONEY) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.SamplingControls -> SamplingControlsSheet(
                    parameters = state.preferences.inferenceParameters,
                    selectedPresetId = state.preferences.systemPromptPresetId,
                    guarantees = state.activeGuarantees,
                    onUpdateParameters = viewModel::updateInferenceParameters,
                    onSelectSystemPreset = viewModel::selectSystemPromptPreset,
                    onOpenHelp = { openHelpFor(RegentHelpTopic.CHAT) },
                    onDismiss = viewModel::dismissModal,
                )

                is ActiveModalSheet.PreSendCloudReview -> PreSendCloudReviewSheet(
                    prepared = modal.prepared,
                    onApproveAndSend = viewModel::approveReviewedCloudSend,
                    onOpenHelp = { openHelpFor(RegentHelpTopic.CHAT) },
                    onDismiss = viewModel::dismissModal,
                )

                is ActiveModalSheet.SentCloudReceiptDetail -> SentCloudReceiptSheet(
                    receipt = modal.receipt,
                    onOpenHelp = { openHelpFor(RegentHelpTopic.CHAT) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.CloakControlDeck -> CloakControlDeckSheet(
                    localModel = {
                        deckModel?.let { transfer ->
                            val model = DefaultModels.curatedModels.firstOrNull { it.id == transfer.modelId } ?: return@let
                            RegentCard {
                                Text("On this phone · ${model.displayName}", style = RegentType.SemiBold)
                                modelControls(transfer.modelId)
                            }
                        }
                    },
                    pairedDevice = state.preferences.pairedCloakDevice,
                    controlStatus = state.cloakControlStatus,
                    lockdownDeliveryState = state.cloakLockdownState,
                    lockdownNote = state.cloakLockdownNote,
                    meshModels = state.cloakMeshModels,
                    activeRoute = state.preferences.activeRoute,
                    activeModelId = state.preferences.activeModelId,
                    nearbyComputers = nearby,
                    isBusy = state.isSubmittingAction,
                    incomingTranscripts = state.incomingCloakTranscripts,
                    canPushActiveThread = state.activeThread?.messages?.isNotEmpty() == true,
                    onPairViaQr = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                    onCheckPairing = { device ->
                        requestNotificationsIfNeeded()
                        viewModel.cloakStore.refreshCompanionState(device)
                    },
                    onPastePairingLink = { raw ->
                        val parsed = RegentUniversalQR.parse(raw)
                        if (parsed is RegentUniversalQR.Payload.CloakPairing ||
                            parsed is RegentUniversalQR.Payload.AgentPairing
                        ) {
                            requestNotificationsIfNeeded()
                        }
                        viewModel.handleQrOrDeepLink(raw)
                    },
                    onOpenTrioSetup = { viewModel.openModal(ActiveModalSheet.TrioSetup) },
                    onSyncWallets = viewModel::syncCloakWallets,
                    onSyncGuardian = { viewModel.syncCloakGuardianVault(activity) },
                    onRefreshModels = viewModel::refreshCloakModels,
                    onSelectMeshModel = viewModel::selectCloakMeshModel,
                    supportsOpenFaceBrowse = state.supportsOpenFaceBrowse,
                    onOpenOpenFaceBrowse = {
                        viewModel.openModal(ActiveModalSheet.OpenFaceDesktopBrowse)
                    },
                    onOpenAztecZkMoney = {
                        viewModel.openModal(ActiveModalSheet.AztecZkMoney)
                    },
                    onToggleAppsPaused = viewModel::setCloakAppsPaused,
                    onToggleEarnServing = viewModel::setCloakEarnServing,
                    onLockLocalOnly = viewModel::lockCloakDesktopToLocalOnly,
                    onPushActiveThread = viewModel::pushActiveThreadToCloakDesktop,
                    onPullTranscript = viewModel::pullCloakTranscript,
                    onOpenScreenshotSearch = {
                        viewModel.refreshScreenshotFolders()
                        if (backStack.lastOrNull() != RegentsNavKey.ScreenshotSearch) backStack.add(RegentsNavKey.ScreenshotSearch)
                    },
                    onUnpair = viewModel::unpairCloakDesktop,
                    notificationAccessState = notificationAccessState,
                    onRequestNotificationPermission = { requestNotificationsIfNeeded(explicitUserTap = true) },
                    onOpenNotificationSettings = ::openNotificationSettings,
                    onOpenHelp = { openHelpFor(RegentHelpTopic.CONTROL_DECK) },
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
                        onOpenHelp = { openHelpFor(RegentHelpTopic.CONTROL_DECK) },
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
                        onOpenHelp = { openHelpFor(RegentHelpTopic.TRANSFER) },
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
                    onOpenHelp = { openHelpFor(RegentHelpTopic.FUNDING) },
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
                    onOpenHelp = { openHelpFor(RegentHelpTopic.APPROVAL) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.ReceiveUsdc -> state.smartAccountAddress?.let { addr ->
                    ReceiveUsdcSheet(
                        smartAccountAddress = addr,
                        onShareAddress = { viewModel.shareText("Base USDC Address", it) },
                        onOpenHelp = { openHelpFor(RegentHelpTopic.WALLET) },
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
                    onOpenHelp = { openHelpFor(RegentHelpTopic.CONNECTED_VAULTS) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.TrioSetup -> RegentTrioConnectSheet(
                    isSignedIn = state.isSignedIn,
                    smartAccountAddress = state.smartAccountAddress,
                    hasLocalModelInstalled = hasLocalModelInstalled,
                    pairedCloak = state.preferences.pairedCloakDevice,
                    account = state.currentAccount,
                    nearbyComputers = nearby,
                    dismissedCard = state.preferences.dismissedTrioSetupGuide,
                    onOpenScanner = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                    onOpenControlDeck = { viewModel.openModal(ActiveModalSheet.CloakControlDeck) },
                    onOpenSignIn = { viewModel.openModal(ActiveModalSheet.SignIn) },
                    onOpenSettings = {
                        viewModel.dismissModal()
                        if (backStack.lastOrNull() != RegentsNavKey.Settings) backStack.add(RegentsNavKey.Settings)
                    },
                    onOpenUrl = viewModel::openExternalUrl,
                    onSetDismissedCard = { dismissed ->
                        viewModel.setDismissedTrioSetupGuide(dismissed = dismissed, notify = !dismissed)
                    },
                    onOpenHelp = { openHelpFor(RegentHelpTopic.TRIO_SETUP) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.AccountDetail -> {
                    LaunchedEffect(Unit) { viewModel.refreshTechtreeUpliftOrders() }
                    RegentsAccountDetailSheet(
                        account = state.currentAccount,
                        upliftOrders = state.techtreeUpliftOrders,
                        isLoadingUpliftOrders = state.isLoadingTechtreeUpliftOrders,
                        downloadingOrderId = state.downloadingTechtreeOrderId,
                        downloadedOrderPaths = state.downloadedTechtreeOrderPaths,
                        upliftError = state.techtreeUpliftError,
                        onRefreshUpliftOrders = viewModel::refreshTechtreeUpliftOrders,
                        onDownloadUpliftPackage = viewModel::downloadTechtreeUpliftPackage,
                        onScanQr = { viewModel.openModal(ActiveModalSheet.UniversalScanner) },
                        onOpenHelp = { openHelpFor(RegentHelpTopic.ACCOUNT_CARD) },
                        onDismiss = viewModel::dismissModal,
                    )
                }

                is ActiveModalSheet.PairAgent -> PairAgentSheet(
                    initialCode = modal.initialCode,
                    generatedCode = state.generatedPairingCode,
                    pairingStatus = state.pairingCodeStatus,
                    isBusy = state.isSubmittingAction,
                    onConfirmCode = { code ->
                        requestNotificationsIfNeeded()
                        viewModel.confirmAgentPairingCode(code)
                    },
                    onGenerateCode = { name, kind ->
                        requestNotificationsIfNeeded()
                        viewModel.generateAgentPairingCode(name, kind)
                    },
                    onDiscardCode = viewModel::discardActivePairingCode,
                    onOpenUrl = viewModel::openExternalUrl,
                    onOpenHelp = { openHelpFor(RegentHelpTopic.AGENTS) },
                    onDismiss = viewModel::dismissModal,
                )

                ActiveModalSheet.AddAgentAddress -> AddAgentAddressSheet(
                    isBusy = state.isSubmittingAction,
                    onAddAgent = viewModel::addAgentAddress,
                    onOpenHelp = { openHelpFor(RegentHelpTopic.AGENTS) },
                    onDismiss = viewModel::dismissModal,
                )

                is ActiveModalSheet.AgentSpendPolicy -> {
                    val policy = modal.agent?.id?.let { state.agentPolicies[it] }
                        ?: state.globalSpendPolicy
                        ?: com.regentslabs.mobile.core.model.RegentSpendPolicy()
                    AgentSpendPolicySheet(
                        agent = modal.agent,
                        currentPolicy = policy,
                        isSaving = state.isSubmittingAction,
                        onSave = viewModel::saveSpendPolicy,
                        onOpenHelp = { openHelpFor(RegentHelpTopic.SPEND_POLICY) },
                        onDismiss = viewModel::dismissModal,
                    )
                }

                is ActiveModalSheet.HelpAndFeedback -> HelpAndFeedbackSheet(
                    topic = modal.topic,
                    initialScreenPng = modal.initialScreenPng,
                    isOnline = state.networkStatus.isOnline,
                    isLocalOnly = state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY,
                    hideBalances = state.preferences.privacyState.hideBalances,
                    onSubmitFeedback = viewModel::submitFeedback,
                    onOpenUrl = viewModel::openExternalUrl,
                    onOpenTrioSetup = { viewModel.openModal(ActiveModalSheet.TrioSetup) },
                    onDismiss = viewModel::dismissModal,
                )

                null -> Unit
            }

            // Independent Help & Feedback sheet overlay — stacks cleanly above any active modal sheet
            // without dismissing underlying form state (1:1 with iOS Build 24 .sheet(item: $router.helpPresentation))
            activeHelpOverlay?.let { help ->
                HelpAndFeedbackSheet(
                    topic = help.topic,
                    initialScreenPng = help.initialScreenPng,
                    isOnline = state.networkStatus.isOnline,
                    isLocalOnly = state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY,
                    hideBalances = state.preferences.privacyState.hideBalances,
                    onSubmitFeedback = viewModel::submitFeedback,
                    onOpenUrl = viewModel::openExternalUrl,
                    onOpenTrioSetup = {
                        activeHelpOverlay = null
                        viewModel.openModal(ActiveModalSheet.TrioSetup)
                    },
                    onDismiss = { activeHelpOverlay = null },
                )
            }

            if (state.isAppLocked) {
                // M7: Full-screen Dialog window covers open ModalBottomSheets and isolates TalkBack/accessibility focus.
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = {},
                    properties = androidx.compose.ui.window.DialogProperties(
                        usePlatformDefaultWidth = false,
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                        decorFitsSystemWindows = false,
                    ),
                ) {
                    RegentPrivacyCurtain(onUnlock = { viewModel.unlockAppWithBiometrics(activity) })
                }
            }

            if (BuildConfig.DEBUG) {
                DebugUiStressToggleBar(
                    selected = debugStressPreset,
                    onSelect = viewModel::setDebugStressPreset,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = if (currentKey == RegentsNavKey.MainTabs) 70.dp else 14.dp),
                )
            }
        }
    }
}

/**
 * Contextual inline navigation bar matching iOS `UINavigationBar` per tab:
 * - Chat: sidebar threads icon | centered `RegentScrim` model picker capsule | `⋯` actions menu
 * - Wallet: QR scanner icon | centered `"Base Wallet"` | balance hide/show eye + Settings gear
 * - Agents: centered `"Agents"` | `+` pair/scan menu
 * - Requests: centered `"Requests"` | refresh icon
 */
@Composable
private fun RegentsMainTopBar(
    selectedTabIndex: Int,
    modelTitle: String,
    isSignedIn: Boolean,
    hideBalances: Boolean,
    onOpenThreads: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenCommandPalette: () -> Unit,
    onNewChat: () -> Unit,
    onOpenCloakDeck: () -> Unit,
    onOpenSampling: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenScanner: () -> Unit,
    onToggleHideBalances: () -> Unit,
    onOpenPairAgent: () -> Unit,
    onOpenAddAgentAddress: () -> Unit,
    onOpenGlobalGuardrails: () -> Unit,
    onRefreshRequests: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHelp: () -> Unit,
) {
    var chatMenuExpanded by remember { mutableStateOf(false) }
    var agentMenuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(52.dp)
            .padding(horizontal = 8.dp),
    ) {
        // Leading slot (every tab keeps the compact `?` help button near the top-left)
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (selectedTabIndex) {
                0 -> IconButton(onClick = onOpenThreads, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Menu, contentDescription = "Chat threads", tint = RegentColors.Chrome)
                }
                1 -> IconButton(onClick = onOpenScanner, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Scan Universal QR", tint = RegentColors.Chrome)
                }
            }
            RegentHelpButton(onClick = onOpenHelp)
        }

        // Center slot
        Box(modifier = Modifier.align(Alignment.Center)) {
            when (selectedTabIndex) {
                0 -> Row(
                    modifier = Modifier
                        // Leave both 40 dp leading controls reachable when the model name grows.
                        .padding(horizontal = 80.dp)
                        .widthIn(max = 196.dp)
                        .clip(CircleShape)
                        .background(RegentColors.Surface)
                        .border(1.dp, RegentColors.CardBorder, CircleShape)
                        .clickable(onClick = onOpenModelPicker)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = modelTitle,
                        style = RegentType.ModelPill,
                        color = RegentColors.Chrome,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Choose model",
                        tint = RegentColors.Chrome,
                        modifier = Modifier.size(16.dp),
                    )
                }
                1 -> Text("Base Wallet", style = RegentType.NavTitle, color = RegentColors.Chrome)
                2 -> Text("Agents", style = RegentType.NavTitle, color = RegentColors.Chrome)
                else -> Text("Requests", style = RegentType.NavTitle, color = RegentColors.Chrome)
            }
        }

        // Trailing slot
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (selectedTabIndex) {
                0 -> Box {
                    IconButton(onClick = { chatMenuExpanded = true }) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "Chat actions", tint = RegentColors.Chrome)
                    }
                    DropdownMenu(
                        expanded = chatMenuExpanded,
                        onDismissRequest = { chatMenuExpanded = false },
                        modifier = Modifier.background(RegentColors.Surface),
                    ) {
                        DropdownMenuItem(
                            text = { Text("Quick Actions", style = RegentType.Body14, color = RegentColors.Chrome) },
                            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                            onClick = { chatMenuExpanded = false; onOpenCommandPalette() },
                        )
                        DropdownMenuItem(
                            text = { Text("New Chat", style = RegentType.Body14, color = RegentColors.Chrome) },
                            leadingIcon = { Icon(Icons.Rounded.Add, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                            onClick = { chatMenuExpanded = false; onNewChat() },
                        )
                        DropdownMenuItem(
                            text = { Text("Cloak Control Deck", style = RegentType.Body14, color = RegentColors.Chrome) },
                            leadingIcon = { Icon(Icons.Rounded.Computer, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                            onClick = { chatMenuExpanded = false; onOpenCloakDeck() },
                        )
                        DropdownMenuItem(
                            text = { Text("Sampling & Prompt", style = RegentType.Body14, color = RegentColors.Chrome) },
                            leadingIcon = { Icon(Icons.Rounded.Tune, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                            onClick = { chatMenuExpanded = false; onOpenSampling() },
                        )
                        DropdownMenuItem(
                            text = { Text("Settings", style = RegentType.Body14, color = RegentColors.Chrome) },
                            leadingIcon = { Icon(Icons.Rounded.Settings, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                            onClick = { chatMenuExpanded = false; onOpenSettings() },
                        )
                    }
                }

                1 -> {
                    if (isSignedIn) {
                        IconButton(onClick = onToggleHideBalances) {
                            Icon(
                                imageVector = if (hideBalances) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (hideBalances) "Show balances" else "Hide balances",
                                tint = RegentColors.Chrome,
                            )
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = RegentColors.Chrome)
                    }
                }

                2 -> if (isSignedIn) {
                    Box {
                        IconButton(onClick = { agentMenuExpanded = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add or pair agent", tint = RegentColors.Chrome)
                        }
                        DropdownMenu(
                            expanded = agentMenuExpanded,
                            onDismissRequest = { agentMenuExpanded = false },
                            modifier = Modifier.background(RegentColors.Surface),
                        ) {
                            DropdownMenuItem(
                                text = { Text("Pair Agent (SIWA Code)", style = RegentType.Body14, color = RegentColors.Chrome) },
                                leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                                onClick = { agentMenuExpanded = false; onOpenPairAgent() },
                            )
                            DropdownMenuItem(
                                text = { Text("Add Address Only", style = RegentType.Body14, color = RegentColors.Chrome) },
                                leadingIcon = { Icon(Icons.Rounded.Add, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                                onClick = { agentMenuExpanded = false; onOpenAddAgentAddress() },
                            )
                            DropdownMenuItem(
                                text = { Text("Scan QR", style = RegentType.Body14, color = RegentColors.Chrome) },
                                leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                                onClick = { agentMenuExpanded = false; onOpenScanner() },
                            )
                            DropdownMenuItem(
                                text = { Text("Spend Guardrails", style = RegentType.Body14, color = RegentColors.Chrome) },
                                leadingIcon = { Icon(Icons.Rounded.Speed, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                                onClick = { agentMenuExpanded = false; onOpenGlobalGuardrails() },
                            )
                        }
                    }
                }

                else -> if (isSignedIn) {
                    IconButton(onClick = onRefreshRequests) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh requests", tint = RegentColors.Chrome)
                    }
                }
            }
        }
    }
}

/**
 * Clean iOS-style dark translucent tab bar: single hairline top rule, no chunky pill highlight boxes,
 * icon + 11sp label tinted with the tab's chapter accent when active.
 */
@Composable
private fun RegentsBottomTabBar(
    selectedIndex: Int,
    pendingRequestsCount: Int,
    onSelect: (Int) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    val tabLabelFontSize = when {
        fontScale >= 1.8f -> 9.sp
        fontScale >= 1.4f -> 10.sp
        else -> 11.sp
    }
    val badgeLabel = when {
        pendingRequestsCount > 99 -> "99+"
        else -> "$pendingRequestsCount"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(RegentColors.Surface.copy(alpha = 0.97f))
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = 1.dp, color = RegentColors.Border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrimaryTabs.forEach { tab ->
                val selected = tab.index == selectedIndex
                val tint = if (selected) tab.chapter.key else RegentColors.TextMuted
                val interactionSource = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onSelect(tab.index) },
                        )
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    BadgedBox(
                        modifier = Modifier.padding(top = 4.dp),
                        badge = {
                            if (tab.index == 3 && pendingRequestsCount > 0) {
                                Badge(containerColor = tab.chapter.key, contentColor = RegentColors.OnAccent) {
                                    Text(
                                        text = badgeLabel,
                                        fontSize = if (fontScale >= 1.5f) 8.sp else 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.title,
                            tint = tint,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Text(
                        text = tab.title,
                        style = RegentType.Medium.copy(fontSize = tabLabelFontSize),
                        color = tint,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
