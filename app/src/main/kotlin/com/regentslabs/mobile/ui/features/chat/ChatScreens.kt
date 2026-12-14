package com.regentslabs.mobile.ui.features.chat

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.ChatMessage
import com.regentslabs.mobile.core.model.ChatRole
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloudSpriteMachine
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.QueuedOfflinePrompt
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.RegentsMachineDirectory
import com.regentslabs.mobile.core.model.SentCloudReceipt
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.core.security.SecretTripwire
import com.regentslabs.mobile.data.hardware.DeviceTelemetry
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.data.hardware.NotificationAccessState
import com.regentslabs.mobile.data.network.DiscoveredCloakService
import com.regentslabs.mobile.ui.components.LiveTokenPulseView
import com.regentslabs.mobile.ui.components.RegentActionDisc
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentDivider
import com.regentslabs.mobile.ui.components.RegentDividerTone
import com.regentslabs.mobile.ui.components.RegentEmblem
import com.regentslabs.mobile.ui.components.RegentHairlineList
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentNotificationRecoveryNotice
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.components.YukonMatrixGrid
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.components.YukonRadarRing
import com.regentslabs.mobile.ui.components.YukonSteppedFrontierCurve
import com.regentslabs.mobile.ui.components.formatCount
import com.regentslabs.mobile.ui.components.middleTruncateFileName
import com.regentslabs.mobile.ui.theme.YukonTileTone
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.features.shared.RegentTrioSetupCard
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import com.regentslabs.mobile.viewmodel.StreamingMessageOverlay
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

@Composable
fun ChatTabScreen(
    threads: List<ChatThread>,
    activeThread: ChatThread?,
    composerTextFlow: StateFlow<String>,
    streamingOverlayFlow: StateFlow<StreamingMessageOverlay?>,
    pendingAttachments: List<ChatAttachment>,
    activeRoute: InferenceRoute,
    modifier: Modifier = Modifier,
    activeModelId: String = "",
    activeModelName: String,
    modelStatus: String? = null,
    availableRamGb: Double? = null,
    hasLocalMemory: Boolean = false,
    privacyShieldEnabled: Boolean,
    strictModeForcesShield: Boolean,
    reviewBeforeCloudSend: Boolean,
    isStreaming: Boolean,
    speakingMessageId: String?,
    pairedCloak: CloakPairedDevice?,
    cloakMeshModels: List<CloakMeshModel> = emptyList(),
    pendingTripwireHits: List<SecretTripwire.TripwireHit>?,
    networkStatus: NetworkMonitor.Status = NetworkMonitor.Status(),
    queuedOfflinePrompts: List<QueuedOfflinePrompt> = emptyList(),
    isSignedIn: Boolean = false,
    hasLocalModelInstalled: Boolean = false,
    account: RegentsAccountSummary = RegentsAccountSummary(),
    discoveredCloakServices: List<DiscoveredCloakService> = emptyList(),
    dismissedTrioSetupGuide: Boolean = false,
    onComposerChange: (String) -> Unit,
    onSelectThread: (String) -> Unit,
    onNewThread: () -> Unit,
    onDeleteThread: (String) -> Unit,
    onSendPrompt: () -> Unit,
    onConfirmTripwireOverride: () -> Unit,
    onDismissTripwire: () -> Unit,
    onStopStreaming: () -> Unit,
    onAttachDocument: (Uri) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onToggleReadAloud: (String, String) -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenCloakDeck: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenSamplingControls: () -> Unit,
    onOpenSentReceipt: (SentCloudReceipt) -> Unit,
    onTogglePrivacyShield: (Boolean) -> Unit,
    onSelectCloakMeshModel: (String?) -> Unit = {},
    onSwitchToOnDevice: () -> Unit = {},
    onRunQueuedLocally: (String) -> Unit = {},
    onRemoveQueuedPrompt: (String) -> Unit = {},
    onOpenTrioSetup: () -> Unit = {},
    onOpenScanner: () -> Unit = {},
    onDismissTrioCard: () -> Unit = {},
) {
    val chapter = LocalRegentChapter.current
    val isShortViewport = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height - WindowInsets.ime.getBottom(this) < 480.dp.roundToPx()
    }
    val listState = rememberLazyListState()
    val streamingOverlay by streamingOverlayFlow.collectAsStateWithLifecycle()
    val messages = activeThread?.messages.orEmpty()
    val isLocalRoute = !activeRoute.isCloud

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onAttachDocument(uri)
    }

    val lastStreamLen = if (streamingOverlay?.threadId == activeThread?.id) {
        streamingOverlay?.content?.length ?: 0
    } else {
        messages.lastOrNull()?.content?.length ?: 0
    }
    LaunchedEffect(messages.size, lastStreamLen) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    if (!pendingTripwireHits.isNullOrEmpty()) {
        AlertDialog(
            onDismissRequest = onDismissTripwire,
            containerColor = RegentColors.Surface,
            titleContentColor = RegentColors.Chrome,
            textContentColor = RegentColors.Prose,
            title = { Text("Secret detected before cloud send", style = RegentType.Title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Regents Secret Tripwire paused this cloud prompt because it appears to contain sensitive credentials:",
                        style = RegentType.Body14,
                    )
                    pendingTripwireHits.forEach { hit ->
                        RegentCard(containerColor = RegentColors.Bg, contentPadding = PaddingValues(10.dp)) {
                            Text(text = hit.label, style = RegentType.SemiBold, color = RegentColors.Warning)
                            Text(text = hit.preview, style = RegentType.Mono, color = RegentColors.TextMuted)
                        }
                    }
                    Text(
                        text = "Switch to On-Device or Cloak Desktop to keep this strictly local, or override explicitly.",
                        style = RegentType.Caption,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirmTripwireOverride) { Text("Send anyway", color = RegentColors.Error) }
            },
            dismissButton = {
                TextButton(onClick = onDismissTripwire) { Text("Keep local", color = chapter.key) }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        // Keep RAM and Tools together when they need a second line.
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            PrivacyBoundaryPill(
                route = activeRoute,
                onClick = onOpenInspector,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isLocalRoute && availableRamGb != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(RegentColors.Success),
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f GB", availableRamGb),
                            style = RegentType.MonoSmall,
                            color = RegentColors.TextMuted,
                        )
                    }
                }

                // Compact Tools / Shield pill: tapping opens sampling & privacy controls instead of silently disabling Shield (P17).
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(chapter.keyTintFill)
                        .clickable { onOpenSamplingControls() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = null,
                        tint = chapter.key,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (activeRoute.isCloud && (privacyShieldEnabled || strictModeForcesShield)) "Shield" else "Tools",
                        style = RegentType.Medium.copy(fontSize = 12.sp),
                        color = chapter.key,
                    )
                }
            }
        }

        if (modelStatus != null && !isShortViewport) {
            TextButton(onClick = onOpenModelPicker, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "$modelStatus · $activeModelName",
                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Adaptive Low-Bandwidth / Offline Ribbon (hidden in short landscape viewports so messages & composer stay usable)
        if (networkStatus.posture.isLowBandwidth && !isShortViewport) {
            val dotColor = if (networkStatus.posture == NetworkPosture.OFFLINE) {
                if (isLocalRoute) RegentColors.Success else RegentColors.Warning
            } else {
                RegentColors.Warning
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(RegentDimens.CardRadius))
                    .background(RegentColors.Surface.copy(alpha = 0.88f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = networkStatus.statusPillLabel,
                        style = RegentType.MonoSmall,
                        color = RegentColors.Prose,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (activeRoute.isCloud) {
                    Text(
                        text = "Use Local",
                        style = RegentType.SemiBold.copy(fontSize = 12.sp),
                        color = chapter.key,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(chapter.keyTintFill)
                            .clickable(onClick = onSwitchToOnDevice)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Cloak Mesh selector strip only when paired & confirmed with remote models (hidden on ultra-short landscape viewports)
        if (pairedCloak?.confirmed == true && cloakMeshModels.isNotEmpty() && !isShortViewport) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
            ) {
                item(key = "cloak_mesh_auto") {
                    val isAuto = activeRoute == InferenceRoute.CLOAK_DESKTOP &&
                        activeModelId == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
                    RegentStatusPill(
                        label = "${pairedCloak.resolvedPlatform.shortLabel} Auto",
                        color = if (isAuto) chapter.key else RegentColors.TextMuted,
                        onClick = { onSelectCloakMeshModel(null) },
                        selected = isAuto,
                        leadingIcon = if (isAuto) Icons.Rounded.Check else null,
                        stateDescription = if (isAuto) "Selected" else null,
                    )
                }
                items(cloakMeshModels, key = { "mesh_${it.id}" }) { model ->
                    val isSelected = activeRoute == InferenceRoute.CLOAK_DESKTOP && activeModelId == model.id
                    val suffix = if (model.quant.isNotBlank()) " · ${model.quant}" else ""
                    val icon = when {
                        isSelected -> Icons.Rounded.Check
                        model.openface?.hasSecurityCaution == true -> Icons.Rounded.WarningAmber
                        model.openface?.normalizedTrustState == "valid_unapproved_signer" -> Icons.Rounded.WarningAmber
                        model.loaded -> Icons.Rounded.Memory
                        else -> null
                    }
                    val pillStateDesc = cloakMeshPillStateDescription(
                        model = model,
                        isSelected = isSelected,
                        includePinned = false,
                    )
                    RegentStatusPill(
                        label = "${model.name.ifBlank { model.id }.take(18)}$suffix",
                        color = when {
                            isSelected -> chapter.key
                            model.openface?.hasSecurityCaution == true -> RegentColors.Warning
                            model.openface?.normalizedTrustState == "valid_unapproved_signer" -> RegentColors.Warning
                            model.loaded -> RegentColors.Success
                            else -> RegentColors.TextMuted
                        },
                        onClick = { onSelectCloakMeshModel(model.id) },
                        selected = isSelected,
                        leadingIcon = icon,
                        stateDescription = pillStateDesc,
                    )
                }
            }
        }

        if (messages.isEmpty()) {
            EmptyChatWelcome(
                route = activeRoute,
                hasLocalMemory = hasLocalMemory,
                isSignedIn = isSignedIn,
                hasLocalModelInstalled = hasLocalModelInstalled,
                pairedCloak = pairedCloak,
                account = account,
                discoveredCloakServices = discoveredCloakServices,
                dismissedTrioSetupGuide = dismissedTrioSetupGuide,
                onOpenTrioSetup = onOpenTrioSetup,
                onOpenScanner = onOpenScanner,
                onDismissTrioCard = onDismissTrioCard,
                onPickSuggestion = onComposerChange,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                items(messages, key = { it.id }) { msg ->
                    val overlay = streamingOverlay?.takeIf { it.threadId == activeThread?.id && it.messageId == msg.id }
                    val effectiveMsg = if (overlay != null) {
                        msg.copy(
                            content = overlay.content,
                            reasoningContent = overlay.reasoning,
                            toolTraces = overlay.toolTraces,
                            isStreaming = true,
                        )
                    } else {
                        msg
                    }
                    ChatMessageItem(
                        message = effectiveMsg,
                        isSpeaking = speakingMessageId == effectiveMsg.id,
                        streamingTokensPerSecond = if (effectiveMsg.isStreaming) overlay?.tokensPerSecond else null,
                        onToggleSpeak = { onToggleReadAloud(effectiveMsg.id, effectiveMsg.content) },
                        onOpenInspector = onOpenInspector,
                        onOpenSentReceipt = onOpenSentReceipt,
                    )
                }
            }
        }

        // Attachment pills strip (always visible including landscape so attached files are never sent unseen - P11)
        if (pendingAttachments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pendingAttachments.forEach { att ->
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(RegentColors.Surface)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.AttachFile, contentDescription = null, tint = chapter.key, modifier = Modifier.size(14.dp))
                        Text(
                            text = middleTruncateFileName(att.fileName, maxChars = 24),
                            style = RegentType.MonoSmall,
                            color = RegentColors.Prose,
                            maxLines = 1,
                        )
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Remove attachment",
                            tint = RegentColors.TextMuted,
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onRemoveAttachment(att.id) },
                        )
                    }
                }
            }
        }

        // Offline Outbox strip (only shown when cloud prompts are queued while offline; collapsed on ultra-short viewports)
        if (queuedOfflinePrompts.isNotEmpty() && !isShortViewport) {
            val head = queuedOfflinePrompts.first()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(RegentDimens.CardRadius))
                    .background(RegentColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${formatCount(queuedOfflinePrompts.size)} QUEUED OFFLINE",
                        style = RegentType.MonoSmall.copy(fontSize = 10.sp),
                        color = RegentColors.Warning,
                    )
                    Text(
                        text = head.rawPrompt,
                        style = RegentType.Caption,
                        color = RegentColors.Prose,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "Run Local",
                    style = RegentType.SemiBold.copy(fontSize = 12.sp),
                    color = chapter.key,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(chapter.keyTintFill)
                        .clickable { onRunQueuedLocally(head.id) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Discard queued prompt",
                    tint = RegentColors.TextMuted,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { onRemoveQueuedPrompt(head.id) },
                )
            }
        }

        // Clean iOS-exact Composer Bar — transparent over .field when empty, flat #1C1C1C when messages exist
        ChatComposerRow(
            composerTextFlow = composerTextFlow,
            hasAttachments = pendingAttachments.isNotEmpty(),
            isStreaming = isStreaming,
            isLocalRoute = isLocalRoute,
            placeholder = "Ask your assistant",
            backgroundColor = if (messages.isEmpty()) Color.Transparent else RegentColors.Bg,
            onComposerChange = onComposerChange,
            onAttachClick = { docPicker.launch(arrayOf("text/*", "application/json", "application/pdf", "*/*")) },
            onSendPrompt = onSendPrompt,
            onStopStreaming = onStopStreaming,
        )
    }
}

