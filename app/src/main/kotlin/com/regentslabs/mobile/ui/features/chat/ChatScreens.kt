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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.ChatMessage
import com.regentslabs.mobile.core.model.ChatRole
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.SentCloudReceipt
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.core.security.SecretTripwire
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.network.DiscoveredCloakService
import com.regentslabs.mobile.ui.components.LiveTokenPulseView
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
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
    activeModelId: String = "",
    activeModelName: String,
    privacyShieldEnabled: Boolean,
    strictModeForcesShield: Boolean,
    reviewBeforeCloudSend: Boolean,
    isStreaming: Boolean,
    speakingMessageId: String?,
    pairedCloak: CloakPairedDevice?,
    cloakMeshModels: List<CloakMeshModel> = emptyList(),
    pendingTripwireHits: List<SecretTripwire.TripwireHit>?,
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
) {
    val chapter = LocalRegentChapter.current
    val listState = rememberLazyListState()
    val streamingOverlay by streamingOverlayFlow.collectAsStateWithLifecycle()
    val messages = activeThread?.messages.orEmpty()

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
                        style = RegentType.Body,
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
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RegentStatusPill(
                label = "${activeRoute.badgeLabel} · ${activeModelName.take(18)}",
                color = chapter.key,
                onClick = onOpenModelPicker,
            )
            RegentStatusPill(
                label = if (pairedCloak != null) "Cloak" else "Pair Cloak",
                color = if (pairedCloak != null) RegentColors.Success else RegentColors.TextMuted,
                onClick = onOpenCloakDeck,
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenSamplingControls, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Tune, contentDescription = "Sampling & security controls", tint = RegentColors.TextMuted)
            }
            IconButton(onClick = onOpenInspector, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Info, contentDescription = "Inference inspector", tint = RegentColors.TextMuted)
            }
            IconButton(onClick = onNewThread, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = "New thread", tint = chapter.key)
            }
        }

        if (pairedCloak?.confirmed == true && cloakMeshModels.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 6.dp),
            ) {
                item(key = "cloak_mesh_auto") {
                    val isAuto = activeRoute == InferenceRoute.CLOAK_DESKTOP &&
                        activeModelId == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
                    RegentStatusPill(
                        label = "${pairedCloak.resolvedPlatform.shortLabel} Auto",
                        color = if (isAuto) chapter.key else RegentColors.TextMuted,
                        onClick = { onSelectCloakMeshModel(null) },
                    )
                }
                items(cloakMeshModels, key = { "mesh_${it.id}" }) { model ->
                    val isSelected = activeRoute == InferenceRoute.CLOAK_DESKTOP && activeModelId == model.id
                    val suffix = buildString {
                        if (model.loaded) append(" ●")
                        if (model.quant.isNotBlank()) append(" · ${model.quant}")
                    }
                    RegentStatusPill(
                        label = "${model.name.ifBlank { model.id }.take(18)}$suffix",
                        color = when {
                            isSelected -> chapter.key
                            model.loaded -> RegentColors.Success
                            else -> RegentColors.TextMuted
                        },
                        onClick = { onSelectCloakMeshModel(model.id) },
                    )
                }
            }
        }

        if (threads.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                items(threads, key = { it.id }) { thread ->
                    val selected = thread.id == activeThread?.id
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) chapter.keyTintFill else RegentColors.Surface)
                            .border(
                                1.dp,
                                if (selected) chapter.key.copy(alpha = 0.45f) else RegentColors.Border,
                                CircleShape,
                            )
                            .clickable { onSelectThread(thread.id) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = thread.title.take(24),
                            style = RegentType.Caption,
                            color = if (selected) chapter.key else RegentColors.Prose,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selected && threads.size > 1) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Delete thread",
                                tint = RegentColors.TextMuted,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { onDeleteThread(thread.id) },
                            )
                        }
                    }
                }
            }
        }

        if (messages.isEmpty()) {
            ChatEmptySuggestions(
                route = activeRoute,
                onPickSuggestion = onComposerChange,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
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

        if (pendingAttachments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pendingAttachments.forEach { att ->
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(RegentColors.SurfaceElevated)
                            .border(1.dp, RegentColors.Border, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.AttachFile, contentDescription = null, tint = chapter.key, modifier = Modifier.size(14.dp))
                        Text(text = att.fileName.take(22), style = RegentType.Caption, color = RegentColors.Prose)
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

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(RegentColors.Bg.copy(alpha = 0.94f))
                .border(1.dp, RegentColors.Border)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.clickable(enabled = !strictModeForcesShield) {
                        onTogglePrivacyShield(!privacyShieldEnabled)
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (privacyShieldEnabled || !activeRoute.isCloud) RegentColors.Success else RegentColors.Warning,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = when {
                            !activeRoute.isCloud -> "Local route · Zero cloud egress"
                            reviewBeforeCloudSend -> "Privacy Shield + Pre-send Review ON"
                            strictModeForcesShield -> "Privacy Shield locked ON"
                            privacyShieldEnabled -> "Privacy Shield ON · Aliases restored locally"
                            else -> "Privacy Shield OFF (tap to enable)"
                        },
                        style = RegentType.Caption,
                        color = RegentColors.TextMuted,
                    )
                }
            }

            ChatComposerRow(
                composerTextFlow = composerTextFlow,
                hasAttachments = pendingAttachments.isNotEmpty(),
                isStreaming = isStreaming,
                onComposerChange = onComposerChange,
                onAttachClick = { docPicker.launch(arrayOf("text/*", "application/json", "application/pdf", "*/*")) },
                onSendPrompt = onSendPrompt,
                onStopStreaming = onStopStreaming,
            )
        }
    }
}

