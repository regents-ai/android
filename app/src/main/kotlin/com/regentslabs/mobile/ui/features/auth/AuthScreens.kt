package com.regentslabs.mobile.ui.features.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.BuildConfig
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.TechtreeUpliftOrder
import com.regentslabs.mobile.ui.components.RegentBackdrop
import com.regentslabs.mobile.ui.components.RegentBackdropStyle
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentCopyLabel
import com.regentslabs.mobile.ui.components.RegentDivider
import com.regentslabs.mobile.ui.components.RegentDividerTone
import com.regentslabs.mobile.ui.components.RegentEmblem
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPillPicker
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.components.YukonTriangleNodes
import com.regentslabs.mobile.ui.components.normalizeDisplayName
import com.regentslabs.mobile.ui.components.pluralize
import com.regentslabs.mobile.ui.theme.YukonTileTone
import com.regentslabs.mobile.ui.features.help.RegentHelpButton
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType

enum class AuthOtpMethod(val label: String) {
    EMAIL("Email"),
    SMS("SMS"),
}

/**
 * Exact 1:1 port of Regents iOS 3.0 `SignInView.swift` presented as a dark modal sheet
 * over `RegentBackdrop(.glows)` — centered `RegentEmblem` crown, chapter-colored Display title,
 * solid white primary CTA, translucent Track secondary CTA, single QR scan card,
 * and segmented Email/SMS one-time code entry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignInSheet(
    privyConfigured: Boolean,
    isBusy: Boolean,
    otpSentTarget: String?,
    errorMessage: String?,
    onPasskeySignIn: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSendEmailOtp: (String) -> Unit,
    onVerifyEmailOtp: (String, String) -> Unit,
    onSendSmsOtp: (String) -> Unit,
    onVerifySmsOtp: (String, String) -> Unit,
    onScanQr: () -> Unit,
    onContinueLocalSession: () -> Unit,
    onResetOtp: () -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    // S5: Preserve OTP form state across rotation via rememberSaveable and derive effective target safely.
    var method by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(AuthOtpMethod.EMAIL) }
    var identifier by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var otpCode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var previewCodeSent by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    val effectiveIdentifier = (otpSentTarget ?: identifier).trim()

    val showsForm = privyConfigured || BuildConfig.DEBUG
    val codeSent = otpSentTarget != null || previewCodeSent

    val stepTitle = when {
        !codeSent -> "Sign in to Regents"
        !privyConfigured && BuildConfig.DEBUG -> "Verification preview"
        method == AuthOtpMethod.EMAIL -> "Check your email"
        else -> "Check your messages"
    }
    val instructions = when {
        !codeSent -> "Open your Base smart account in seconds with Google, Passkey, QR, or a one-time code."
        !privyConfigured && BuildConfig.DEBUG -> "Enter any six-digit code to open your preview workspace."
        else -> "Enter the six-digit code sent to ${otpSentTarget ?: identifier}."
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!isBusy) {
                onResetOtp()
                onDismiss()
            }
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius)),
        ) {
            RegentBackdrop(
                chapter = chapter,
                style = RegentBackdropStyle.GLOWS,
                modifier = Modifier.matchParentSize(),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // Sheet Top Toolbar ("Close" + "?" on leading edge — matching iOS Build 24 SignInView)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss, enabled = !isBusy) {
                        Text(
                            text = "Close",
                            style = RegentType.Medium,
                            color = RegentColors.Chrome,
                        )
                    }
                    RegentHelpButton(onClick = onOpenHelp)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp)
                        .padding(top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    // Centered Hero (UNBOXED — exact SignInView.swift)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RegentEmblem(
                            modifier = Modifier
                                .padding(bottom = 6.dp)
                                .size(width = 40.dp, height = 24.dp),
                            color = chapter.key,
                        )
                        Text(
                            text = stepTitle,
                            style = RegentType.Display,
                            color = chapter.key,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = instructions,
                            style = RegentType.Body,
                            color = chapter.keyMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 300.dp),
                        )
                    }

                    if (showsForm) {
                        if (codeSent) {
                            // 6-digit verification step
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                RegentCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "Verification code",
                                        style = RegentType.Medium.copy(fontSize = 14.sp),
                                        color = chapter.key,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(RegentDimens.CardRadius))
                                            .background(RegentColors.Bg)
                                            .padding(horizontal = 12.dp, vertical = 14.dp),
                                    ) {
                                        if (otpCode.isEmpty()) {
                                            Text(
                                                text = "000000",
                                                style = RegentType.Mono.copy(fontSize = 22.sp, letterSpacing = 4.sp),
                                                color = RegentColors.TextSubtle,
                                            )
                                        }
                                        BasicTextField(
                                            value = otpCode,
                                            onValueChange = { otpCode = it.filter(Char::isDigit).take(6) },
                                            enabled = !isBusy,
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            textStyle = RegentType.Mono.copy(
                                                fontSize = 22.sp,
                                                letterSpacing = 4.sp,
                                                color = RegentColors.Prose,
                                            ),
                                            cursorBrush = SolidColor(chapter.key),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }

                                RegentPrimaryButton(
                                    text = "Verify & Open Wallet",
                                    loading = isBusy,
                                    enabled = otpCode.length == 6 && (effectiveIdentifier.isNotEmpty() || (!privyConfigured && BuildConfig.DEBUG)),
                                    onClick = {
                                        if (!privyConfigured && BuildConfig.DEBUG) {
                                            onContinueLocalSession()
                                        } else if (method == AuthOtpMethod.EMAIL) {
                                            onVerifyEmailOtp(effectiveIdentifier, otpCode)
                                        } else {
                                            onVerifySmsOtp(effectiveIdentifier, otpCode)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                RegentSecondaryButton(
                                    text = "Use a different ${if (method == AuthOtpMethod.EMAIL) "email address" else "number"}",
                                    enabled = !isBusy,
                                    onClick = {
                                        previewCodeSent = false
                                        otpCode = ""
                                        onResetOtp()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else {
                            // Instant Auth Stack (UNBOXED — white primary + Track secondary + QR card)
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                RegentPrimaryButton(
                                    text = if (isBusy) "Signing in…" else "Continue with Google",
                                    icon = Icons.Rounded.AccountCircle,
                                    loading = isBusy,
                                    onClick = {
                                        if (privyConfigured) onGoogleSignIn() else onContinueLocalSession()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                RegentSecondaryButton(
                                    text = "Continue with Passkey",
                                    icon = Icons.Rounded.Key,
                                    enabled = !isBusy,
                                    onClick = {
                                        if (privyConfigured) onPasskeySignIn() else onContinueLocalSession()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                ScanQrRowCard(
                                    enabled = !isBusy,
                                    onClick = onScanQr,
                                )
                            }

                            // "─── or use a one-time code ───"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RegentDivider(
                                    tone = RegentDividerTone.BORDER,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "or use a one-time code",
                                    style = RegentType.Caption,
                                    color = RegentColors.TextMuted,
                                )
                                RegentDivider(
                                    tone = RegentDividerTone.BORDER,
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            // Segmented Email / SMS + Single Card Input + Send Code
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                RegentPillPicker(
                                    options = AuthOtpMethod.entries,
                                    selected = method,
                                    onSelect = {
                                        method = it
                                        identifier = ""
                                        onResetOtp()
                                    },
                                    label = { it.label },
                                    icon = { if (it == AuthOtpMethod.EMAIL) Icons.Rounded.Email else Icons.Rounded.Sms },
                                    enabled = !isBusy,
                                )

                                RegentCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = if (method == AuthOtpMethod.EMAIL) "Email address" else "Phone number with country code",
                                        style = RegentType.Medium.copy(fontSize = 14.sp),
                                        color = chapter.key,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (identifier.isEmpty()) {
                                            Text(
                                                text = if (method == AuthOtpMethod.EMAIL) "you@example.com" else "+15551234567",
                                                style = RegentType.Body,
                                                color = RegentColors.TextSubtle,
                                            )
                                        }
                                        BasicTextField(
                                            value = identifier,
                                            onValueChange = { identifier = it },
                                            enabled = !isBusy,
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = if (method == AuthOtpMethod.EMAIL) KeyboardType.Email else KeyboardType.Phone,
                                            ),
                                            textStyle = RegentType.Body.copy(color = RegentColors.Prose),
                                            cursorBrush = SolidColor(chapter.key),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }

                                RegentSecondaryButton(
                                    text = "Send Code",
                                    loading = isBusy,
                                    enabled = !isBusy && identifier.trim().isNotEmpty(),
                                    onClick = {
                                        if (!privyConfigured && BuildConfig.DEBUG) {
                                            previewCodeSent = true
                                        } else if (method == AuthOtpMethod.EMAIL) {
                                            onSendEmailOtp(identifier.trim())
                                        } else {
                                            onSendSmsOtp(identifier.trim())
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    } else {
                        // Production build without Privy configured — mirrors iOS SignInView.swift lines 61-66
                        RegentCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Build,
                                    contentDescription = null,
                                    tint = RegentColors.Warning,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Wallet sign-in unavailable",
                                    style = RegentType.DisplayItem,
                                    color = RegentColors.Warning,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "This build needs Privy and Coinbase project settings to open a wallet. You can still use chat or scan a Cloak QR.",
                                style = RegentType.Body14,
                                color = RegentColors.TextMuted,
                            )
                        }
                        ScanQrRowCard(enabled = !isBusy, onClick = onScanQr)
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage,
                            style = RegentType.Body14,
                            color = RegentColors.Error,
                        )
                    }

                    if (BuildConfig.DEBUG) {
                        TextButton(
                            onClick = onContinueLocalSession,
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        ) {
                            Text(
                                text = "Open local preview workspace (debug)",
                                style = RegentType.MonoSmall,
                                color = RegentColors.TextSubtle,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanQrRowCard(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    RegentCard(
        contentPadding = PaddingValues(12.dp),
        onClick = if (enabled) onClick else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(chapter.keyTintFill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    tint = chapter.key,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Scan QR from Cloak or regents.sh",
                    style = RegentType.SemiBold.copy(fontSize = 15.sp),
                    color = RegentColors.Chrome,
                )
                Text(
                    text = "Link a desktop session, Cloak Desktop, or agent instantly",
                    style = RegentType.Caption,
                    color = RegentColors.TextMuted,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = RegentColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun RegentsAccountCard(
    account: RegentsAccountSummary,
    isSignedIn: Boolean,
    isPreviewSession: Boolean,
    onOpenSignIn: () -> Unit = {},
    onOpenDetail: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val chapter = LocalRegentChapter.current
    val address = EvmAddress.parse(account.primarySmartAccount)

    if (!isSignedIn) {
        RegentCard(modifier = modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    RegentSectionEyebrow(text = "Regents Account", accent = chapter.key)
                    Text(
                        text = "Sign in to sync your Base smart account and agents.",
                        style = RegentType.Body14,
                        color = RegentColors.TextMuted,
                    )
                }
                Spacer(Modifier.size(12.dp))
                RegentPrimaryButton(
                    text = "Sign In",
                    onClick = onOpenSignIn,
                )
            }
        }
        return
    }

    // Royal Indigo Yukon mineral card for Regents Account / Trio identity
    YukonMineralCard(
        tone = YukonTileTone.ROYAL_INDIGO,
        onClick = onOpenDetail,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Regents Account · Identity",
                    style = RegentType.EyebrowSmall,
                    color = RegentColors.MineralInkSecondary,
                )
                Text(
                    text = normalizeDisplayName(account.resolvedTitle),
                    style = RegentType.Title,
                    color = RegentColors.MineralInkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = account.formattedHandle,
                    style = RegentType.MonoSmall,
                    color = RegentColors.MineralInkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YukonTriangleNodes(size = 26.dp)
                Text(
                    text = if (isPreviewSession) "Preview" else "Verified",
                    style = RegentType.MonoSmall,
                    color = RegentColors.MineralInkPrimary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(RegentColors.MineralControlFill)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }

        account.keyfleetKey?.let { key ->
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = RegentColors.MineralInkPrimary,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "Keyfleet: ${key.label}${key.shortFingerprint?.let { " · $it" } ?: ""}",
                    style = RegentType.Caption,
                    color = RegentColors.MineralInkSecondary,
                )
            }
        }

        if (address != null) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(RegentColors.MineralControlFill)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "Smart Account", style = RegentType.MonoSmall, color = RegentColors.MineralInkSecondary)
                Text(text = address.shortened, style = RegentType.Mono, color = RegentColors.MineralInkPrimary)
            }
        }

        if (account.linkedWallets.isNotEmpty() || account.pairedDevices.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${pluralize(account.linkedWallets.size, "linked wallet")} · ${pluralize(account.pairedDevices.size, "paired device")}",
                style = RegentType.MonoSmall,
                color = RegentColors.MineralInkMuted,
            )
        }
    }
}

/**
 * Full Regents Account inspection sheet (1:1 parity with iOS Build 24 `RegentsAccountDetailSheet`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegentsAccountDetailSheet(
    account: RegentsAccountSummary,
    upliftOrders: List<TechtreeUpliftOrder> = emptyList(),
    isLoadingUpliftOrders: Boolean = false,
    downloadingOrderId: String? = null,
    downloadedOrderPaths: Map<String, String> = emptyMap(),
    upliftError: String? = null,
    onRefreshUpliftOrders: () -> Unit = {},
    onDownloadUpliftPackage: (TechtreeUpliftOrder) -> Unit = {},
    onScanQr: () -> Unit,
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
                .navigationBarsPadding(),
        ) {
            RegentSheetToolbar(
                title = "Regents Account",
                dismissLabel = "Done",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                item {
                    RegentCard {
                        RegentSectionEyebrow("Identity", accent = chapter.key)
                        Spacer(Modifier.height(6.dp))
                        RegentMetricRow("Handle", account.formattedHandle)
                        account.displayName?.takeIf { it.isNotBlank() }?.let {
                            RegentMetricRow("Name", it)
                        }
                        val key = account.keyfleetKey
                        if (key != null) {
                            RegentMetricRow(
                                "Keyfleet Key",
                                if (key.verified) "${key.label} · Verified" else key.label,
                                valueColor = if (key.verified) RegentColors.Success else RegentColors.TextMuted,
                            )
                            key.shortFingerprint?.let { fp ->
                                RegentMetricRow("Fingerprint", fp, mono = true)
                            }
                        } else {
                            RegentMetricRow("Keyfleet Key", "Not linked", valueColor = RegentColors.TextMuted)
                        }
                        RegentMetricRow("Directory", if (account.source == "regents_bridge") "regents.sh Live" else "Mobile Profile")
                    }
                }

                item {
                    RegentCard {
                        RegentSectionEyebrow("Linked Wallets (${account.linkedWallets.size})", accent = chapter.key)
                        Spacer(Modifier.height(8.dp))
                        if (account.linkedWallets.isEmpty()) {
                            Text("No linked wallets reported yet.", style = RegentType.Body14, color = RegentColors.TextMuted)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                account.linkedWallets.forEach { w ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AccountBalanceWallet,
                                            contentDescription = null,
                                            tint = if (w.isPrimary) chapter.key else RegentColors.Chrome,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(w.label, style = RegentType.SemiBold)
                                                if (w.isPrimary) Text("Primary", style = RegentType.MonoSmall, color = RegentColors.Success)
                                            }
                                            Text(
                                                text = "${w.kind} · ${EvmAddress.parse(w.address)?.shortened ?: w.address}",
                                                style = RegentType.MonoSmall,
                                                color = RegentColors.TextMuted,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    RegentCard {
                        RegentSectionEyebrow("Paired Devices (${account.pairedDevices.size})", accent = chapter.key)
                        Spacer(Modifier.height(8.dp))
                        if (account.pairedDevices.isEmpty()) {
                            Text("No paired desktop or web sessions yet.", style = RegentType.Body14, color = RegentColors.TextMuted)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                account.pairedDevices.forEach { device ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Devices,
                                            contentDescription = null,
                                            tint = chapter.key,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(device.name, style = RegentType.SemiBold)
                                            Text(device.kind, style = RegentType.Caption, color = RegentColors.TextMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    RegentCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            RegentSectionEyebrow("Techtree Uplift Deliveries (${upliftOrders.size})", accent = chapter.key)
                            TextButton(
                                onClick = onRefreshUpliftOrders,
                                enabled = !isLoadingUpliftOrders,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh Techtree deliveries",
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (isLoadingUpliftOrders) "Refreshing…" else "Refresh", style = RegentType.Caption)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        if (upliftOrders.isEmpty()) {
                            Text(
                                text = upliftError ?: "No Base x402 or Tempo MPP Skill uplift orders yet.",
                                style = RegentType.Body14,
                                color = RegentColors.TextMuted,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                upliftOrders.forEach { order ->
                                    val savedPath = downloadedOrderPaths[order.id]
                                    val isDownloading = downloadingOrderId == order.id
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = order.title,
                                                style = RegentType.SemiBold,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = order.paymentRailLabel,
                                                style = RegentType.MonoSmall,
                                                color = chapter.key,
                                            )
                                        }
                                        Text(
                                            text = order.statusSummary,
                                            style = RegentType.Caption,
                                            color = RegentColors.TextMuted,
                                        )
                                        if (savedPath != null) {
                                            Text(
                                                text = "Saved to $savedPath",
                                                style = RegentType.MonoSmall,
                                                color = RegentColors.Success,
                                            )
                                        }
                                        if (order.packageReady) {
                                            RegentSecondaryButton(
                                                text = when {
                                                    isDownloading -> "Verifying & downloading…"
                                                    savedPath != null -> "Download .tar.gz again"
                                                    else -> "Download .tar.gz"
                                                },
                                                icon = Icons.Rounded.Download,
                                                loading = isDownloading,
                                                enabled = downloadingOrderId == null,
                                                onClick = { onDownloadUpliftPackage(order) },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (!upliftError.isNullOrBlank() && upliftOrders.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(upliftError, style = RegentType.Caption, color = RegentColors.Error)
                        }
                    }
                }

                item {
                    RegentPrimaryButton(
                        text = "Sign in on regents.sh or Cloak Desktop",
                        icon = Icons.Rounded.QrCodeScanner,
                        onClick = {
                            onDismiss()
                            onScanQr()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