@Composable
private fun PrivacyBoundaryPill(
    route: InferenceRoute,
    onClick: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val leavesDevice = route.isCloud
    val tone = if (leavesDevice) chapter.key else RegentColors.Success
    val icon = when (route) {
        InferenceRoute.ON_DEVICE -> Icons.Rounded.Lock
        InferenceRoute.CLOAK_DESKTOP -> Icons.Rounded.Computer
        InferenceRoute.VENICE_TEE, InferenceRoute.BOUNDLESS_MPP -> Icons.Rounded.Cloud
    }
    val label = when (route) {
        InferenceRoute.ON_DEVICE -> "On-Device"
        InferenceRoute.CLOAK_DESKTOP -> "Cloak Desktop"
        InferenceRoute.VENICE_TEE -> "Venice Private"
        InferenceRoute.BOUNDLESS_MPP -> "Boundless MPP"
    }

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(tone.copy(alpha = RegentColors.TintFillAlpha))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tone,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = RegentType.ModelPill.copy(fontSize = 13.sp),
            color = tone,
            maxLines = 1,
        )
    }
}

/**
 * Isolated composer row collecting [composerTextFlow] locally so keystrokes never recompose
 * the message list, top bar, bottom tab bar, or root navigation host.
 * Mirrors iOS `ChatComposerBar`: translucent `+` disc + `#232323` surface rounded bar + white circle `↑` send button.
 */
