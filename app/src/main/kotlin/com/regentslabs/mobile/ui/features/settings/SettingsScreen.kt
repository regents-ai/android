package com.regentslabs.mobile.ui.features.settings

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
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
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.regentslabs.mobile.R
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.DownloadNetworkPolicy
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.data.hardware.DeviceTelemetry
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.local.ExitDiagnosticEntity
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.system.RegentsPrivacyTileService
import com.regentslabs.mobile.system.RegentsQuickChatTileService
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPillPicker
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.theme.RegentAppearance
import com.regentslabs.mobile.ui.theme.YukonTileTone
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.features.auth.RegentsAccountCard
import com.regentslabs.mobile.ui.features.help.RegentHelpButton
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
    networkStatus: NetworkMonitor.Status = NetworkMonitor.Status(),
    localModelStates: List<OnDeviceInferenceEngine.ModelDownloadState>,
    userMdContent: String,
    memoryMdContent: String,
    veniceKeySaved: Boolean,
    boundlessKeySaved: Boolean,
    exitDiagnostics: List<ExitDiagnosticEntity>,
    onMasterPrivacyChange: (Boolean) -> Unit,
    onPrivacySubsystemChange: (RegentPrivacySubsystem, Boolean) -> Unit,
    onAppearanceChange: (RegentAppearance) -> Unit = {},
    onPrivacyShieldChange: (Boolean) -> Unit,
    onReviewCloudChange: (Boolean) -> Unit,
    onBiometricLockChange: (Boolean) -> Unit,
    onReduceMotionChange: (Boolean) -> Unit,
    onSaveCustomEntities: (List<String>) -> Unit,
    onSaveLocalMemory: (key: String, content: String) -> Unit,
    onSaveVeniceKey: (String) -> Unit,
    onSaveBoundlessConfig: (gatewayUrl: String, apiKey: String) -> Unit,
    onDownloadLocalModel: (String, DownloadNetworkPolicy) -> Unit,
    onWaitForWifiModelDownload: (String) -> Unit = {},
    onCancelLocalModelDownload: () -> Unit,
    onDeleteLocalModel: (String) -> Unit,
    onClearDiagnostics: () -> Unit,
    onOpenGuardian: () -> Unit,
    onOpenTrioSetup: () -> Unit = {},
    onOpenAccountDetail: () -> Unit = {},
    onOpenSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onOpenHelp: () -> Unit = {},
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val context = LocalContext.current
    val privacyState = preferences.privacyState
    var tileRequestStatus by remember { mutableStateOf<String?>(null) }
    var pendingMeteredModelId by remember { mutableStateOf<String?>(null) }

    fun requestModelDownload(modelId: String) {
        if (networkStatus.posture.shouldWarnBeforeLargeDownload) {
            pendingMeteredModelId = modelId
        } else {
            onDownloadLocalModel(modelId, DownloadNetworkPolicy.WIFI_ONLY)
        }
    }

    pendingMeteredModelId?.let { modelId ->
        val pendingDescriptor = DefaultModels.curatedModels.firstOrNull { it.id == modelId }
        val pendingName = pendingDescriptor?.displayName ?: modelId
        val pendingSizeNote = pendingDescriptor?.sizeBytes?.let { " (${"%.2f".format(Locale.US, it / 1e9)} GB)" }.orEmpty()
        AlertDialog(
            onDismissRequest = { pendingMeteredModelId = null },
            containerColor = RegentColors.Surface,
            titleContentColor = RegentColors.Chrome,
            textContentColor = RegentColors.Prose,
            title = { Text("Download model over cellular?", style = RegentType.Title) },
            text = {
                Text(
                    text = "Local weights for $pendingName$pendingSizeNote are multi-gigabyte and may use significant cellular or Data Saver allowance. Choose \"Wait for Wi-Fi\" to keep partial progress preserved.",
                    style = RegentType.Body14,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingMeteredModelId = null
                        onDownloadLocalModel(modelId, DownloadNetworkPolicy.ALLOW_METERED)
                    },
                ) {
                    Text("Download Anyway", color = RegentColors.Warning)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingMeteredModelId = null
                        onWaitForWifiModelDownload(modelId)
                    },
                ) {
                    Text("Wait for Wi-Fi", color = chapter.key)
                }
            },
        )
    }

    fun requestAddQuickSettingsTile(
        serviceClass: Class<*>,
        label: String,
        iconRes: Int,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = context.getSystemService(StatusBarManager::class.java)
            if (sbm == null) {
                tileRequestStatus = "Add \"$label\" manually from Quick Settings edit."
                return
            }
            runCatching {
                sbm.requestAddTileService(
                    ComponentName(context, serviceClass),
                    label,
                    Icon.createWithResource(context, iconRes),
                    ContextCompat.getMainExecutor(context),
                ) { resultCode ->
                    tileRequestStatus = when (resultCode) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "$label pinned to Quick Settings."
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "$label is already in Quick Settings."
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "You can add $label later from Quick Settings."
                        else -> "Open Quick Settings, tap Edit and add $label."
                    }
                }
            }.onFailure {
                tileRequestStatus = "Add \"$label\" from Quick Settings edit."
            }
        } else {
            tileRequestStatus = "Swipe down twice, tap Edit and drag \"$label\" onto your shade."
        }
    }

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
            RegentHelpButton(onClick = onOpenHelp)
            Text("Settings & Privacy", style = RegentType.Title, modifier = Modifier.padding(start = 4.dp))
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
                    onOpenDetail = onOpenAccountDetail,
                )
            }

            // Yukon Appearance Selector (Yukon Paper default, Obsidian, System)
            item {
                RegentCard {
                    RegentSectionEyebrow("Appearance", accent = chapter.key)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Choose warm Yukon stone paper, high-contrast Obsidian dark mode, or follow Android system settings.",
                        style = RegentType.Caption,
                        color = RegentColors.TextMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    RegentPillPicker(
                        options = RegentAppearance.entries,
                        selected = preferences.appearance,
                        onSelect = onAppearanceChange,
                        label = { it.label },
                    )
                }
            }

            // Exact 4-Subsystem Universal Privacy Mode State Machine (1:1 with iOS)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (privacyState.isMasterEnabled) {
                        YukonMineralCard(
                            tone = YukonTileTone.DEEP_AMETHYST,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Privacy Shield · Active", style = RegentType.EyebrowSmall, color = RegentColors.MineralInkSecondary)
                                    Text("All 4 privacy shields engaged", style = RegentType.SemiBold, color = RegentColors.MineralInkPrimary)
                                }
                                Text(
                                    text = privacyState.statusSummary,
                                    style = RegentType.MonoSmall,
                                    color = RegentColors.MineralInkPrimary,
                                )
                            }
                        }
                    }
                    RegentCard(
                        borderColor = if (privacyState.isMasterEnabled) RegentColors.Success.copy(alpha = 0.45f) else RegentColors.CardBorder,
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
                    val pairedDevice = preferences.pairedCloakDevice
                    RegentSecondaryButton(
                        text = if (pairedDevice?.confirmed == true) {
                            "Connect Phone, Desktop & Web (${pairedDevice.deviceName})"
                        } else {
                            "Connect Phone, Desktop & Web (Guide)"
                        },
                        icon = Icons.Rounded.Devices,
                        onClick = onOpenTrioSetup,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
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
                    val ramTierLabel = when {
                        telemetry.totalRamGb >= 14.2 -> "16 GB+ Flagship (All Models)"
                        telemetry.totalRamGb >= 10.5 -> "12 GB+ Flagship (Up to E4B)"
                        telemetry.meetsLocalModelRamGate -> "8 GB+ Standard (Nanbeige 4.3 / Gemma 4)"
                        telemetry.totalRamGb >= 3.5 -> "4–6 GB Compact (Qwen 1.5B)"
                        else -> "Recommend Cloak / Venice"
                    }
                    RegentMetricRow(
                        "On-Device RAM Tier",
                        ramTierLabel,
                        valueColor = if (telemetry.meetsLocalModelRamGate) RegentColors.Success else RegentColors.Warning,
                    )
                    val curatedById = remember { DefaultModels.curatedModels.associateBy { it.id } }
                    localModelStates.forEach { state ->
                        val descriptor = curatedById[state.modelId]
                        val minRamGb = descriptor?.let { OnDeviceInferenceEngine.requiredTotalRamGb(it) } ?: 3.5
                        val ramTierChip = when {
                            minRamGb >= 14.2 -> "16 GB+"
                            minRamGb >= 10.5 -> "12 GB+"
                            minRamGb >= 6.8 -> "8 GB+"
                            else -> "4 GB+"
                        }
                        val meetsTier = telemetry.totalRamGb >= minRamGb &&
                            (minRamGb < DeviceTelemetry.MIN_ON_DEVICE_RAM_GB || telemetry.meetsLocalModelRamGate)
                        val sizeLabel = descriptor?.sizeBytes?.let { "${"%.2f".format(Locale.US, it / 1e9)} GB" }
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = descriptor?.displayName ?: state.modelId,
                                        style = RegentType.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (descriptor?.isRecommended == true) {
                                            RegentStatusPill(label = "Recommended", color = chapter.key)
                                        }
                                        RegentStatusPill(
                                            label = if (meetsTier) ramTierChip else "Needs $ramTierChip",
                                            color = if (meetsTier) RegentColors.Success else RegentColors.Warning,
                                        )
                                        if (sizeLabel != null) {
                                            Text(sizeLabel, style = RegentType.MonoSmall, color = RegentColors.TextSubtle)
                                        }
                                    }
                                    Text(state.statusLabel, style = RegentType.Caption)
                                }
                                when {
                                    state.downloading -> IconButton(onClick = onCancelLocalModelDownload) {
                                        Icon(Icons.Rounded.Stop, contentDescription = "Cancel download", tint = RegentColors.Error)
                                    }
                                    state.installed -> IconButton(onClick = { onDeleteLocalModel(state.modelId) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete model", tint = RegentColors.Error)
                                    }
                                    else -> IconButton(onClick = { requestModelDownload(state.modelId) }) {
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
                    RegentSectionEyebrow("Android Quick Access & Link Posture", accent = chapter.key)
                    Spacer(Modifier.height(6.dp))
                    RegentMetricRow(
                        label = "Link Posture",
                        value = networkStatus.statusPillLabel,
                        valueColor = when (networkStatus.posture) {
                            NetworkPosture.OFFLINE -> RegentColors.Error
                            NetworkPosture.CONSTRAINED -> RegentColors.Warning
                            else -> RegentColors.Success
                        },
                    )
                    if (networkStatus.downstreamKbps > 0) {
                        RegentMetricRow(
                            label = "Estimated Downstream",
                            value = if (networkStatus.downstreamKbps >= 1000) {
                                "${"%.1f".format(Locale.US, networkStatus.downstreamKbps / 1000.0)} Mbps"
                            } else {
                                "${networkStatus.downstreamKbps} kbps"
                            },
                            mono = true,
                        )
                    }
                    RegentMetricRow(
                        label = "Live Updates (API 36)",
                        value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) "Active" else "Ongoing notification",
                        valueColor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) RegentColors.Success else RegentColors.TextMuted,
                    )
                    RegentMetricRow(
                        label = "Ask Regents Menu",
                        value = "Highlight text in any app",
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RegentSectionEyebrow("Quick Settings tiles", accent = chapter.key)
                        RegentSecondaryButton(
                            text = "Pin Privacy",
                            onClick = {
                                requestAddQuickSettingsTile(
                                    serviceClass = RegentsPrivacyTileService::class.java,
                                    label = "Regents Privacy",
                                    iconRes = R.drawable.ic_qs_privacy_shield,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        RegentSecondaryButton(
                            text = "Pin Chat",
                            onClick = {
                                requestAddQuickSettingsTile(
                                    serviceClass = RegentsQuickChatTileService::class.java,
                                    label = "Regents Chat",
                                    iconRes = R.drawable.ic_qs_regents_crown,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (tileRequestStatus != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(text = tileRequestStatus.orEmpty(), style = RegentType.Caption, color = chapter.key)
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
