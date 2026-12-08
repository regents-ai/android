package com.regentslabs.mobile.ui.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.local.ExitDiagnosticEntity
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.features.auth.RegentsAccountCard
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import java.util.Locale

@Composable
fun SettingsScreen(
    account: RegentsAccountSummary,
    isSignedIn: Boolean,
    isPreviewSession: Boolean,
    preferences: RegentsPreferences,
    biometricStatusLabel: String,
    hasGuardianBackup: Boolean,
    telemetry: DeviceTelemetrySnapshot,
    localModelStates: List<OnDeviceInferenceEngine.ModelDownloadState>,
    userMdContent: String,
    memoryMdContent: String,
    veniceKeySaved: Boolean,
    boundlessKeySaved: Boolean,
    exitDiagnostics: List<ExitDiagnosticEntity>,
    onMasterPrivacyChange: (Boolean) -> Unit,
    onPrivacySubsystemChange: (RegentPrivacySubsystem, Boolean) -> Unit,
    onPrivacyShieldChange: (Boolean) -> Unit,
    onReviewCloudChange: (Boolean) -> Unit,
    onBiometricLockChange: (Boolean) -> Unit,
    onReduceMotionChange: (Boolean) -> Unit,
    onSaveCustomEntities: (List<String>) -> Unit,
    onSaveLocalMemory: (key: String, content: String) -> Unit,
    onSaveVeniceKey: (String) -> Unit,
    onSaveBoundlessConfig: (gatewayUrl: String, apiKey: String) -> Unit,
    onDownloadLocalModel: (String) -> Unit,
    onCancelLocalModelDownload: () -> Unit,
    onDeleteLocalModel: (String) -> Unit,
    onClearDiagnostics: () -> Unit,
    onOpenGuardian: () -> Unit,
    onOpenSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val privacyState = preferences.privacyState

    var entitiesText by remember(preferences.customPrivateEntities) {
        mutableStateOf(preferences.customPrivateEntities.joinToString(", "))
    }
    var userMdDraft by remember(userMdContent) { mutableStateOf(userMdContent) }
    var memoryMdDraft by remember(memoryMdContent) { mutableStateOf(memoryMdContent) }
    var veniceKeyDraft by remember { mutableStateOf("") }
    var boundlessUrlDraft by remember(preferences.boundlessGatewayUrl) { mutableStateOf(preferences.boundlessGatewayUrl) }
    var boundlessKeyDraft by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = RegentColors.Chrome) }
            Text("Settings & Privacy", style = RegentType.Title)
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                RegentsAccountCard(
                    account = account,
                    isSignedIn = isSignedIn,
                    isPreviewSession = isPreviewSession,
                    onOpenSignIn = onOpenSignIn,
                )
            }

            // Exact 4-Subsystem Universal Privacy Mode State Machine (1:1 with iOS)
            item {
                RegentCard(
                    borderColor = if (privacyState.isMasterEnabled) RegentColors.Success.copy(alpha = 0.5f) else RegentColors.Border,
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        RegentSectionEyebrow("Universal Privacy Mode", accent = RegentColors.Success, modifier = Modifier.weight(1f))
                        RegentStatusPill(privacyState.statusSummary, color = if (privacyState.activeCount > 0) RegentColors.Success else RegentColors.TextMuted)
                    }
                    Spacer(Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Master Privacy Mode",
                        subtitle = "Engages all 4 shields at once while preserving your previous baseline when turned off",
                        checked = privacyState.isMasterEnabled,
                        onCheckedChange = onMasterPrivacyChange,
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegentPrivacySubsystem.entries.forEach { subsystem ->
                            SettingToggleRow(
                                title = subsystem.title,
                                subtitle = subsystem.subtitle,
                                checked = privacyState.isEnabled(subsystem),
                                onCheckedChange = { onPrivacySubsystemChange(subsystem, it) },
                            )
                        }
                    }
                }
            }

            // Security, Cloud Review & Guardian
            item {
                RegentCard {
                    RegentSectionEyebrow("Security, Redaction & Cloud Audit", accent = chapter.key)
                    Spacer(Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Biometric App Lock",
                        subtitle = "$biometricStatusLabel · Locks after 30s in background",
                        checked = preferences.biometricAppLockEnabled,
                        onCheckedChange = onBiometricLockChange,
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Privacy Shield (Cloud Redaction)",
                        subtitle = "Replaces emails, 0x addresses, ENS, IPs & custom terms before cloud send",
                        checked = preferences.privacyShieldEnabled || privacyState.isMasterEnabled,
                        enabled = !privacyState.isMasterEnabled,
                        onCheckedChange = onPrivacyShieldChange,
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Review Cloud Request Before Sending",
                        subtitle = "Opens exact wire payload, SHA-256 fingerprint & alias table before every cloud turn",
                        checked = preferences.reviewBeforeCloudSend,
                        onCheckedChange = onReviewCloudChange,
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Reduce Motion Override",
                        subtitle = "Disables shader ripples, burst sparks & switches Slide-to-Sign to direct tap",
                        checked = preferences.reducedMotionOverride,
                        onCheckedChange = onReduceMotionChange,
                    )
                    Spacer(Modifier.height(12.dp))
                    RegentSecondaryButton(
                        text = if (hasGuardianBackup) "Cloak Vault Guardian (Synced)" else "Cloak Vault Guardian",
                        icon = Icons.Rounded.Shield,
                        onClick = onOpenGuardian,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                RegentCard {
                    RegentSectionEyebrow("Custom Shielded Entities", accent = RegentColors.Success)
                    Spacer(Modifier.height(6.dp))
                    Text("Comma-separated names, projects, or codenames redacted locally as [ENTITY_n].", style = RegentType.Caption)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = entitiesText,
                        onValueChange = { entitiesText = it },
                        placeholder = { Text("Project Falcon, Acme Corp, …", style = RegentType.Caption) },
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    RegentSecondaryButton(
                        text = "Save Custom Entities",
                        onClick = {
                            onSaveCustomEntities(entitiesText.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() })
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                RegentCard {
                    RegentSectionEyebrow("Local Encrypted Memory (USER.md & MEMORY.md)", accent = chapter.key)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = userMdDraft,
                        onValueChange = { userMdDraft = it },
                        label = { Text("USER.md (never sent to cloud)") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = memoryMdDraft,
                        onValueChange = { memoryMdDraft = it },
                        label = { Text("MEMORY.md (never sent to cloud)") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    RegentPrimaryButton(
                        text = "Save Local Memory",
                        onClick = {
                            onSaveLocalMemory("USER.md", userMdDraft)
                            onSaveLocalMemory("MEMORY.md", memoryMdDraft)
                        },
                        accentColor = chapter.key,
                        contentColor = RegentColors.OnAccent,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                RegentCard {
                    RegentSectionEyebrow("Private Cloud Providers (Keystore Sealed)", accent = chapter.key)
                    Spacer(Modifier.height(8.dp))
                    RegentMetricRow(
                        "Venice API Key",
                        if (veniceKeySaved) "Saved in Keystore" else "Optional (Wallet x402 also supported)",
                        valueColor = if (veniceKeySaved) RegentColors.Success else RegentColors.TextMuted,
                    )
                    @Suppress("DEPRECATION")
                    OutlinedTextField(
                        value = veniceKeyDraft,
                        onValueChange = { veniceKeyDraft = it },
                        label = { Text("Venice API key (stored encrypted)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    RegentSecondaryButton(
                        text = "Save Venice Key",
                        enabled = veniceKeyDraft.isNotBlank(),
                        onClick = { onSaveVeniceKey(veniceKeyDraft.trim()); veniceKeyDraft = "" },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = boundlessUrlDraft,
                        onValueChange = { boundlessUrlDraft = it },
                        label = { Text("Boundless MPP Gateway URL (HTTPS)") },
                        singleLine = true,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    @Suppress("DEPRECATION")
                    OutlinedTextField(
                        value = boundlessKeyDraft,
                        onValueChange = { boundlessKeyDraft = it },
                        label = { Text(if (boundlessKeySaved) "Boundless key (saved — enter to replace)" else "Boundless API key (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    RegentSecondaryButton(
                        text = "Save Boundless Config",
                        onClick = { onSaveBoundlessConfig(boundlessUrlDraft.trim(), boundlessKeyDraft.trim()); boundlessKeyDraft = "" },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // On-Device Local Model Hardware + Resumable Downloader
            item {
                RegentCard {
                    RegentSectionEyebrow("On-Device Model Manager", accent = chapter.key)
                    Spacer(Modifier.height(6.dp))
                    RegentMetricRow("Device", telemetry.deviceLabel)
                    RegentMetricRow(
                        "Total / Free RAM",
                        "${"%.1f".format(Locale.US, telemetry.totalRamGb)} GB / ${"%.1f".format(Locale.US, telemetry.availableRamGb)} GB",
                        mono = true,
                    )
                    RegentMetricRow(
                        "Local 4B Gate (>= 7.5 GB)",
                        if (telemetry.meetsLocalModelRamGate) "Eligible" else "Recommend Cloak / Venice",
                        valueColor = if (telemetry.meetsLocalModelRamGate) RegentColors.Success else RegentColors.Warning,
                    )
                    localModelStates.forEach { state ->
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(state.modelId, style = RegentType.Mono)
                                    Text(state.statusLabel, style = RegentType.Caption)
                                }
                                when {
                                    state.downloading -> IconButton(onClick = onCancelLocalModelDownload) {
                                        Icon(Icons.Rounded.Stop, contentDescription = "Cancel download", tint = RegentColors.Error)
                                    }
                                    state.installed -> IconButton(onClick = { onDeleteLocalModel(state.modelId) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete model", tint = RegentColors.Error)
                                    }
                                    else -> IconButton(onClick = { onDownloadLocalModel(state.modelId) }) {
                                        Icon(Icons.Rounded.Download, contentDescription = "Download model", tint = chapter.key)
                                    }
                                }
                            }
                            if (state.downloading || (state.progress > 0f && !state.installed)) {
                                LinearProgressIndicator(
                                    progress = { state.progress },
                                    color = chapter.key,
                                    trackColor = RegentColors.Track,
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                )
                            }
                        }
                    }
                }
            }

            item {
                RegentCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        RegentSectionEyebrow("Memory & Exit Diagnostics (${exitDiagnostics.size})", accent = chapter.key, modifier = Modifier.weight(1f))
                        if (exitDiagnostics.isNotEmpty()) {
                            TextButton(onClick = onClearDiagnostics) { Text("Clear", color = RegentColors.TextMuted) }
                        }
                    }
                    if (exitDiagnostics.isEmpty()) {
                        Text("No low-memory or crash exits recorded.", style = RegentType.Caption)
                    } else {
                        exitDiagnostics.take(5).forEach { diag ->
                            Spacer(Modifier.height(6.dp))
                            RegentMetricRow(label = diag.reasonLabel, value = "PSS ${diag.pssKb / 1024} MB", mono = true)
                        }
                    }
                }
            }

            item {
                if (isSignedIn) {
                    RegentSecondaryButton(
                        text = "Sign Out",
                        icon = Icons.AutoMirrored.Rounded.Logout,
                        onClick = onSignOut,
                        textColor = RegentColors.Error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    RegentPrimaryButton(
                        text = "Sign In",
                        onClick = onOpenSignIn,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = RegentType.SemiBold)
            Text(text = subtitle, style = RegentType.Caption)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = chapter.key, checkedThumbColor = RegentColors.OnAccent),
        )
    }
}
