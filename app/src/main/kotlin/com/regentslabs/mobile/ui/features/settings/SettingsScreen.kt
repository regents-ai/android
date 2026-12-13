package com.regentslabs.mobile.ui.features.settings

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.regentslabs.mobile.R
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.DownloadNetworkPolicy
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.RegentPrivacySubsystem
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.data.hardware.DeviceTelemetrySnapshot
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.data.hardware.NotificationAccessState
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.local.ExitDiagnosticEntity
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.system.RegentsPrivacyTileService
import com.regentslabs.mobile.system.RegentsQuickChatTileService
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentNotificationRecoveryNotice
import com.regentslabs.mobile.ui.components.RegentPillPicker
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.theme.RegentAppearance
import com.regentslabs.mobile.ui.theme.YukonTileTone
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.components.middleTruncateFileName
import com.regentslabs.mobile.ui.features.auth.RegentsAccountCard
import com.regentslabs.mobile.ui.features.help.RegentHelpButton
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
    modelControls: @Composable (String) -> Unit,
    notificationAccessState: NotificationAccessState = NotificationAccessState.ENABLED,
    onRequestNotificationPermission: () -> Unit = {},
    onOpenNotificationSettings: () -> Unit = {},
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
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Text("Privacy Shield", style = RegentType.EyebrowSmall, color = RegentColors.MineralInkSecondary)
                            Text(privacyState.statusSummary, style = RegentType.SemiBold, color = RegentColors.MineralInkPrimary)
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
                    Text("RAM tier", style = RegentType.Body14, color = RegentColors.TextMuted)
                    Text(
                        ramTierLabel,
                        style = RegentType.Medium,
                        color = if (telemetry.meetsLocalModelRamGate) RegentColors.Success else RegentColors.Warning,
                    )
                    localModelStates.forEach { state ->
                        val descriptor = DefaultModels.curatedModels.firstOrNull { it.id == state.modelId } ?: return@forEach
                        Spacer(Modifier.height(16.dp))
                        Text(descriptor.displayName, style = RegentType.SemiBold.copy(textDirection = TextDirection.Content))
                        modelControls(state.modelId)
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
                    val isApi36LiveUpdates = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
                    val notificationStatusLabel = when (notificationAccessState) {
                        NotificationAccessState.ENABLED -> if (isApi36LiveUpdates) "Active" else "Ongoing notification"
                        NotificationAccessState.PERMISSION_NEEDED -> "Permission needed"
                        NotificationAccessState.BLOCKED_IN_SETTINGS -> "Blocked in Settings"
                    }
                    val notificationStatusColor = when (notificationAccessState) {
                        NotificationAccessState.ENABLED -> RegentColors.Success
                        NotificationAccessState.PERMISSION_NEEDED,
                        NotificationAccessState.BLOCKED_IN_SETTINGS,
                        -> RegentColors.Warning
                    }
                    RegentMetricRow(
                        label = if (isApi36LiveUpdates) "Live Updates (API 36)" else "Notifications",
                        value = notificationStatusLabel,
                        valueColor = notificationStatusColor,
                    )
                    if (notificationAccessState != NotificationAccessState.ENABLED) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (notificationAccessState == NotificationAccessState.BLOCKED_IN_SETTINGS) {
                                "Notifications are turned off in Android Settings. Enable them for model download progress and biometric approval alerts."
                            } else {
                                "Allow notifications for model download progress, Wi-Fi auto-resume, and biometric approval alerts."
                            },
                            style = RegentType.Caption.copy(textDirection = TextDirection.Content),
                            color = RegentColors.TextMuted,
                        )
                        Spacer(Modifier.height(8.dp))
                        RegentSecondaryButton(
                            text = if (notificationAccessState == NotificationAccessState.BLOCKED_IN_SETTINGS) {
                                "Open Notification Settings"
                            } else {
                                "Enable Notifications"
                            },
                            icon = if (notificationAccessState == NotificationAccessState.BLOCKED_IN_SETTINGS) {
                                Icons.Rounded.NotificationsOff
                            } else {
                                Icons.Rounded.NotificationsActive
                            },
                            onClick = if (notificationAccessState == NotificationAccessState.BLOCKED_IN_SETTINGS) {
                                onOpenNotificationSettings
                            } else {
                                onRequestNotificationPermission
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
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

@Composable
internal fun LocalModelControls(
    descriptor: ModelDescriptor,
    state: OnDeviceInferenceEngine.ModelDownloadState,
    network: NetworkMonitor.Status,
    localOnly: Boolean,
    totalRamGb: Double,
    otherTransfer: Boolean,
    onDownload: (String, DownloadNetworkPolicy) -> Unit,
    onWait: (String) -> Unit,
    onCancel: (String) -> Unit,
    onCheck: (String) -> Unit,
    onImport: (String) -> Unit,
    onDelete: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    notificationAccessState: NotificationAccessState = NotificationAccessState.ENABLED,
    onOpenNotificationSettings: () -> Unit = {},
) {
    val chapter = LocalRegentChapter.current
    val id = state.modelId
    val source = descriptor.downloadUrl
    val minRam = OnDeviceInferenceEngine.requiredTotalRamGb(descriptor)
    val size = descriptor.sizeBytes?.let { "%.2f GB".format(Locale.US, it / 1e9) }.orEmpty()
    var confirmMetered by remember(id, state.downloading, network.readyForModelDownload) { mutableStateOf(false) }
    var confirmRemove by remember(id, state.installed, state.hasResidualFiles, state.downloading, state.waitingForWifi) { mutableStateOf(false) }
    val isRemoving = state.statusLabel == "Removing…"
    val operationRestriction = when {
        isRemoving -> "Removing local model weights…"
        otherTransfer -> "Finish or cancel the other model operation first."
        else -> null
    }
    val downloadRestriction = when {
        operationRestriction != null -> operationRestriction
        state.hasUsableFile -> null
        totalRamGb < minRam -> "Android reports ${"%.1f".format(Locale.US, totalRamGb)} GB of RAM. This model needs at least ${"%.1f".format(Locale.US, minRam)} GB to run."
        localOnly -> "Downloads are off in Local-Only mode."
        !network.isOnline -> "Connect to the internet to download."
        source == null -> "No download available."
        else -> null
    }
    val visibleRestriction = if (state.hasUsableFile) operationRestriction else downloadRestriction

    if (confirmMetered) {
        AlertDialog(
            onDismissRequest = { confirmMetered = false },
            title = {
                Text(
                    "Download on this connection?",
                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                )
            },
            text = {
                Text(
                    downloadRestriction ?: "${descriptor.displayName} ($size) may use mobile data or a limited connection.",
                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                )
            },
            confirmButton = {
                TextButton(enabled = downloadRestriction == null, onClick = {
                    confirmMetered = false
                    onDownload(id, DownloadNetworkPolicy.ALLOW_METERED)
                }) { Text("Download anyway") }
            },
            dismissButton = {
                TextButton(onClick = { confirmMetered = false }) { Text("Cancel") }
            },
        )
    }

    if (confirmRemove) {
        val clearingResidualOnly = !state.installed && state.hasResidualFiles
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = {
                Text(
                    if (clearingResidualOnly) {
                        "Clear partial download for ${descriptor.displayName}?"
                    } else {
                        "Remove ${descriptor.displayName}?"
                    },
                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                )
            },
            text = {
                Text(
                    when {
                        clearingResidualOnly ->
                            "Delete leftover partial download files for ${descriptor.displayName} to reclaim storage."
                        state.installedFailure != null ->
                            "Delete the corrupted local model weights from this device so you can free space or download a verified copy."
                        else ->
                            "Delete the local model weights from this device. You can download or import them again anytime."
                    },
                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = operationRestriction == null,
                    onClick = {
                        confirmRemove = false
                        onDelete(id)
                    },
                ) { Text(if (clearingResidualOnly) "Clear" else "Remove", color = RegentColors.Error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("Cancel") }
            },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (descriptor.isRecommended && totalRamGb >= minRam) {
            RegentStatusPill("Recommended", color = chapter.key)
        }
        val status = when {
            isRemoving -> state.statusLabel
            state.waitingForWifi && !state.downloading -> when {
                state.installedFailure != null -> "Waiting for Wi-Fi · will replace corrupted copy"
                state.installedBytes > 0 -> "Waiting for Wi-Fi · ${state.installedBytes / (1024 * 1024)} MB saved"
                else -> state.statusLabel
            }
            state.failure != null -> state.failure
            else -> state.statusLabel
        }
        val showFailureColor = !isRemoving && state.failure != null && !(state.waitingForWifi && !state.downloading)
        val distinctInstalledFailure = state.installedFailure
            ?.takeIf { inst -> showFailureColor && state.transferFailure != null && !state.transferFailure.contains(inst) }
        if (state.installed || state.downloading || state.waitingForWifi || state.failure != null || state.installedBytes > 0 || state.hasResidualFiles) {
            if (showFailureColor) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = RegentColors.Error,
                        modifier = Modifier.size(16.dp).padding(top = 1.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = status,
                            style = RegentType.Caption.copy(textDirection = TextDirection.Content),
                            color = RegentColors.Error,
                        )
                        if (distinctInstalledFailure != null) {
                            Text(
                                text = distinctInstalledFailure,
                                style = RegentType.Caption.copy(textDirection = TextDirection.Content),
                                color = RegentColors.Error,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = status,
                    style = RegentType.Caption.copy(textDirection = TextDirection.Content),
                    color = RegentColors.Prose,
                )
            }
        }
        if ((!state.installed || state.fromFile && state.downloading) && state.progress > 0f) {
            LinearProgressIndicator(
                progress = { state.progress.coerceIn(0f, 1f) },
                color = chapter.key,
                trackColor = RegentColors.Track,
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
            )
        }
        if (!state.downloading && visibleRestriction != null) {
            Text(visibleRestriction, style = RegentType.Caption.copy(textDirection = TextDirection.Content), color = RegentColors.TextMuted)
        }
        if (state.hasUsableFile && !state.downloading && source != null) {
            Text(
                text = source.substringAfterLast('/'),
                style = RegentType.MonoSmall.copy(textDirection = TextDirection.Ltr),
                color = RegentColors.TextMuted,
            )
        }
        if ((state.downloading || state.waitingForWifi) &&
            notificationAccessState == NotificationAccessState.BLOCKED_IN_SETTINGS
        ) {
            RegentNotificationRecoveryNotice(
                accessState = notificationAccessState,
                permissionMessage = "",
                blockedMessage = "Progress notifications are blocked in Android Settings.",
                onEnable = onOpenNotificationSettings,
                onOpenSettings = onOpenNotificationSettings,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (state.downloading || state.waitingForWifi) {
                TextButton(onClick = { onCancel(id) }) {
                    Text(if (state.fromFile || state.waitingForWifi || state.verifying) "Cancel" else "Pause")
                }
            }
            if (!state.downloading && !state.waitingForWifi && !isRemoving) {
                TextButton(enabled = !otherTransfer, onClick = { onImport(id) }) {
                    val action = when {
                        state.installedFailure != null -> "Replace from file"
                        state.fromFile && state.failure != null -> "Retry import"
                        state.installed -> "Replace from file"
                        else -> "Import file"
                    }
                    Text(action, style = LocalTextStyle.current.copy(textDirection = TextDirection.Content))
                }
            }
            if (!state.downloading && !isRemoving && state.hasUsableFile) {
                TextButton(enabled = operationRestriction == null, onClick = { onCheck(id) }) {
                    Text("Check files", style = LocalTextStyle.current.copy(textDirection = TextDirection.Content))
                }
            } else if (!state.downloading && !isRemoving) {
                val action = when {
                    state.waitingForWifi -> "Download anyway"
                    state.installedFailure != null -> "Retry download"
                    state.failure != null && !state.fromFile -> "Retry download"
                    state.installedBytes > 0 -> "Resume"
                    else -> "Download"
                }
                val downloadLabel = if (size.isNotEmpty()) "$action · $size" else action
                TextButton(enabled = downloadRestriction == null, onClick = {
                    if (network.readyForModelDownload) onDownload(id, DownloadNetworkPolicy.WIFI_ONLY)
                    else confirmMetered = true
                }) { Text(downloadLabel, style = LocalTextStyle.current.copy(textDirection = TextDirection.Content)) }
                if (!network.readyForModelDownload && !state.waitingForWifi && downloadRestriction == null) {
                    TextButton(onClick = { onWait(id) }) {
                        Text("Wait for Wi-Fi", style = LocalTextStyle.current.copy(textDirection = TextDirection.Content))
                    }
                }
            }
            if ((state.installed || state.hasResidualFiles) && !state.downloading && !state.waitingForWifi && !isRemoving) {
                val deleteTint = if (operationRestriction == null) RegentColors.Error else RegentColors.TextSubtle
                TextButton(enabled = operationRestriction == null, onClick = { confirmRemove = true }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = deleteTint)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (state.installed) "Remove model" else "Clear partial download",
                        color = deleteTint,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                    )
                }
            }
        }
        if (!state.hasUsableFile && source != null) {
            ModelSourceRow(
                sourceUrl = source,
                onOpenUrl = onOpenUrl,
            )
        }
    }
}

@Composable
private fun ModelSourceRow(
    sourceUrl: String,
    onOpenUrl: (String) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember(sourceUrl) { mutableStateOf(false) }
    var copyTick by remember(sourceUrl) { mutableIntStateOf(0) }

    LaunchedEffect(copyTick) {
        if (copyTick > 0) {
            delay(1500L)
            copied = false
        }
    }

    val sourceTitle = remember(sourceUrl) { readableModelSourceLabel(sourceUrl) }
    val compactUrl = remember(sourceUrl) { compactModelSourceUrl(sourceUrl) }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = sourceTitle,
            style = RegentType.Caption.copy(textDirection = TextDirection.Content),
            color = RegentColors.TextMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClickLabel = "Open source URL") { onOpenUrl(sourceUrl) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = compactUrl,
                    style = RegentType.MonoSmall.copy(textDirection = TextDirection.Ltr),
                    color = chapter.key,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = chapter.key,
                    modifier = Modifier.size(14.dp),
                )
            }
            val copyColor = if (copied) RegentColors.Success else RegentColors.Chrome
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Copy download URL") {
                        clipboard.setText(AnnotatedString(sourceUrl))
                        copied = true
                        copyTick += 1
                    }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    tint = copyColor,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (copied) "Copied" else "Copy URL",
                    style = RegentType.MonoSmall.copy(textDirection = TextDirection.Content),
                    color = copyColor,
                    maxLines = 1,
                )
            }
        }
    }
}

internal fun readableModelSourceLabel(sourceUrl: String): String {
    val parsed = sourceUrl.toHttpUrlOrNull()
    val hostLabel = when (parsed?.host?.lowercase(Locale.US)) {
        "huggingface.co", "www.huggingface.co" -> "Hugging Face"
        null -> "Source"
        else -> parsed.host
    }
    val fileName = parsed?.pathSegments?.lastOrNull { it.isNotBlank() }
        ?: sourceUrl.substringAfterLast('/').takeIf { it.isNotBlank() }
        ?: return hostLabel
    return "$hostLabel · ${middleTruncateFileName(fileName, maxChars = 34)}"
}

internal fun compactModelSourceUrl(sourceUrl: String): String {
    val parsed = sourceUrl.toHttpUrlOrNull() ?: return middleTruncateFileName(sourceUrl, maxChars = 36)
    val host = parsed.host
    val fileName = parsed.pathSegments.lastOrNull { it.isNotBlank() }
        ?: return host
    return "$host/…/${middleTruncateFileName(fileName, maxChars = 24)}"
}
