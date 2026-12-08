package com.regentslabs.mobile.ui.features.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.ActiveGuarantee
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.PreparedCloudRequest
import com.regentslabs.mobile.core.model.SentCloudReceipt
import com.regentslabs.mobile.core.model.SystemPromptPreset
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import java.util.Locale

/**
 * Pre-send Cloud Request Review sheet mirroring `CloudInspectorSheets.swift`:
 * lets users inspect exact provider, SHA-256 fingerprint, replacement aliases,
 * and wire payload before any byte is sent to Venice or Boundless.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreSendCloudReviewSheet(
    prepared: PreparedCloudRequest,
    onApproveAndSend: () -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RegentSheetToolbar(
                title = "Review Cloud Request",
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
                RegentSectionEyebrow("Review Cloud Request", accent = chapter.key)
                Spacer(Modifier.height(4.dp))
                Text("Inspect exact redacted wire payload before sending", style = RegentType.Title)
            }

            item {
                RegentCard(containerColor = RegentColors.Bg) {
                    RegentMetricRow("Destination", prepared.providerName, valueColor = chapter.key)
                    RegentMetricRow("Model", prepared.modelName, mono = true)
                    RegentMetricRow("Transport", prepared.transport)
                    RegentMetricRow("SHA-256", "${prepared.fingerprint.take(16)}…", mono = true)
                    RegentMetricRow("Prior Turns", "${prepared.priorTurnCount}")
                    Spacer(Modifier.height(6.dp))
                    Text(prepared.localContextExcludedNote, style = RegentType.Caption, color = RegentColors.Success)
                }
            }

            if (prepared.replacements.isNotEmpty()) {
                item {
                    RegentSectionEyebrow("Shielded Replacements (${prepared.replacements.size})", accent = RegentColors.Success)
                }
                items(prepared.replacements, key = { it.alias }) { rep ->
                    RegentCard(containerColor = RegentColors.Bg, contentPadding = PaddingValues(12.dp)) {
                        RegentMetricRow(label = rep.alias, value = rep.original, mono = true)
                    }
                }
            }

            item {
                RegentSectionEyebrow("Outbound Wire Messages (${prepared.wireMessages.size})", accent = chapter.key)
            }
            items(prepared.wireMessages, key = { it.id }) { msg ->
                RegentCard(containerColor = RegentColors.Bg, contentPadding = PaddingValues(12.dp)) {
                    Text(msg.role.uppercase(), style = RegentType.Eyebrow, color = chapter.key)
                    Spacer(Modifier.height(4.dp))
                    Text(msg.content, style = RegentType.Mono, color = RegentColors.Prose)
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    RegentSecondaryButton(
                        text = "Cancel",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    RegentPrimaryButton(
                        text = "Approve & Send",
                        onClick = onApproveAndSend,
                        accentColor = chapter.key,
                        contentColor = RegentColors.OnAccent,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            }
        }
    }
}

/**
 * Immutable "What Regents Sent" audit receipt sheet attached to confirmed cloud turns.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SentCloudReceiptSheet(
    receipt: SentCloudReceipt,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RegentSheetToolbar(
                title = "What Regents Sent",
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
                RegentSectionEyebrow("Immutable Cloud Receipt", accent = RegentColors.Success)
                Spacer(Modifier.height(4.dp))
                Text("What Regents Sent", style = RegentType.Title)
            }
            item {
                RegentCard(containerColor = RegentColors.Bg) {
                    RegentMetricRow("Provider", receipt.providerName, valueColor = chapter.key)
                    RegentMetricRow("Model", receipt.modelName, mono = true)
                    RegentMetricRow("Transport", receipt.transport)
                    RegentMetricRow("Details Shielded", "${receipt.replacementCount}")
                    RegentMetricRow("Names Restored Locally", "${receipt.restoredPlaceholderCount}")
                    Spacer(Modifier.height(6.dp))
                    Text(receipt.localContextExcludedNote, style = RegentType.Caption, color = RegentColors.Success)
                }
            }
            if (receipt.replacements.isNotEmpty()) {
                item {
                    RegentSectionEyebrow("Local Alias Substitutions", accent = RegentColors.Success)
                }
                items(receipt.replacements, key = { it.alias }) { rep ->
                    RegentCard(containerColor = RegentColors.Bg, contentPadding = PaddingValues(12.dp)) {
                        RegentMetricRow(rep.alias, rep.original, mono = true)
                    }
                }
            }
            item {
                RegentSectionEyebrow("Exact Wire Payload", accent = chapter.key)
            }
            items(receipt.wireMessages, key = { it.id }) { msg ->
                RegentCard(containerColor = RegentColors.Bg, contentPadding = PaddingValues(12.dp)) {
                    Text(msg.role.uppercase(), style = RegentType.Eyebrow, color = chapter.key)
                    Spacer(Modifier.height(4.dp))
                    Text(msg.content, style = RegentType.Mono)
                }
            }
            }
        }
    }
}

/**
 * LM Studio-style Sampling Parameters, System Prompt Presets, and Active Security Guarantees Rail.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SamplingControlsSheet(
    parameters: InferenceParameters,
    selectedPresetId: String,
    guarantees: List<ActiveGuarantee>,
    onUpdateParameters: (InferenceParameters) -> Unit,
    onSelectSystemPreset: (String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var temp by remember(parameters) { mutableFloatStateOf(parameters.temperature.toFloat()) }
    var topP by remember(parameters) { mutableFloatStateOf(parameters.topP.toFloat()) }
    var maxTokens by remember(parameters) { mutableIntStateOf(parameters.maxTokens) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RegentSheetToolbar(
                title = "Sampling & Security",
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
                RegentSectionEyebrow("Generation & Security Controls", accent = chapter.key)
            }

            item {
                RegentCard(containerColor = RegentColors.Bg) {
                    Text("Sampling Presets", style = RegentType.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegentStatusPill("Balanced", color = chapter.key, onClick = {
                            temp = InferenceParameters.BALANCED.temperature.toFloat()
                            topP = InferenceParameters.BALANCED.topP.toFloat()
                            maxTokens = InferenceParameters.BALANCED.maxTokens
                            onUpdateParameters(InferenceParameters.BALANCED)
                        })
                        RegentStatusPill("Creative", color = chapter.key, onClick = {
                            temp = InferenceParameters.CREATIVE.temperature.toFloat()
                            topP = InferenceParameters.CREATIVE.topP.toFloat()
                            maxTokens = InferenceParameters.CREATIVE.maxTokens
                            onUpdateParameters(InferenceParameters.CREATIVE)
                        })
                        RegentStatusPill("Code", color = chapter.key, onClick = {
                            temp = InferenceParameters.DETERMINISTIC_CODE.temperature.toFloat()
                            topP = InferenceParameters.DETERMINISTIC_CODE.topP.toFloat()
                            maxTokens = InferenceParameters.DETERMINISTIC_CODE.maxTokens
                            onUpdateParameters(InferenceParameters.DETERMINISTIC_CODE)
                        })
                    }

                    Spacer(Modifier.height(12.dp))
                    RegentMetricRow("Temperature", String.format(Locale.US, "%.2f", temp), mono = true)
                    Slider(
                        value = temp,
                        onValueChange = { temp = it },
                        onValueChangeFinished = {
                            onUpdateParameters(parameters.copy(temperature = temp.toDouble()))
                        },
                        valueRange = 0f..1.5f,
                        colors = SliderDefaults.colors(thumbColor = chapter.key, activeTrackColor = chapter.key),
                    )

                    RegentMetricRow("Top-P", String.format(Locale.US, "%.2f", topP), mono = true)
                    Slider(
                        value = topP,
                        onValueChange = { topP = it },
                        onValueChangeFinished = {
                            onUpdateParameters(parameters.copy(topP = topP.toDouble()))
                        },
                        valueRange = 0.1f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = chapter.key, activeTrackColor = chapter.key),
                    )

                    RegentMetricRow("Max Tokens", "$maxTokens", mono = true)
                    Slider(
                        value = maxTokens.toFloat(),
                        onValueChange = { maxTokens = (it.toInt() / 64) * 64 },
                        onValueChangeFinished = {
                            onUpdateParameters(parameters.copy(maxTokens = maxTokens.coerceIn(64, 8192)))
                        },
                        valueRange = 256f..4096f,
                        colors = SliderDefaults.colors(thumbColor = chapter.key, activeTrackColor = chapter.key),
                    )
                }
            }

            item {
                RegentCard(containerColor = RegentColors.Bg) {
                    Text("System Prompt Profile", style = RegentType.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SystemPromptPreset.catalog.forEach { preset ->
                            val active = preset.id == selectedPresetId
                            RegentCard(
                                containerColor = if (active) chapter.keyTintFill else RegentColors.Surface,
                                borderColor = if (active) chapter.key.copy(alpha = 0.5f) else RegentColors.Border,
                                contentPadding = PaddingValues(10.dp),
                                onClick = { onSelectSystemPreset(preset.id) },
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(preset.name, style = RegentType.Medium)
                                    if (active) RegentStatusPill("Active", color = chapter.key)
                                }
                                if (preset.prompt.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(preset.prompt, style = RegentType.Caption, maxLines = 2)
                                }
                            }
                        }
                    }
                }
            }

            item {
                RegentSectionEyebrow("Active Security Guarantees (${guarantees.size})", accent = RegentColors.Success)
            }
            items(guarantees, key = { it.id }) { g ->
                RegentCard(containerColor = RegentColors.Bg, contentPadding = PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = if (g.isStrong) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (g.isStrong) RegentColors.Success else RegentColors.Warning,
                        )
                        Column {
                            Text(g.title, style = RegentType.SemiBold)
                            Text(g.detail, style = RegentType.Caption)
                        }
                    }
                }
            }
            }
        }
    }
}