/**
 * Isolated composer row collecting [composerTextFlow] locally so keystrokes never recompose
 * the message list, top bar, bottom tab bar, or root navigation host.
 */
@Composable
private fun ChatComposerRow(
    composerTextFlow: StateFlow<String>,
    hasAttachments: Boolean,
    isStreaming: Boolean,
    onComposerChange: (String) -> Unit,
    onAttachClick: () -> Unit,
    onSendPrompt: () -> Unit,
    onStopStreaming: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val composerText by composerTextFlow.collectAsStateWithLifecycle()

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton(
            onClick = onAttachClick,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(Icons.Rounded.AttachFile, contentDescription = "Attach local file", tint = RegentColors.TextMuted)
        }

        OutlinedTextField(
            value = composerText,
            onValueChange = onComposerChange,
            placeholder = { Text("Ask Regents privately…", style = RegentType.Body, color = RegentColors.TextMuted) },
            maxLines = 5,
            shape = RoundedCornerShape(RegentDimens.InputRadius),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = chapter.key,
                unfocusedBorderColor = RegentColors.Border,
                focusedTextColor = RegentColors.Prose,
                unfocusedTextColor = RegentColors.Prose,
                cursorColor = chapter.key,
            ),
            modifier = Modifier.weight(1f),
        )

        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isStreaming -> RegentColors.Error
                        composerText.isNotBlank() || hasAttachments -> chapter.key
                        else -> RegentColors.Track
                    }
                )
                .clickable(enabled = isStreaming || composerText.isNotBlank() || hasAttachments) {
                    if (isStreaming) onStopStreaming() else onSendPrompt()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isStreaming) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                contentDescription = if (isStreaming) "Stop generation" else "Send message",
                tint = RegentColors.OnAccent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ChatEmptySuggestions(
    route: InferenceRoute,
    onPickSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chapter = LocalRegentChapter.current
    val prompts = remember {
        listOf(
            "Check my Base USDC balance and spend policy limits",
            "Summarize waiting payment requests from my paired agents",
            "Draft a private memo with local redaction for alice@regents.sh",
            "Compare On-Device, Cloak Desktop, and Venice TEE routing",
        )
    }
    Column(
        modifier = modifier.padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RegentSectionEyebrow(text = "Private Chat", accent = chapter.key)
        Text(text = "Ask anything with local tools & redaction.", style = RegentType.Title)
        Text(text = route.privacySummary, style = RegentType.Body, color = RegentColors.TextMuted)
        Spacer(Modifier.height(4.dp))
        prompts.forEach { sample ->
            RegentCard(
                onClick = { onPickSuggestion(sample) },
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = sample, style = RegentType.Medium, color = RegentColors.Prose)
            }
        }
    }
}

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
    val isUser = message.role == ChatRole.USER
    var showReasoning by remember(message.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        if (isUser) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(RegentColors.SurfaceElevated)
                    .border(1.dp, RegentColors.Border, RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = message.content, style = RegentType.Body, color = RegentColors.Prose)
                    if (message.attachments.isNotEmpty()) {
                        Text(
                            text = message.attachments.joinToString(" · ") { it.fileName },
                            style = RegentType.Caption,
                            color = chapter.key,
                        )
                    }
                    if (message.redactionCount > 0) {
                        RegentStatusPill(
                            label = "${message.redactionCount} shielded before cloud",
                            color = RegentColors.Success,
                            onClick = onOpenInspector,
                        )
                    }
                }
            }
        } else {
            RegentCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RegentStatusPill(label = message.route?.badgeLabel ?: "LOCAL", color = chapter.key)
                        message.modelId?.let { Text(text = it.take(22), style = RegentType.Caption) }
                    }
                    IconButton(onClick = onToggleSpeak, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (isSpeaking) "Stop reading aloud" else "Read aloud",
                            tint = if (isSpeaking) chapter.key else RegentColors.TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (message.toolTraces.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        message.toolTraces.forEach { trace ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(RegentColors.Bg)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, tint = chapter.key, modifier = Modifier.size(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = trace.toolName, style = RegentType.Mono, color = chapter.key)
                                    Text(text = trace.resultSummary, style = RegentType.Caption, color = RegentColors.TextMuted)
                                }
                            }
                        }
                    }
                }

                val reasoning = message.reasoningContent
                if (!reasoning.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    RegentStatusPill(
                        label = if (showReasoning) "Hide reasoning" else "Reasoning trace (${reasoning.length} chars)",
                        color = RegentColors.TextMuted,
                        onClick = { showReasoning = !showReasoning },
                    )
                    if (showReasoning) {
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(RegentColors.Bg)
                                .padding(10.dp),
                        ) {
                            Text(text = reasoning, style = RegentType.Caption, color = RegentColors.TextMuted)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                if (message.content.isBlank() && message.isStreaming) {
                    LiveTokenPulseView(
                        tokensPerSecond = streamingTokensPerSecond,
                        label = "Thinking privately",
                        accent = chapter.key,
                    )
                } else {
                    AnswerTextView(markdown = message.content)
                    if (message.isStreaming) {
                        Spacer(Modifier.height(8.dp))
                        LiveTokenPulseView(
                            tokensPerSecond = streamingTokensPerSecond,
                            label = "Streaming",
                            accent = chapter.key,
                        )
                    }
                }

                message.errorMessage?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(text = err, style = RegentType.Caption, color = RegentColors.Error)
                }

                message.sentCloudReceipt?.let { receipt ->
                    Spacer(Modifier.height(10.dp))
                    RegentStatusPill(
                        label = receipt.pillLabel,
                        color = RegentColors.Success,
                        onClick = { onOpenSentReceipt(receipt) },
                    )
                }

                val metaParts = buildList {
                    if (message.promptTokens != null || message.completionTokens != null) {
                        add("${message.promptTokens ?: 0} in / ${message.completionTokens ?: 0} out tok")
                    }
                    message.costUsd?.let { add(String.format(Locale.US, "$%.4f", it)) }
                    message.latencyMs?.let { add("${it}ms") }
                    if (message.redactionCount > 0) add("Names restored locally")
                }
                if (metaParts.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(text = metaParts.joinToString(" · "), style = RegentType.Caption, color = RegentColors.TextSubtle)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    models: List<ModelDescriptor>,
    activeRoute: InferenceRoute,
    activeModelId: String,
    pairedCloak: CloakPairedDevice?,
    telemetry: DeviceTelemetrySnapshot,
    veniceConfigured: Boolean,
    onSelect: (InferenceRoute, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val grouped = remember(models) { models.groupBy { it.route } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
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
                    style = RegentType.Caption,
                )
            }

            InferenceRoute.entries.forEach { route ->
                val routeModels = grouped[route].orEmpty()
                if (routeModels.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = route.displayName, style = RegentType.SectionHeader, color = chapter.key)
                            val badge = when (route) {
                                InferenceRoute.CLOAK_DESKTOP -> if (pairedCloak != null) "Paired" else "Pair in Cloak Deck"
                                InferenceRoute.ON_DEVICE -> if (telemetry.meetsLocalModelRamGate) "8GB+ Ready" else "Low RAM"
                                InferenceRoute.VENICE_TEE -> if (veniceConfigured) "API / x402 Ready" else "Wallet x402 / Key"
                                InferenceRoute.BOUNDLESS_MPP -> "Gateway Ready"
                            }
                            RegentStatusPill(label = badge, color = RegentColors.TextMuted)
                        }
                    }

                    items(routeModels, key = { "${it.route}_${it.id}" }) { model ->
                        val selected = model.route == activeRoute && model.id == activeModelId
                        RegentCard(
                            containerColor = if (selected) chapter.keyTintFill else RegentColors.Bg,
                            borderColor = if (selected) chapter.key.copy(alpha = 0.6f) else RegentColors.Border,
                            onClick = { onSelect(model.route, model.id); onDismiss() },
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(text = model.displayName, style = RegentType.SemiBold, modifier = Modifier.weight(1f))
                                if (model.isTeePrivate) RegentStatusPill(label = model.privacyTier.uppercase(), color = RegentColors.Success)
                            }
                            if (model.description.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(text = model.description, style = RegentType.Caption)
                            }
                            Spacer(Modifier.height(4.dp))
                            val pricing = if (model.inputUsdPerMillion != null && model.outputUsdPerMillion != null) {
                                " · $${"%.2f".format(Locale.US, model.inputUsdPerMillion)}/$${"%.2f".format(Locale.US, model.outputUsdPerMillion)} /1M"
                            } else ""
                            Text(
                                text = "Context: ${model.contextWindow / 1024}K" +
                                    (model.sizeBytes?.let { " · ${"%.1f".format(Locale.US, it / 1e9)} GB" } ?: "") + pricing,
                                style = RegentType.Mono,
                                color = RegentColors.TextSubtle,
                            )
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
    pairedDevice: CloakPairedDevice?,
    controlStatus: CloakRemoteControlStatus?,
    meshModels: List<CloakMeshModel> = emptyList(),
    activeRoute: InferenceRoute = InferenceRoute.ON_DEVICE,
    activeModelId: String = "",
    discoveredServices: List<DiscoveredCloakService>,
    isScanningLan: Boolean,
    isBusy: Boolean,
    incomingTranscripts: List<CloakTranscript>,
    canPushActiveThread: Boolean,
    onStartScanLan: () -> Unit,
    onPairViaQr: () -> Unit,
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
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp),
        ) {
            item {
                RegentSectionEyebrow(text = "Cloak Desktop Companion v3", accent = chapter.key)
                Spacer(Modifier.height(4.dp))
                Text(text = "Cross-platform LAN & Tailscale desktop controls", style = RegentType.Title)
            }

            if (pairedDevice?.confirmed == true) {
                item {
                    RegentCard(containerColor = RegentColors.Bg) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RegentSectionEyebrow(
                                text = "Desktop / GPU Rig Models (SSE)",
                                accent = chapter.key,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onRefreshModels) {
                                Text("Refresh", color = chapter.key)
                            }
                        }
                        if (meshModels.isEmpty()) {
                            Text(
                                text = "Tap Refresh to fetch installed models from ${pairedDevice.deviceName} via HMAC-verified /v1/models.",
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
                                )
                                meshModels.forEach { model ->
                                    val selected = activeRoute == InferenceRoute.CLOAK_DESKTOP &&
                                        activeModelId == model.id
                                    val sizeLabel = if (model.sizeBytes > 0L) {
                                        " · ${"%.1f".format(Locale.US, model.sizeBytes / 1e9)}G"
                                    } else ""
                                    val tag = when {
                                        model.loaded -> " ●"
                                        model.pinned -> " ★"
                                        else -> ""
                                    }
                                    RegentStatusPill(
                                        label = "${model.name.ifBlank { model.id }.take(20)}$tag$sizeLabel",
                                        color = when {
                                            selected -> chapter.key
                                            model.loaded -> RegentColors.Success
                                            else -> RegentColors.TextMuted
                                        },
                                        onClick = { onSelectMeshModel(model.id); onDismiss() },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (pairedDevice?.confirmed == true && controlStatus != null) {
                item {
                    RegentCard(
                        containerColor = RegentColors.Bg,
                        borderColor = (if (controlStatus.appsPaused) RegentColors.Warning else RegentColors.Success).copy(alpha = 0.4f),
                    ) {
                        RegentSectionEyebrow(text = "Remote Controls & Idle Earn", accent = chapter.key)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("CloakDoor Connected Apps", style = RegentType.SemiBold)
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
                                onClick = if (!isBusy) ({ onToggleAppsPaused(!controlStatus.appsPaused) }) else null,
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
                                        onClick = if (!isBusy) ({ onToggleEarnServing(provider.id, !provider.isServing) }) else null,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        if (controlStatus.isLocalOnly) {
                            RegentStatusPill(label = "Desktop locked to Local Only", color = RegentColors.Success)
                        } else {
                            RegentSecondaryButton(
                                text = "Lock Desktop to Local Only",
                                enabled = !isBusy,
                                onClick = onLockLocalOnly,
                                borderColor = RegentColors.Error.copy(alpha = 0.45f),
                                textColor = RegentColors.Error,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Pause CloakDoor apps, start or stop idle compute earning (Darkbloom & Antseed), or lock strictly to Local Only. Mobile can never weaken desktop security.",
                            style = RegentType.Caption,
                            color = RegentColors.TextSubtle,
                        )
                    }
                }
            }

            item {
                if (pairedDevice != null) {
                    val platformShort = (controlStatus?.resolvedPlatform ?: pairedDevice.resolvedPlatform).shortLabel
                    RegentCard(containerColor = RegentColors.Bg, borderColor = RegentColors.Success.copy(alpha = 0.35f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Computer, contentDescription = null, tint = RegentColors.Success)
                                Column {
                                    Text(text = pairedDevice.deviceName, style = RegentType.SemiBold)
                                    Text(text = pairedDevice.endpointUrl, style = RegentType.Mono, color = RegentColors.TextMuted)
                                }
                            }
                            RegentStatusPill(
                                label = if (pairedDevice.confirmed) "$platformShort · ${pairedDevice.activeTransport.uppercase()}" else "PENDING",
                                color = if (pairedDevice.confirmed) RegentColors.Success else RegentColors.Warning,
                            )
                        }
                        pairedDevice.tailscaleUrl?.let { ts ->
                            Spacer(Modifier.height(4.dp))
                            Text(text = "Tailscale failover: $ts", style = RegentType.Caption)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            RegentSecondaryButton("Sync Vaults", onClick = onSyncWallets, modifier = Modifier.weight(1f))
                            RegentSecondaryButton("Guardian Sync", onClick = onSyncGuardian, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            RegentPrimaryButton(
                                text = "Push Thread to Desktop",
                                icon = Icons.Rounded.Upload,
                                enabled = canPushActiveThread,
                                onClick = onPushActiveThread,
                                accentColor = chapter.key,
                                contentColor = RegentColors.OnAccent,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            RegentSecondaryButton(
                                text = "Screenshot Search",
                                icon = Icons.Rounded.ImageSearch,
                                onClick = { onDismiss(); onOpenScreenshotSearch() },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onUnpair) { Text("Unpair", color = RegentColors.Error) }
                        }
                    }
                } else {
                    RegentCard(containerColor = RegentColors.Bg) {
                        Text(
                            text = "Pair Cloak Desktop to run local models, push/pull chat threads, search desktop screenshots, sync signed 5-rail wallets, and hold an encrypted .cloakvault Guardian backup.",
                            style = RegentType.Body,
                            color = RegentColors.TextMuted,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            RegentPrimaryButton(
                                text = "Scan Pairing QR",
                                icon = Icons.Rounded.QrCodeScanner,
                                onClick = { onDismiss(); onPairViaQr() },
                                accentColor = chapter.key,
                                contentColor = RegentColors.OnAccent,
                                modifier = Modifier.weight(1f),
                            )
                            RegentSecondaryButton(
                                text = if (isScanningLan) "Scanning…" else "Find on LAN",
                                icon = Icons.Rounded.Refresh,
                                onClick = onStartScanLan,
                            )
                        }
                    }
                }
            }

            if (discoveredServices.isNotEmpty()) {
                item {
                    RegentSectionEyebrow(text = "Discovered on Local Wi-Fi (mDNS TXT)", accent = RegentColors.Success)
                }
                items(discoveredServices, key = { it.endpointUrl }) { svc ->
                    RegentCard(containerColor = RegentColors.Bg) {
                        Text(text = svc.txt?.deviceName ?: svc.serviceName, style = RegentType.SemiBold)
                        Text(text = svc.endpointUrl, style = RegentType.Mono, color = RegentColors.TextMuted)
                        svc.txt?.let { txt ->
                            Text(
                                text = "fp: ${txt.fingerprint}${txt.tailscaleOrigin?.let { " · TS ready" } ?: ""}",
                                style = RegentType.Caption,
                                color = RegentColors.Success,
                            )
                        }
                    }
                }
            }

            if (pairedDevice != null && incomingTranscripts.isNotEmpty()) {
                item {
                    RegentSectionEyebrow(text = "Incoming Desktop Threads (${incomingTranscripts.size})", accent = chapter.key)
                }
                items(incomingTranscripts, key = { it.id }) { transcript ->
                    RegentCard(containerColor = RegentColors.Bg) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = transcript.title, style = RegentType.SemiBold)
                                Text(text = "${transcript.messages.size} message(s)", style = RegentType.Caption)
                            }
                            RegentPrimaryButton(
                                text = "Pull",
                                icon = Icons.Rounded.Download,
                                onClick = { onPullTranscript(transcript); onDismiss() },
                                accentColor = chapter.key,
                                contentColor = RegentColors.OnAccent,
                            )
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
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp),
        ) {
            item { RegentSectionEyebrow(text = "Inference & Privacy Inspector", accent = chapter.key) }
            item {
                RegentCard(containerColor = RegentColors.Bg) {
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
                RegentCard(containerColor = RegentColors.Bg) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        RegentSectionEyebrow("Cloud Providers", accent = chapter.key, modifier = Modifier.weight(1f))
                        TextButton(onClick = onRefreshCloudStatus) { Text("Refresh", color = chapter.key) }
                    }
                    RegentMetricRow(
                        "Venice Balance (USD)",
                        veniceBalance?.usdUsdc?.formattedDollars() ?: "Not checked",
                        mono = true,
                    )
                    veniceBalance?.diem?.let {
                        RegentMetricRow("Venice DIEM", String.format(Locale.US, "%.2f", it), mono = true)
                    }
                    RegentMetricRow("Boundless Gateway", boundlessGatewayUrl, mono = true)
                }
            }
            item {
                RegentSectionEyebrow(text = "Active Privacy Shield Map (${redactionEntries.size})", accent = RegentColors.Success)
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
                    RegentCard(containerColor = RegentColors.Bg, contentPadding = PaddingValues(12.dp)) {
                        RegentMetricRow(label = entry.placeholder, value = entry.original, mono = true)
                    }
                }
            }
        }
    }
}
