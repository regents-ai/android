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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyMode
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
    onPrivacyModeChange: (RegentUniversalPrivacyMode) -> Unit,
    onPrivacyShieldChange: (Boolean) -> Unit,
    onBiometricLockChange: (Boolean) -> Unit,
    onReduceMotionChange: (Boolean) -> Unit,
    onSaveCustomEntities: (List<String>) -> Unit,
    onSaveLocalMemory: (key: String, content: String) -> Unit,
    onSaveVeniceKey: (String) -> Unit,
    onSaveBoundlessConfig: (gatewayUrl: String, apiKey: String) -> Unit,
    onDeleteLocalModel: (String) -> Unit,
    onClearDiagnostics: () -> Unit,
    onOpenGuardian: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = RegentColors.Chrome)
            }
            Text("Settings & Privacy", style = RegentType.Title)
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Account
            item {
                RegentsAccountCard(account = account, isPreviewSession = isPreviewSession)
            }

            // Universal Privacy Mode
            item {
                RegentCard {
                    RegentSectionEyebrow("Universal Privacy Mode", accent = chapter.key)
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegentUniversalPrivacyMode.entries.forEach { mode ->
                            val selected = preferences.privacyMode == mode
                            RegentCard(
                                containerColor = if (selected) chapter.keyTintFill else RegentColors.Bg,
                                borderColor = if (selected) chapter.key.copy(alpha = 0.55f) else RegentColors.Border,
                                contentPadding = PaddingValues(12.dp),
                                onClick = { onPrivacyModeChange(mode) },
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(mode.title, style = RegentType.SemiBold)
                                    if (selected) RegentStatusPill("Active", color = chapter.key)
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(mode.summary, style = RegentType.Caption)
                            }
                        }
                    }
                }
            }

            // Security, Biometrics & Guardian
            item {
                RegentCard {
                    RegentSectionEyebrow("Security & Hardware", accent = chapter.key)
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
                        subtitle = if (preferences.privacyMode.forcesPrivacyShield) {
                            "Locked ON by Strict Privacy Mode"
                        } else {
                            "Replaces emails, 0x addresses, ENS, IPs & custom terms before cloud send"
                        },
                        checked = preferences.privacyShieldEnabled || preferences.privacyMode.forcesPrivacyShield,
                        enabled = !preferences.privacyMode.forcesPrivacyShield,
                        onCheckedChange = onPrivacyShieldChange,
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

            // Custom Private Entities for Privacy Shield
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
                            val parsed = entitiesText.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                            onSaveCustomEntities(parsed)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Private Local Memory (USER.md / MEMORY.md)
            item {
                RegentCard {
                    RegentSectionEyebrow("Local Encrypted Memory (USER.md & MEMORY.md)", accent = chapter.key)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = userMdDraft,
                        onValueChange = { userMdDraft = it },
                        label = { Text("USER.md") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = memoryMdDraft,
                        onValueChange = { memoryMdDraft = it },
                        label = { Text("MEMORY.md") },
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

            // Private Cloud Credentials (Tink Android Keystore)
            item {
                RegentCard {
                    RegentSectionEyebrow("Private Cloud Providers (Keystore Sealed)", accent = chapter.key)
                    Spacer(Modifier.height(8.dp))
                    RegentMetricRow(
                        "Venice API Key",
                        if (veniceKeySaved) "Saved in Keystore" else "Not configured",
                        valueColor = if (veniceKeySaved) RegentColors.Success else RegentColors.TextMuted,
                    )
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
                        onClick = {
                            onSaveVeniceKey(veniceKeyDraft.trim())
                            veniceKeyDraft = ""
                        },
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
                        onClick = {
                            onSaveBoundlessConfig(boundlessUrlDraft.trim(), boundlessKeyDraft.trim())
                            boundlessKeyDraft = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // On-Device Local Model Telemetry & Storage
            item {
                RegentCard {
                    RegentSectionEyebrow("On-Device Model Hardware", accent = chapter.key)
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
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(state.modelId, style = RegentType.Mono)
                                Text(state.statusLabel, style = RegentType.Caption)
                            }
                            if (state.installed) {
                                IconButton(onClick = { onDeleteLocalModel(state.modelId) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete model", tint = RegentColors.Error)
                                }
                            }
                        }
                    }
                }
            }

            // Process Exit / OOM Diagnostics
            item {
                RegentCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RegentSectionEyebrow("Memory & Exit Diagnostics (${exitDiagnostics.size})", accent = chapter.key, modifier = Modifier.weight(1f))
                        if (exitDiagnostics.isNotEmpty()) {
                            TextButton(onClick = onClearDiagnostics) {
                                Text("Clear", color = RegentColors.TextMuted)
                            }
                        }
                    }
                    if (exitDiagnostics.isEmpty()) {
                        Text("No low-memory or crash exits recorded.", style = RegentType.Caption)
                    } else {
                        exitDiagnostics.take(5).forEach { diag ->
                            Spacer(Modifier.height(6.dp))
                            RegentMetricRow(
                                label = diag.reasonLabel,
                                value = "PSS ${diag.pssKb / 1024} MB",
                                mono = true,
                            )
                        }
                    }
                }
            }

            // Sign Out
            item {
                RegentSecondaryButton(
                    text = "Sign Out",
                    icon = Icons.AutoMirrored.Rounded.Logout,
                    onClick = onSignOut,
                    borderColor = RegentColors.Error.copy(alpha = 0.45f),
                    textColor = RegentColors.Error,
                    modifier = Modifier.fillMaxWidth(),
                )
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = RegentType.SemiBold)
            Text(text = subtitle, style = RegentType.Caption)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = chapter.key,
                checkedThumbColor = RegentColors.OnAccent,
            ),
        )
    }
}