@Composable
private fun ChatComposerRow(
    composerTextFlow: StateFlow<String>,
    hasAttachments: Boolean,
    isStreaming: Boolean,
    isLocalRoute: Boolean,
    placeholder: String,
    backgroundColor: Color,
    onComposerChange: (String) -> Unit,
    onAttachClick: () -> Unit,
    onSendPrompt: () -> Unit,
    onStopStreaming: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val composerText by composerTextFlow.collectAsStateWithLifecycle()
    val canSend = !isStreaming && (composerText.isNotBlank() || hasAttachments)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isLocalRoute) {
            RegentActionDisc(
                icon = Icons.Rounded.Add,
                contentDescription = "Attach local file",
                diameter = 42.dp,
                iconSize = 20.dp,
                onClick = onAttachClick,
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(RegentDimens.CardRadius))
                .background(RegentColors.Surface)
                .border(1.dp, RegentColors.CardBorder, RoundedCornerShape(RegentDimens.CardRadius))
                .padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (composerText.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = RegentType.Body,
                        color = RegentColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = composerText,
                    onValueChange = onComposerChange,
                    maxLines = 6,
                    textStyle = RegentType.Body.copy(color = RegentColors.Prose, textDirection = TextDirection.Content),
                    cursorBrush = SolidColor(chapter.key),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isStreaming) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .clip(CircleShape)
                        .background(RegentColors.Error)
                        .clickable(onClick = onStopStreaming)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = "Stop generation",
                        tint = RegentColors.OnAccent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Stop",
                        style = RegentType.SemiBold.copy(fontSize = 13.sp),
                        color = RegentColors.OnAccent,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (canSend) RegentColors.Chrome else RegentColors.Track)
                        .clickable(enabled = canSend, onClick = onSendPrompt),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Send message",
                        tint = if (canSend) RegentColors.OnChrome else RegentColors.Chrome,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

private data class ChatPromptTileSpec(
    val eyebrow: String,
    val title: String,
    val prompt: String,
    val tone: YukonTileTone,
    val motifKind: Int,
)

/**
 * Regents Yukon Empty Chat Welcome:
 * 1. Crisp pure-white Yukon editorial statement card (`Regents Chat`)
 * 2. Royal Indigo Trio setup card (`Connect Phone, Desktop & Web`)
 * 3. 2-column mineral prompt starter bento grid (Abyssal Teal, Cerulean Ocean, Midnight Steel, Burnt Terracotta)
 */
