package com.regentslabs.mobile.ui.features.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RegentQrSignInChallenge
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.ui.components.RegentBackdrop
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentSlideToSignControl
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType

enum class AuthInputMode {
    OVERVIEW,
    EMAIL,
    SMS,
}

@Composable
fun SignInScreen(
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
) {
    val chapter = RegentChapter.LILAC
    var mode by remember { mutableStateOf(AuthInputMode.OVERVIEW) }
    var contactInput by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }

    Box(modifier = Modifier.fillMaxSize()) {
        RegentBackdrop(chapter = chapter)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(chapter.keyTintFill)
                        .border(1.dp, chapter.key.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = chapter.key, modifier = Modifier.size(22.dp))
                }
                RegentStatusPill(label = "REGENTS 3.0", color = chapter.key)
            }

            Text(text = "Private AI & Base USDC for your agents.", style = RegentType.Display)
            Text(
                text = "Run private chat on-device or over Cloak Desktop, manage Base USDC vaults, and approve SIWA agent spending with biometrics.",
                style = RegentType.Body,
                color = RegentColors.TextMuted,
            )

            errorMessage?.let { err ->
                RegentCard(
                    containerColor = RegentColors.Error.copy(alpha = 0.12f),
                    borderColor = RegentColors.Error.copy(alpha = 0.35f),
                ) {
                    Text(text = err, style = RegentType.Body, color = RegentColors.Error)
                }
            }

            when (mode) {
                AuthInputMode.OVERVIEW -> {
                    RegentCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            RegentSectionEyebrow(text = "Sign In", accent = chapter.key)
                            RegentPrimaryButton(
                                text = "Sign in with Passkey",
                                icon = Icons.Rounded.Fingerprint,
                                loading = isBusy,
                                onClick = onPasskeySignIn,
                                accentColor = chapter.key,
                                contentColor = RegentColors.OnAccent,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            RegentSecondaryButton(
                                text = "Continue with Google",
                                icon = Icons.Rounded.AccountCircle,
                                enabled = !isBusy,
                                onClick = onGoogleSignIn,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                RegentSecondaryButton(
                                    text = "Email",
                                    icon = Icons.Rounded.Email,
                                    enabled = !isBusy,
                                    onClick = {
                                        onResetOtp(); contactInput = ""; otpCode = ""; mode = AuthInputMode.EMAIL
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                RegentSecondaryButton(
                                    text = "SMS",
                                    icon = Icons.Rounded.Phone,
                                    enabled = !isBusy,
                                    onClick = {
                                        onResetOtp(); contactInput = ""; otpCode = ""; mode = AuthInputMode.SMS
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            RegentSecondaryButton(
                                text = "Scan QR Code",
                                icon = Icons.Rounded.QrCodeScanner,
                                enabled = !isBusy,
                                onClick = onScanQr,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    if (!privyConfigured) {
                        RegentCard(
                            containerColor = RegentColors.SurfaceElevated,
                            borderColor = chapter.key.copy(alpha = 0.25f),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                RegentSectionEyebrow(text = "Local Build Configuration", accent = RegentColors.Warning)
                                Text(
                                    text = "Add regents.privyAppId and regents.privyClientId in local.properties to enable live Privy sessions. You can still launch the full local-first workspace now.",
                                    style = RegentType.Caption,
                                    color = RegentColors.TextMuted,
                                )
                                RegentPrimaryButton(
                                    text = "Get started",
                                    onClick = onContinueLocalSession,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                AuthInputMode.EMAIL, AuthInputMode.SMS -> {
                    val isEmail = mode == AuthInputMode.EMAIL
                    RegentCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RegentSectionEyebrow(
                                    text = if (isEmail) "Email Verification" else "SMS Verification",
                                    accent = chapter.key,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { onResetOtp(); mode = AuthInputMode.OVERVIEW }) {
                                    Text("Back", color = RegentColors.TextMuted)
                                }
                            }
                            OutlinedTextField(
                                value = contactInput,
                                onValueChange = { contactInput = it },
                                label = { Text(if (isEmail) "Email address" else "Phone number (+1…)") },
                                singleLine = true,
                                enabled = otpSentTarget == null && !isBusy,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = if (isEmail) KeyboardType.Email else KeyboardType.Phone,
                                ),
                                shape = RoundedCornerShape(RegentDimens.InputRadius),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = chapter.key,
                                    unfocusedBorderColor = RegentColors.Border,
                                    focusedTextColor = RegentColors.Chrome,
                                    unfocusedTextColor = RegentColors.Chrome,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (otpSentTarget != null) {
                                Text("Enter the 6-digit code sent to $otpSentTarget", style = RegentType.Caption, color = RegentColors.Success)
                                OutlinedTextField(
                                    value = otpCode,
                                    onValueChange = { otpCode = it.filter { c -> c.isDigit() }.take(6) },
                                    label = { Text("6-digit verification code") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(RegentDimens.InputRadius),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = chapter.key,
                                        unfocusedBorderColor = RegentColors.Border,
                                        focusedTextColor = RegentColors.Chrome,
                                        unfocusedTextColor = RegentColors.Chrome,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                RegentPrimaryButton(
                                    text = "Sign in",
                                    loading = isBusy,
                                    enabled = otpCode.length == 6,
                                    onClick = {
                                        if (isEmail) onVerifyEmailOtp(contactInput.trim(), otpCode)
                                        else onVerifySmsOtp(contactInput.trim(), otpCode)
                                    },
                                    accentColor = chapter.key,
                                    contentColor = RegentColors.OnAccent,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                RegentPrimaryButton(
                                    text = "Send verification code",
                                    loading = isBusy,
                                    enabled = contactInput.isNotBlank(),
                                    onClick = {
                                        if (isEmail) onSendEmailOtp(contactInput.trim())
                                        else onSendSmsOtp(contactInput.trim())
                                    },
                                    accentColor = chapter.key,
                                    contentColor = RegentColors.OnAccent,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Keys stay protected inside Android Keystore & Privy TEE. Zero cloud chat retention.",
                style = RegentType.Caption,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrSignInApprovalSheet(
    challenge: RegentQrSignInChallenge,
    isSubmitting: Boolean,
    onDecision: (approved: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val canRespond = challenge.canRespond()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RegentSectionEyebrow(
                text = if (challenge.isCloakTarget) "Cloak Desktop Link" else "Web Sign-In Approval",
                accent = chapter.key,
            )
            Text(text = challenge.displayTitle, style = RegentType.Title)
            Text(
                text = if (canRespond) {
                    "Confirm this device requested access. Biometric verification is required before approval."
                } else {
                    "This sign-in challenge is ${challenge.status} or expired."
                },
                style = RegentType.Body,
                color = if (canRespond) RegentColors.TextMuted else RegentColors.Warning,
            )

            RegentCard(containerColor = RegentColors.Bg) {
                RegentMetricRow(label = "Origin", value = challenge.origin, mono = true)
                RegentMetricRow(label = "Challenge", value = challenge.challengeId.take(16), mono = true)
                challenge.deviceName?.let { RegentMetricRow(label = "Device", value = it) }
                challenge.locationHint?.let { RegentMetricRow(label = "Location", value = it) }
                RegentMetricRow(label = "Status", value = challenge.status.uppercase())
            }

            if (canRespond) {
                RegentSlideToSignControl(
                    label = if (challenge.isCloakTarget) "Slide to link Cloak Desktop" else "Slide to approve sign-in",
                    isLoading = isSubmitting,
                    onCommit = { onDecision(true) },
                )
                RegentSecondaryButton(
                    text = "Deny Sign-In",
                    enabled = !isSubmitting,
                    onClick = { onDecision(false) },
                    borderColor = RegentColors.Error.copy(alpha = 0.4f),
                    textColor = RegentColors.Error,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun RegentsAccountCard(
    account: RegentsAccountSummary,
    isPreviewSession: Boolean,
    modifier: Modifier = Modifier,
) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val address = EvmAddress.parse(account.primarySmartAccount)

    RegentCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                RegentSectionEyebrow(text = "Regents Account", accent = chapter.key)
                Spacer(Modifier.height(4.dp))
                Text(text = account.resolvedTitle, style = RegentType.SemiBold)
                Text(text = account.formattedHandle, style = RegentType.Caption)
            }
            RegentStatusPill(
                label = if (isPreviewSession) "LOCAL WORKSPACE" else "VERIFIED",
                color = if (isPreviewSession) RegentColors.Warning else RegentColors.Success,
            )
        }

        account.keyfleetKey?.let { key ->
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = if (key.verified) RegentColors.Success else RegentColors.TextMuted,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "Keyfleet: ${key.label}${key.shortFingerprint?.let { " · $it" } ?: ""}",
                    style = RegentType.Caption,
                    color = if (key.verified) RegentColors.Success else RegentColors.TextMuted,
                )
            }
        }

        if (address != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(RegentColors.Bg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = chapter.key, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(text = address.shortened, style = RegentType.Mono)
                }
                IconButton(
                    onClick = { clipboard.setText(AnnotatedString(address.value)) },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy smart account address",
                        tint = RegentColors.TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (account.linkedWallets.isNotEmpty() || account.pairedDevices.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${account.linkedWallets.size} linked wallet(s) · ${account.pairedDevices.size} paired device(s)",
                style = RegentType.Caption,
            )
        }
    }
}