@Composable
private fun EmptyChatWelcome(
    route: InferenceRoute,
    hasLocalMemory: Boolean,
    isSignedIn: Boolean,
    hasLocalModelInstalled: Boolean,
    pairedCloak: CloakPairedDevice?,
    account: RegentsAccountSummary,
    discoveredCloakServices: List<DiscoveredCloakService>,
    dismissedTrioSetupGuide: Boolean,
    onOpenTrioSetup: () -> Unit,
    onOpenScanner: () -> Unit,
    onDismissTrioCard: () -> Unit,
    onPickSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val promptTiles = remember {
        listOf(
            ChatPromptTileSpec(
                eyebrow = "on-device · $0",
                title = "Chat offline locally",
                prompt = "Summarize what you can help me with completely offline.",
                tone = YukonTileTone.ABYSSAL_TEAL,
                motifKind = 0,
            ),
            ChatPromptTileSpec(
                eyebrow = "base · usdc",
                title = "Check Base balance",
                prompt = "Check my Base wallet balance",
                tone = YukonTileTone.CERULEAN_OCEAN,
                motifKind = 1,
            ),
            ChatPromptTileSpec(
                eyebrow = "siwa · agents",
                title = "List paired agents",
                prompt = "List my paired agents",
                tone = YukonTileTone.MIDNIGHT_STEEL,
                motifKind = 2,
            ),
            ChatPromptTileSpec(
                eyebrow = "approvals",
                title = "Waiting requests",
                prompt = "Show waiting payment requests",
                tone = YukonTileTone.BURNT_TERRACOTTA,
                motifKind = 3,
            ),
        )
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Crisp Pure-White Yukon Editorial Statement Card
        RegentCard(
            contentPadding = PaddingValues(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RegentEmblem(
                    modifier = Modifier.size(width = 32.dp, height = 19.dp),
                    color = YukonTileTone.ABYSSAL_TEAL.top,
                )
                if (hasLocalMemory && !route.isCloud) {
                    RegentStatusPill(label = "Local memory active", color = RegentColors.Success)
                } else {
                    Text(
                        text = if (route.isCloud) "privacy shield · ready" else "0 bytes leave device",
                        style = RegentType.MonoSmall,
                        color = RegentColors.TextMuted,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Regents Chat",
                style = RegentType.Display,
                color = RegentColors.Chrome,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Private on-device intelligence, Base USDC smart account, and biometric agent approvals in one place.",
                style = RegentType.Body14,
                color = RegentColors.TextMuted,
            )
        }

        // 2. Royal Indigo Trio Setup Card
        RegentTrioSetupCard(
            isSignedIn = isSignedIn,
            hasLocalModelInstalled = hasLocalModelInstalled,
            pairedCloak = pairedCloak,
            account = account,
            discoveredCloakServices = discoveredCloakServices,
            dismissed = dismissedTrioSetupGuide,
            compact = true,
            onOpenTrioGuide = onOpenTrioSetup,
            onOpenScanner = onOpenScanner,
            onDismissCard = onDismissTrioCard,
        )

        // 3. 2-Column Yukon Mineral Starter Bento Grid (equal-height Swiss architectural rows)
        promptTiles.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowItems.forEach { tile ->
                    YukonMineralCard(
                        tone = tile.tone,
                        contentPadding = PaddingValues(14.dp),
                        onClick = { onPickSuggestion(tile.prompt) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = tile.eyebrow,
                                style = RegentType.MonoSmall,
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                            )
                            when (tile.motifKind) {
                                0 -> YukonRadarRing(size = 20.dp)
                                1 -> YukonSteppedFrontierCurve(
                                    points = listOf(0.75f, 0.75f, 0.45f, 0.30f),
                                    modifier = Modifier.size(width = 34.dp, height = 20.dp),
                                )
                                2 -> YukonMatrixGrid(activeCount = 6, size = 20.dp)
                                else -> YukonMatrixGrid(activeCount = 4, size = 20.dp)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = tile.title,
                            style = RegentType.SemiBold,
                            color = RegentColors.MineralInkPrimary,
                            maxLines = 2,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = tile.prompt,
                            style = RegentType.Caption,
                            color = RegentColors.MineralInkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Exact 1:1 port of iOS `ChatMessageRow`:
 * - User turn: right-aligned `#232323` surface bubble (12dp radius, no border).
 * - Assistant turn: unboxed editorial prose directly on `#1C1C1C` ground, with collapsible tool/reasoning rows and subtle footer pills.
 */
@Composable
private fun ChatMessageItem(
    message: ChatMessage,
    isSpeaking: Boolean,
    streamingTokensPerSecond: Double?,
    onToggleSpeak: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenSentReceipt: (SentCloudReceipt) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val isUser = message.role == ChatRole.USER
    var showReasoning by remember(message.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        if (isUser) {
            if (message.attachments.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    message.attachments.forEach { att ->
                        RegentStatusPill(label = middleTruncateFileName(att.fileName, maxChars = 22), color = chapter.key)
                    }
                }
            }
            Box(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .clip(RoundedCornerShape(RegentDimens.CardRadius))
                    .background(
                        Brush.verticalGradient(
                            listOf(YukonTileTone.OBSIDIAN_CARBON.top, YukonTileTone.OBSIDIAN_CARBON.bottom),
                        ),
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = message.content, style = RegentType.Body.copy(textDirection = TextDirection.Content), color = RegentColors.MineralInkPrimary)
                    if (message.redactionCount > 0) {
                        Text(
                            text = "${message.redactionCount} shielded before cloud",
                            style = RegentType.MonoSmall,
                            color = RegentColors.FrontierSparkStatic,
                            modifier = Modifier.clickable(onClick = onOpenInspector),
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (message.toolTraces.isNotEmpty()) {
                    message.toolTraces.forEach { trace ->
                        RegentCard(contentPadding = PaddingValues(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    tint = chapter.key,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(14.dp),
                                )
                                Text(
                                    text = "Tool · ${trace.toolName}",
                                    style = RegentType.MonoSmall,
                                    color = chapter.key,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (trace.resultSummary.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(text = trace.resultSummary, style = RegentType.MonoSmall.copy(textDirection = TextDirection.Content), color = RegentColors.TextMuted)
                            }
                        }
                    }
                }

                val reasoning = message.reasoningContent
                if (!reasoning.isNullOrBlank()) {
                    RegentCard(
                        contentPadding = PaddingValues(10.dp),
                        onClick = { showReasoning = !showReasoning },
                    ) {
                        Text(
                            text = if (showReasoning) "Reasoning ▴" else "Reasoning ▾",
                            style = RegentType.MonoSmall,
                            color = RegentColors.TextMuted,
                        )
                        if (showReasoning) {
                            Spacer(Modifier.height(6.dp))
                            Text(text = reasoning, style = RegentType.Body14, color = RegentColors.TextMuted)
                        }
                    }
                }

                // Older builds stored this placeholder alongside the actual error.
                val legacyPlaceholder = !message.errorMessage.isNullOrBlank() &&
                    message.content == "Unable to complete request."
                val hasAnswer = message.content.isNotBlank() && !legacyPlaceholder
                if (!hasAnswer && message.isStreaming) {
                    LiveTokenPulseView(
                        tokensPerSecond = streamingTokensPerSecond,
                        label = "Thinking…",
                        accent = chapter.key,
                    )
                } else if (hasAnswer) {
                    AnswerTextView(markdown = message.content)
                    if (message.isStreaming) {
                        LiveTokenPulseView(
                            tokensPerSecond = streamingTokensPerSecond,
                            label = "Answering…",
                            accent = chapter.key,
                        )
                    }
                }

                if (message.wasStopped) {
                    Text("Reply interrupted.", style = RegentType.Body14.copy(textDirection = TextDirection.Content), color = RegentColors.TextMuted)
                }
                message.errorMessage?.let { err ->
                    Text(text = err, style = RegentType.Body14.copy(textDirection = TextDirection.Content), color = RegentColors.Error)
                }

                if (!message.isStreaming && (hasAnswer || message.sentCloudReceipt != null)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasAnswer) {
                            ChatFooterPill(
                                label = "Copy",
                                icon = Icons.Rounded.ContentCopy,
                                tint = RegentColors.TextMuted,
                                onClick = { clipboard.setText(AnnotatedString(message.content)) },
                            )
                            ChatFooterPill(
                                label = if (isSpeaking) "Stop" else "Speak",
                                icon = if (isSpeaking) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                tint = if (isSpeaking) chapter.key else RegentColors.TextMuted,
                                onClick = onToggleSpeak,
                            )
                        }
                        message.sentCloudReceipt?.let { receipt ->
                            ChatFooterPill(
                                label = receipt.pillLabel,
                                icon = Icons.Rounded.Visibility,
                                tint = chapter.key,
                                onClick = { onOpenSentReceipt(receipt) },
                            )
                        }
                    }
                }

                val metaParts = buildList {
                    if (message.promptTokens != null || message.completionTokens != null) {
                        add("${message.completionTokens ?: 0} tok")
                    }
                    message.latencyMs?.let { add("${it}ms") }
                    message.costUsd?.takeIf { it > 0.0 }?.let { add(String.format(Locale.US, "$%.4f", it)) }
                    if (message.redactionCount > 0) add("Restored locally")
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = RegentType.MonoSmall.copy(textDirection = TextDirection.Content),
                        color = RegentColors.TextMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatFooterPill(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(RegentColors.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        Text(text = label, style = RegentType.MonoSmall.copy(textDirection = TextDirection.Content), color = tint)
    }
}

/**
 * Encrypted threads list modal matching iOS `ThreadListSheet` (`ChatTabView.swift`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadListSheet(
    threads: List<ChatThread>,
    activeThreadId: String?,
    onSelectThread: (String) -> Unit,
    onNewThread: () -> Unit,
    onDeleteThread: (String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            RegentSheetToolbar(
                title = "Encrypted Chats",
                dismissLabel = "Done",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
                trailing = {
                    IconButton(onClick = { onNewThread(); onDismiss() }) {
                        Icon(Icons.Rounded.Add, contentDescription = "New Chat", tint = RegentColors.Chrome)
                    }
                },
            )

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(threads.size) { index ->
                    val thread = threads[index]
                    val isSelected = thread.id == activeThreadId
                    val msgCount = thread.messages.count { it.role == ChatRole.USER || it.role == ChatRole.ASSISTANT }
                    if (index > 0) RegentDivider(tone = RegentDividerTone.RULE)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectThread(thread.id); onDismiss() }
                            .padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = thread.title.ifBlank { "New Chat" },
                                style = RegentType.DisplayItem,
                                color = if (isSelected) RegentColors.Chrome else chapter.key,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = thread.route.displayName,
                                    style = RegentType.MonoSmall,
                                    color = if (thread.route.isCloud) chapter.key else RegentColors.Success,
                                )
                                Text(
                                    text = "$msgCount msgs",
                                    style = RegentType.MonoSmall,
                                    color = RegentColors.TextMuted,
                                )
                            }
                        }
                        if (isSelected) {
                            Icon(Icons.Rounded.Check, contentDescription = "Active thread", tint = chapter.key, modifier = Modifier.size(18.dp))
                        }
                        if (threads.size > 1) {
                            IconButton(onClick = { onDeleteThread(thread.id) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete thread", tint = RegentColors.TextMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    modelControls: @Composable (String) -> Unit,
    models: List<ModelDescriptor>,
    activeRoute: InferenceRoute,
    activeModelId: String,
    pairedCloak: CloakPairedDevice?,
    telemetry: DeviceTelemetrySnapshot,
    veniceConfigured: Boolean,
    onSelect: (InferenceRoute, String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
    cloakMeshModels: List<CloakMeshModel> = emptyList(),
) {
    val chapter = LocalRegentChapter.current
    val grouped = remember(models) { models.groupBy { it.route } }
    val meshById = remember(cloakMeshModels) { cloakMeshModels.associateBy { it.id } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            RegentSheetToolbar(
                title = "Models",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
            item {
                RegentSectionEyebrow(text = "Inference Route & Model", accent = chapter.key)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "RAM: ${"%.1f".format(Locale.US, telemetry.totalRamGb)} GB (${"%.1f".format(Locale.US, telemetry.availableRamGb)} GB free) · Thermal: ${telemetry.thermalLabel}",
                    style = RegentType.MonoSmall,
                )
            }

            InferenceRoute.entries.sortedByDescending { it == activeRoute }.forEach { route ->
                val routeModels = grouped[route].orEmpty().sortedByDescending { it.id == activeModelId }
                if (routeModels.isNotEmpty()) {
                    item {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = route.displayName, style = RegentType.SectionHeader, color = chapter.key)
                            val badge = when (route) {
                                InferenceRoute.CLOAK_DESKTOP -> when (pairedCloak?.confirmed) {
                                    true -> "Paired"
                                    false -> "Awaiting approval"
                                    null -> "Pair in Control Deck"
                                }
                                InferenceRoute.ON_DEVICE -> when {
                                    telemetry.totalRamGb >= 14.2 -> "16GB+ Flagship"
                                    telemetry.totalRamGb >= 10.5 -> "12GB+ Ready"
                                    telemetry.meetsLocalModelRamGate -> "8GB+ Ready"
                                    telemetry.totalRamGb >= 3.5 -> "4GB Compact"
                                    else -> "Low RAM"
                                }
                                InferenceRoute.VENICE_TEE -> if (veniceConfigured) "API key saved" else "Wallet x402 / Key"
                                InferenceRoute.BOUNDLESS_MPP -> "MPP gateway"
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                RegentStatusPill(label = badge, color = RegentColors.TextMuted)
                            }
                        }
                    }

                    items(routeModels, key = { "${it.route}_${it.id}" }) { model ->
                        val isSelected = model.route == activeRoute && model.id == activeModelId
                        val meshModel = if (model.route == InferenceRoute.CLOAK_DESKTOP) meshById[model.id] else null
                        val meshBadgeSpec = meshModel?.let { resolveCloakMeshPrimaryBadge(it) }
                        RegentCard(
                            modifier = Modifier.semantics { selected = isSelected },
                            containerColor = if (isSelected) chapter.keyTintFill else RegentColors.Surface,
                            borderColor = if (isSelected) chapter.key.copy(alpha = 0.5f) else RegentColors.Border,
                            onClick = { onSelect(model.route, model.id); onDismiss() },
                        ) {
                            Text(text = model.displayName, style = RegentType.SemiBold.copy(textDirection = TextDirection.Content))
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (isSelected) {
                                    RegentStatusPill(
                                        label = "Selected",
                                        color = chapter.key,
                                        leadingIcon = Icons.Rounded.Check,
                                    )
                                }
                                if (model.isRecommended && model.route != InferenceRoute.ON_DEVICE) {
                                    RegentStatusPill(label = "Recommended", color = chapter.key)
                                }
                                if (meshBadgeSpec != null) {
                                    val (badgeColor, badgeIcon) = when (meshBadgeSpec.tone) {
                                        CloakMeshBadgeTone.WARNING -> RegentColors.Warning to Icons.Rounded.WarningAmber
                                        CloakMeshBadgeTone.VERIFIED -> RegentColors.Success to Icons.Rounded.VerifiedUser
                                        CloakMeshBadgeTone.LOADED -> RegentColors.Success to Icons.Rounded.Memory
                                        CloakMeshBadgeTone.MIRROR -> RegentColors.TextMuted to Icons.Rounded.Public
                                        CloakMeshBadgeTone.NEUTRAL -> RegentColors.TextMuted to Icons.Rounded.Info
                                    }
                                    RegentStatusPill(
                                        label = meshBadgeSpec.label,
                                        color = badgeColor,
                                        leadingIcon = badgeIcon,
                                    )
                                }
                                if (model.route == InferenceRoute.ON_DEVICE && model.minRamGb != null) {
                                    val minRamGb = model.minRamGb!!
                                    val tierLabel = when {
                                        minRamGb >= 14.2 -> "16 GB+"
                                        minRamGb >= 10.5 -> "12 GB+"
                                        minRamGb >= 6.8 -> "8 GB+"
                                        else -> "4 GB+"
                                    }
                                    val meetsTier = telemetry.totalRamGb >= minRamGb &&
                                        (minRamGb < DeviceTelemetry.MIN_ON_DEVICE_RAM_GB || telemetry.meetsLocalModelRamGate)
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        RegentStatusPill(
                                            label = "$tierLabel tier",
                                            color = if (meetsTier) RegentColors.Success else RegentColors.Warning,
                                        )
                                    }
                                } else if (model.isTeePrivate) {
                                    RegentStatusPill(label = model.privacyTier, color = RegentColors.Success)
                                }
                            }
                            if (model.description.isNotBlank() && meshModel == null) {
                                Spacer(Modifier.height(4.dp))
                                Text(text = model.description, style = RegentType.Caption.copy(textDirection = TextDirection.Content))
                            }
                            Spacer(Modifier.height(4.dp))
                            val metadataLine = if (meshModel != null) {
                                formatCloakMeshMetadataLine(
                                    meshModel = meshModel,
                                    fallbackContextWindow = model.contextWindow,
                                    fallbackSizeBytes = model.sizeBytes,
                                    desktopShortLabel = pairedCloak?.resolvedPlatform?.shortLabel ?: "Desktop",
                                    showsLoadedBadge = meshBadgeSpec?.tone == CloakMeshBadgeTone.LOADED,
                                )
                            } else {
                                val pricing = if (model.inputUsdPerMillion != null && model.outputUsdPerMillion != null) {
                                    " · $${"%.2f".format(Locale.US, model.inputUsdPerMillion)}/$${"%.2f".format(Locale.US, model.outputUsdPerMillion)} /1M"
                                } else ""
                                val capabilities = buildList {
                                    if (model.supportsVision) add("Vision")
                                    if (model.supportsTools) add("Tools")
                                    if (model.supportsThinking) add("Think")
                                }.takeIf { it.isNotEmpty() && model.route == InferenceRoute.ON_DEVICE }
                                    ?.joinToString(" · ")
                                    ?.let { " · $it" }
                                    .orEmpty()
                                "Context: ${model.contextWindow / 1024}K" +
                                    (model.sizeBytes?.let { " · ${"%.2f".format(Locale.US, it / 1e9)} GB" } ?: "") +
                                    capabilities + pricing
                            }
                            Text(
                                text = metadataLine,
                                style = RegentType.MonoSmall.copy(textDirection = TextDirection.Content),
                                color = RegentColors.TextSubtle,
                            )
                            if (model.route == InferenceRoute.ON_DEVICE) modelControls(model.id)
                        }
                    }
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloakControlDeckSheet(
    localModel: @Composable () -> Unit,
    pairedDevice: CloakPairedDevice?,
    pairedDevices: List<CloakPairedDevice> = listOfNotNull(pairedDevice),
    controlStatus: CloakRemoteControlStatus?,
    lockdownDeliveryState: com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState? = null,
    lockdownNote: String? = null,
    meshModels: List<CloakMeshModel> = emptyList(),
    activeRoute: InferenceRoute = InferenceRoute.ON_DEVICE,
    activeModelId: String = "",
    nearbyComputers: LazyListScope.() -> Unit,
    machineDirectory: RegentsMachineDirectory? = null,
    wakingMachineId: String? = null,
    isBusy: Boolean,
    incomingTranscripts: List<CloakTranscript>,
    canPushActiveThread: Boolean,
    onSelectPairedDevice: (String) -> Unit = {},
    onRefreshDirectory: () -> Unit = {},
    onOpenCloudSprite: (CloudSpriteMachine) -> Unit = {},
    onPairViaQr: () -> Unit,
    onCheckPairing: (CloakPairedDevice) -> Unit,
    onPastePairingLink: (String) -> Unit = {},
    onOpenTrioSetup: () -> Unit = {},
    onSyncWallets: () -> Unit,
    onSyncGuardian: () -> Unit,
    onRefreshModels: () -> Unit = {},
    onSelectMeshModel: (String?) -> Unit = {},
    onToggleAppsPaused: (Boolean) -> Unit,
    onToggleEarnServing: (provider: String, start: Boolean) -> Unit,
    onLockLocalOnly: () -> Unit,
    onPushActiveThread: () -> Unit,
    onPullTranscript: (CloakTranscript) -> Unit,
    onOpenScreenshotSearch: () -> Unit,
    onUnpair: () -> Unit,
    notificationAccessState: NotificationAccessState = NotificationAccessState.ENABLED,
    onRequestNotificationPermission: () -> Unit = {},
    onOpenNotificationSettings: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current

    LaunchedEffect(Unit) {
        onRefreshDirectory()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            RegentSheetToolbar(
                title = "Control Deck",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp),
            ) {
            item {
                YukonMineralCard(
                    tone = YukonTileTone.MIDNIGHT_STEEL,
                    contentPadding = PaddingValues(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            modifier = Modifier.weight(1f),
                            text = "Cloak Desktop · Control Deck",
                            style = RegentType.Eyebrow,
                            color = RegentColors.MineralInkSecondary,
                        )
                        YukonRadarRing(size = 24.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = pairedDevice?.deviceName ?: "LAN & Tailscale Mesh",
                        style = RegentType.Title,
                        color = RegentColors.MineralInkPrimary,
                    )
                    Spacer(Modifier.height(10.dp))
                    YukonSteppedFrontierCurve(
                        points = listOf(0.80f, 0.72f, 0.56f, 0.44f, 0.30f, 0.24f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp),
                    )
                }
            }

            // Multi-Desktop Switcher (up to 8 paired Cloak Desktops)
            if (pairedDevices.isNotEmpty()) {
                item {
                    RegentCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RegentSectionEyebrow(
                                text = "Paired desktops (${pairedDevices.size}/${CloakPairedDevice.MAX_PAIRED_DEVICES})",
                                accent = chapter.key,
                                modifier = Modifier.weight(1f),
                            )
                            if (pairedDevices.size < CloakPairedDevice.MAX_PAIRED_DEVICES) {
                                RegentStatusPill(
                                    label = "+ Add",
                                    color = chapter.key,
                                    onClick = { onDismiss(); onPairViaQr() },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            pairedDevices.forEach { desktop ->
                                val isActive = desktop.deviceId == pairedDevice?.deviceId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isActive) chapter.keyTintFill else RegentColors.Bg)
                                        .border(
                                            width = 1.dp,
                                            color = if (isActive) chapter.key.copy(alpha = 0.45f) else RegentColors.Border,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .clickable { onSelectPairedDevice(desktop.deviceId) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.Computer,
                                        contentDescription = null,
                                        tint = if (isActive) chapter.key else RegentColors.TextMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = desktop.deviceName,
                                            style = RegentType.SemiBold,
                                            color = RegentColors.Chrome,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${desktop.resolvedPlatform.shortLabel} · ${desktop.activeTransport} · ${desktop.endpointUrl}",
                                            style = RegentType.MonoSmall,
                                            color = RegentColors.TextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (isActive && controlStatus?.activeAtKeyboard == true) {
                                        RegentStatusPill(label = "At keyboard", color = RegentColors.Success)
                                    } else if (isActive) {
                                        RegentStatusPill(label = "Active", color = chapter.key)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (pairedDevice?.confirmed == true) {
                item {
                    RegentCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RegentSectionEyebrow(
                                text = "Desktop models",
                                accent = chapter.key,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onRefreshModels) {
                                Text("Refresh", color = chapter.key)
                            }
                        }
                        if (meshModels.isEmpty()) {
                            Text(
                                text = "Tap Refresh to fetch installed models from ${pairedDevice.deviceName}.",
                                style = RegentType.Caption,
                                color = RegentColors.TextMuted,
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val isAuto = activeRoute == InferenceRoute.CLOAK_DESKTOP &&
                                    activeModelId == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
                                RegentStatusPill(
                                    label = "Desktop Auto",
                                    color = if (isAuto) chapter.key else RegentColors.TextMuted,
                                    onClick = { onSelectMeshModel(null); onDismiss() },
                                    selected = isAuto,
                                    leadingIcon = if (isAuto) Icons.Rounded.Check else null,
                                    stateDescription = if (isAuto) "Selected" else null,
                                )
                                meshModels.forEach { model ->
                                    val selected = activeRoute == InferenceRoute.CLOAK_DESKTOP &&
                                        activeModelId == model.id
                                    val sizeLabel = if (model.sizeBytes > 0L) {
                                        " · ${"%.1f".format(Locale.US, model.sizeBytes / 1e9)}G"
                                    } else ""
                                    val icon = when {
                                        selected -> Icons.Rounded.Check
                                        model.openface?.hasSecurityCaution == true -> Icons.Rounded.WarningAmber
                                        model.openface?.normalizedTrustState == "valid_unapproved_signer" -> Icons.Rounded.WarningAmber
                                        model.loaded -> Icons.Rounded.Memory
                                        model.pinned -> Icons.Rounded.Star
                                        else -> null
                                    }
                                    val deckStateDesc = cloakMeshPillStateDescription(
                                        model = model,
                                        isSelected = selected,
                                        includePinned = true,
                                    )
                                    RegentStatusPill(
                                        label = "${model.name.ifBlank { model.id }.take(20)}$sizeLabel",
                                        color = when {
                                            selected -> chapter.key
                                            model.openface?.hasSecurityCaution == true -> RegentColors.Warning
                                            model.openface?.normalizedTrustState == "valid_unapproved_signer" -> RegentColors.Warning
                                            model.loaded -> RegentColors.Success
                                            else -> RegentColors.TextMuted
                                        },
                                        onClick = { onSelectMeshModel(model.id); onDismiss() },
                                        selected = selected,
                                        leadingIcon = icon,
                                        stateDescription = deckStateDesc,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (pairedDevice?.confirmed == true &&
                (lockdownDeliveryState == com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState.EXECUTED ||
                    lockdownDeliveryState == com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState.UNREACHABLE_PENDING_CONNECTIVITY)
            ) {
                val isExecuted = lockdownDeliveryState == com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState.EXECUTED
                item {
                    RegentCard(
                        borderColor = (if (isExecuted) RegentColors.Success else RegentColors.Warning).copy(alpha = 0.45f),
                    ) {
                        RegentStatusPill(
                            label = if (isExecuted) "Locked to Local Only" else "Lockdown pending connectivity",
                            color = if (isExecuted) RegentColors.Success else RegentColors.Warning,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = lockdownNote?.takeIf { it.isNotBlank() } ?: if (isExecuted) {
                                "${pairedDevice.deviceName} is locked strictly to Local Only. Switch Security Profile on desktop to resume companion sync."
                            } else {
                                "Desktop was unreachable when lockdown was requested."
                            },
                            style = RegentType.Caption,
                            color = RegentColors.TextMuted,
                        )
                    }
                }
            }

            if (pairedDevice?.confirmed == true && controlStatus != null) {
                item {
                    RegentCard(
                        borderColor = (if (controlStatus.appsPaused) RegentColors.Warning else RegentColors.Success).copy(alpha = 0.35f),
                    ) {
                        RegentSectionEyebrow(text = "Remote controls & idle earn", accent = chapter.key)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Cloak Incognito", style = RegentType.SemiBold)
                                Text(
                                    text = if (controlStatus.appsPaused) {
                                        "Paused · ${controlStatus.connectedAppCount} apps blocked"
                                    } else {
                                        "Running · ${controlStatus.connectedAppCount} apps · ${controlStatus.securityProfileLabel}"
                                    },
                                    style = RegentType.Caption,
                                    color = if (controlStatus.appsPaused) RegentColors.Warning else RegentColors.TextMuted,
                                )
                            }
                            RegentStatusPill(
                                label = if (controlStatus.appsPaused) "Start Apps" else "Stop Apps",
                                color = if (controlStatus.appsPaused) RegentColors.Success else RegentColors.Warning,
                                onClick = { onToggleAppsPaused(!controlStatus.appsPaused) },
                                enabled = !isBusy,
                            )
                        }

                        controlStatus.earn.providers.forEach { provider ->
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(provider.name, style = RegentType.SemiBold)
                                        RegentStatusPill(
                                            label = provider.statusLabel,
                                            color = if (provider.isServing) RegentColors.Success else RegentColors.TextMuted,
                                        )
                                    }
                                    val sub = listOfNotNull(
                                        provider.activeModel,
                                        provider.formattedEarnedUSD,
                                        provider.settlement.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(sub, style = RegentType.Caption, color = RegentColors.TextMuted)
                                    }
                                }
                                if (provider.canControl || provider.isServing) {
                                    RegentStatusPill(
                                        label = if (provider.isServing) "Stop" else "Start",
                                        color = if (provider.isServing) RegentColors.Error else RegentColors.Success,
                                        onClick = { onToggleEarnServing(provider.id, !provider.isServing) },
                                        enabled = !isBusy,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        if (controlStatus.isLocalOnly ||
                            lockdownDeliveryState == com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState.EXECUTED
                        ) {
                            RegentStatusPill(label = "Locked to Local Only", color = RegentColors.Success)
                        } else {
                            RegentSecondaryButton(
                                text = "Lock Desktop to Local Only",
                                enabled = !isBusy,
                                onClick = onLockLocalOnly,
                                textColor = RegentColors.Error,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item {
                if (pairedDevice?.confirmed == false) {
                    RegentCard {
                        Text("Approve pairing on ${pairedDevice.deviceName} to finish.", style = RegentType.Medium)
                        TextButton(onClick = { onCheckPairing(pairedDevice) }) { Text("Check again") }
                        TextButton(onClick = onUnpair) { Text("Cancel pairing", color = RegentColors.Error) }
                    }
                } else if (pairedDevice != null) {
                    val platformShort = (controlStatus?.resolvedPlatform ?: pairedDevice.resolvedPlatform).shortLabel
                    RegentCard(borderColor = RegentColors.Success.copy(alpha = 0.35f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Computer, contentDescription = null, tint = RegentColors.Success)
                                Column {
                                    Text(text = pairedDevice.deviceName, style = RegentType.SemiBold)
                                    Text(text = pairedDevice.endpointUrl, style = RegentType.MonoSmall, color = RegentColors.TextMuted)
                                }
                            }
                            RegentStatusPill(
                                label = "$platformShort · ${pairedDevice.activeTransport}",
                                color = RegentColors.Success,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            RegentSecondaryButton("Sync Vaults", onClick = onSyncWallets, modifier = Modifier.weight(1f))
                            RegentSecondaryButton("Guardian", onClick = onSyncGuardian, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        RegentPrimaryButton(
                            text = "Push Thread to Desktop",
                            icon = Icons.Rounded.Upload,
                            enabled = canPushActiveThread,
                            onClick = onPushActiveThread,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            RegentSecondaryButton(
                                text = "Screenshots",
                                icon = Icons.Rounded.ImageSearch,
                                onClick = { onDismiss(); onOpenScreenshotSearch() },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onUnpair) { Text("Unpair", color = RegentColors.Error) }
                        }
                    }
                } else {
                    RegentCard {
                        @Suppress("DEPRECATION")
                        val clipboard = LocalClipboardManager.current
                        var pasteNote by remember { mutableStateOf<String?>(null) }
                        Text(
                            text = "Connect both devices to Wi-Fi or Tailscale. Scan or paste the pairing invitation from Cloak Desktop (macOS, Windows, or Linux).",
                            style = RegentType.Body14,
                            color = RegentColors.TextMuted,
                        )
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            RegentPrimaryButton(
                                text = "Scan QR",
                                icon = Icons.Rounded.QrCodeScanner,
                                onClick = onPairViaQr,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            RegentSecondaryButton(
                                text = "Setup guide",
                                icon = Icons.Rounded.Devices,
                                onClick = onOpenTrioSetup,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            RegentSecondaryButton(
                                text = "Paste Link",
                                icon = Icons.Rounded.ContentPaste,
                                onClick = {
                                    val clip = clipboard.getText()?.text?.trim().orEmpty()
                                    if (clip.isEmpty()) {
                                        pasteNote = "Clipboard is empty — copy a pairing link from Cloak Desktop first."
                                    } else {
                                        pasteNote = null
                                        onDismiss()
                                        onPastePairingLink(clip)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        pasteNote?.let { note ->
                            Spacer(Modifier.height(8.dp))
                            Text(text = note, style = RegentType.Caption, color = RegentColors.Warning)
                        }
                    }
                }
            }

            if (pairedDevice != null && notificationAccessState != NotificationAccessState.ENABLED) {
                item {
                    RegentNotificationRecoveryNotice(
                        accessState = notificationAccessState,
                        permissionMessage = "Desktop approval alerts are off.",
                        blockedMessage = "Desktop approval alerts are blocked in Android Settings.",
                        onEnable = onRequestNotificationPermission,
                        onOpenSettings = onOpenNotificationSettings,
                    )
                }
            }

            if (controlStatus?.activeAtKeyboard == true) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(RegentColors.Success.copy(alpha = RegentColors.TintFillAlpha))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Keyboard,
                            contentDescription = null,
                            tint = RegentColors.Success,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "Active on Cloak Desktop · phone alerts paused",
                            style = RegentType.MonoSmall,
                            color = RegentColors.Chrome,
                        )
                    }
                }
            }

            // Privy Machine Directory: Cloud Sprites & Account-Linked Desktops (Strict Never-Wake Read)
            if (machineDirectory != null && (machineDirectory.cloakDesktops.isNotEmpty() || machineDirectory.cloudSprites.isNotEmpty())) {
                item {
                    RegentCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RegentSectionEyebrow(
                                text = "Privy Machines",
                                accent = chapter.key,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onRefreshDirectory) {
                                Text("Refresh", color = chapter.key)
                            }
                        }

                        if (machineDirectory.cloakDesktops.isNotEmpty()) {
                            val pairedFps = pairedDevices.mapNotNull { it.fingerprint?.trim()?.lowercase(Locale.US) }.toSet()
                            val pairedIds = pairedDevices.map { it.deviceId }.toSet()
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                machineDirectory.cloakDesktops.forEach { desk ->
                                    val isLocallyPaired = (desk.fingerprint?.trim()?.lowercase(Locale.US) in pairedFps) ||
                                        (desk.deviceId in pairedIds)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(RegentColors.Bg)
                                            .clickable {
                                                if (!isLocallyPaired) {
                                                    onDismiss()
                                                    onPairViaQr()
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Computer,
                                            contentDescription = null,
                                            tint = if (desk.activeAtKeyboard) RegentColors.Success else chapter.key,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = desk.label,
                                                style = RegentType.SemiBold,
                                                color = RegentColors.Chrome,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = listOfNotNull(
                                                    desk.resolvedPlatform.shortLabel,
                                                    desk.tailscaleOrigin?.removePrefix("https://"),
                                                    if (desk.activeAtKeyboard) "At keyboard" else null,
                                                ).joinToString(" · "),
                                                style = RegentType.MonoSmall,
                                                color = RegentColors.TextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        RegentStatusPill(
                                            label = if (isLocallyPaired) "Paired" else "Pair QR",
                                            color = if (isLocallyPaired) RegentColors.Success else chapter.key,
                                        )
                                    }
                                }
                            }
                        }

                        if (machineDirectory.cloudSprites.isNotEmpty()) {
                            if (machineDirectory.cloakDesktops.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                            }
                            Text(
                                text = "Cloud Sprites · sleeping runtimes wake only on tap",
                                style = RegentType.Caption,
                                color = RegentColors.TextMuted,
                            )
                            Spacer(Modifier.height(6.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                machineDirectory.cloudSprites.forEach { sprite ->
                                    val isWaking = wakingMachineId == sprite.id
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(RegentColors.Bg)
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Cloud,
                                            contentDescription = null,
                                            tint = if (sprite.isRunning) RegentColors.Success else RegentColors.TextMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = sprite.displayName,
                                                style = RegentType.SemiBold,
                                                color = RegentColors.Chrome,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = if (isWaking) "Waking cloud sprite…" else sprite.statusLabel,
                                                style = RegentType.MonoSmall,
                                                color = if (sprite.isRunning) RegentColors.Success else RegentColors.TextMuted,
                                            )
                                        }
                                        RegentStatusPill(
                                            label = when {
                                                isWaking -> "Waking…"
                                                sprite.isRunning -> "Open"
                                                else -> "Wake & Open"
                                            },
                                            color = when {
                                                isWaking -> RegentColors.Warning
                                                sprite.isRunning -> RegentColors.Success
                                                else -> chapter.key
                                            },
                                            onClick = if (!isWaking && wakingMachineId == null) {
                                                { onOpenCloudSprite(sprite) }
                                            } else null,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (pairedDevices.size < CloakPairedDevice.MAX_PAIRED_DEVICES) nearbyComputers()
            item { localModel() }

            if (pairedDevice?.confirmed == true && incomingTranscripts.isNotEmpty()) {
                item {
                    RegentSectionEyebrow(text = "Incoming desktop threads", accent = chapter.key)
                }
                items(incomingTranscripts, key = { it.id }) { transcript ->
                    RegentCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = transcript.title, style = RegentType.SemiBold)
                                Text(text = "${transcript.messages.size} message(s)", style = RegentType.Caption)
                            }
                            RegentPrimaryButton(
                                text = "Pull",
                                icon = Icons.Rounded.Download,
                                onClick = { onPullTranscript(transcript); onDismiss() },
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InferenceInspectorSheet(
    route: InferenceRoute,
    modelId: String,
    telemetry: DeviceTelemetrySnapshot,
    redactionEntries: List<RedactionMap.Entry>,
    veniceBalance: VeniceAccountBalance?,
    boundlessGatewayUrl: String,
    onRefreshCloudStatus: () -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            RegentSheetToolbar(
                title = "Runtime Inspector",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp),
            ) {
            item {
                YukonMineralCard(
                    tone = YukonTileTone.MIDNIGHT_STEEL,
                    contentPadding = PaddingValues(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Local Runtime · Telemetry", style = RegentType.Eyebrow, color = RegentColors.MineralInkSecondary)
                        Text(telemetry.thermalLabel, style = RegentType.MonoSmall, color = RegentColors.MineralInkSecondary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(route.displayName, style = RegentType.Title, color = RegentColors.MineralInkPrimary)
                    Text(
                        text = "${"%.1f".format(Locale.US, telemetry.availableRamGb)} / ${"%.1f".format(Locale.US, telemetry.totalRamGb)} GB RAM · ${telemetry.deviceLabel}",
                        style = RegentType.MonoSmall,
                        color = RegentColors.MineralInkSecondary,
                    )
                    Spacer(Modifier.height(10.dp))
                    YukonSteppedFrontierCurve(
                        points = listOf(0.76f, 0.76f, 0.58f, 0.48f, 0.32f, 0.26f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp),
                    )
                }
            }
            item {
                RegentCard {
                    RegentMetricRow("Active Route", route.displayName, valueColor = chapter.key)
                    RegentMetricRow("Model ID", modelId, mono = true)
                    RegentMetricRow("Device", telemetry.deviceLabel)
                    RegentMetricRow(
                        "Memory",
                        "${"%.1f".format(Locale.US, telemetry.availableRamGb)} / ${"%.1f".format(Locale.US, telemetry.totalRamGb)} GB",
                        mono = true,
                    )
                    RegentMetricRow(
                        "Thermal State",
                        telemetry.thermalLabel,
                        valueColor = if (telemetry.thermalSevere) RegentColors.Error else RegentColors.Success,
                    )
                }
            }
            item {
                RegentCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        RegentSectionEyebrow("Cloud providers", accent = chapter.key, modifier = Modifier.weight(1f))
                        TextButton(onClick = onRefreshCloudStatus) { Text("Refresh", color = chapter.key) }
                    }
                    RegentMetricRow(
                        "Venice Credit",
                        veniceBalance?.usdUsdc?.formattedDollars() ?: "Not checked",
                        mono = true,
                    )
                    RegentMetricRow("Boundless Gateway", boundlessGatewayUrl, mono = true)
                }
            }
            item {
                RegentSectionEyebrow(text = "Privacy Shield map (${redactionEntries.size})", accent = RegentColors.Success)
            }
            if (redactionEntries.isEmpty()) {
                item {
                    Text(
                        text = "No aliases substituted in this thread yet. Emails, 0x addresses, ENS names, public IPs, and custom private terms are swapped locally before cloud requests.",
                        style = RegentType.Caption,
                    )
                }
            } else {
                items(redactionEntries, key = { it.placeholder }) { entry ->
                    RegentCard(contentPadding = PaddingValues(12.dp)) {
                        RegentMetricRow(label = entry.placeholder, value = entry.original, mono = true)
                    }
                }
            }
            }
        }
    }
}

internal enum class CloakMeshBadgeTone {
    WARNING,
    VERIFIED,
    LOADED,
    MIRROR,
    NEUTRAL,
}

internal data class CloakMeshBadgeSpec(
    val label: String,
    val tone: CloakMeshBadgeTone,
)

internal fun cloakMeshPillStateDescription(
    model: CloakMeshModel,
    isSelected: Boolean,
    includePinned: Boolean = false,
): String? = buildList {
    if (isSelected) add("Selected")
    if (model.loaded) add("Loaded on desktop")
    else if (includePinned && model.pinned) add("Pinned on desktop")
    val provenance = model.openface
    if (provenance?.hasSecurityCaution == true) {
        provenance.securityCautionLabel?.let { add(it) }
    }
    if (provenance?.normalizedTrustState == "valid_unapproved_signer") {
        add("Unapproved signer, HTTPS only")
    }
}.joinToString(", ").takeIf { it.isNotEmpty() }

internal fun resolveCloakMeshPrimaryBadge(meshModel: CloakMeshModel): CloakMeshBadgeSpec? {
    val provenance = meshModel.openface
    val provenanceBadge = when {
        provenance?.hasSecurityCaution == true -> CloakMeshBadgeSpec(
            label = provenance.securityCautionLabel ?: "Caution",
            tone = CloakMeshBadgeTone.WARNING,
        )
        provenance != null -> when (provenance.normalizedTrustState) {
            "verified_witness" -> {
                val w = provenance.sanitizedVerifiedWitnessCount
                val lbl = if (w > 0) "OpenFace · $w witness${if (w == 1) "" else "es"}" else "OpenFace Verified"
                CloakMeshBadgeSpec(lbl, CloakMeshBadgeTone.VERIFIED)
            }
            "publisher_signed" -> CloakMeshBadgeSpec("Publisher signed", CloakMeshBadgeTone.VERIFIED)
            "regents_curated" -> CloakMeshBadgeSpec("Curated", CloakMeshBadgeTone.VERIFIED)
            "valid_unapproved_signer" -> CloakMeshBadgeSpec("Unapproved signer · HTTPS", CloakMeshBadgeTone.WARNING)
            "custom_mirror" -> CloakMeshBadgeSpec("Custom mirror · HTTPS", CloakMeshBadgeTone.MIRROR)
            "unsigned" -> CloakMeshBadgeSpec("Unsigned", CloakMeshBadgeTone.NEUTRAL)
            else -> null
        }
        else -> null
    }
    return provenanceBadge ?: if (meshModel.loaded) {
        CloakMeshBadgeSpec("Loaded on desktop", CloakMeshBadgeTone.LOADED)
    } else {
        null
    }
}

internal fun formatCloakMeshMetadataLine(
    meshModel: CloakMeshModel,
    fallbackContextWindow: Int,
    fallbackSizeBytes: Long?,
    desktopShortLabel: String,
    showsLoadedBadge: Boolean,
): String = buildList {
    if (meshModel.loaded && !showsLoadedBadge) add("Loaded on desktop")
    val quantLabel = meshModel.quant.ifBlank { meshModel.hardwareFit?.recommendedQuant.orEmpty() }
    if (quantLabel.isNotBlank()) add(quantLabel)
    if (meshModel.sizeBytes > 0L) add("${"%.2f".format(Locale.US, meshModel.sizeBytes / 1e9)} GB")
    meshModel.sanitizedTokPerSec?.let { add("${"%.1f".format(Locale.US, it)} tok/s") }
    meshModel.sanitizedContextWindow?.let { add(if (it >= 1024) "${it / 1024}K ctx" else "$it ctx") }
    meshModel.hardwareFit?.compactFitLabel(desktopShortLabel)?.let { add(it) }
    val prov = meshModel.openface
    if (prov?.isEndangeredSwarm == true) {
        val seeds = prov.sanitizedSeedCount
        add(if (seeds != null) "Endangered ($seeds seed${if (seeds == 1) "" else "s"})" else "Endangered swarm")
    }
    if (prov?.isActivelySeeding == true) add("Seeding")
}.joinToString(" · ").ifBlank {
    "Context: ${fallbackContextWindow / 1024}K" +
        (fallbackSizeBytes?.let { " · ${"%.2f".format(Locale.US, it / 1e9)} GB" } ?: "")
}
