package com.regentslabs.mobile.ui.features.cloak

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.ui.components.QrCodeImage
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentSlideToSignControl
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloakRemoteApprovalSheet(
    approval: CloakPendingApproval,
    isSubmitting: Boolean,
    onDecision: (approval: CloakPendingApproval, approved: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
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
            RegentSectionEyebrow(text = "Cloak Desktop Remote Approval", accent = RegentColors.Warning)
            Text(text = approval.title, style = RegentType.Title)
            if (approval.effectiveDetail.isNotBlank()) {
                Text(text = approval.effectiveDetail, style = RegentType.Body, color = RegentColors.TextMuted)
            }

            RegentCard(containerColor = RegentColors.Bg) {
                RegentMetricRow("Action Kind", approval.kind.replace('_', ' ').uppercase())
                RegentMetricRow("Desktop Device", approval.deviceName)
                if (approval.sourceRail.isNotBlank()) RegentMetricRow("Source Rail", approval.sourceRail)
                approval.destinationRail?.let { RegentMetricRow("Destination Rail", it) }
                approval.amount?.let { RegentMetricRow("Amount", it.formattedWithTicker(), mono = true) }
                approval.destinationAddress?.let {
                    RegentMetricRow("Destination", EvmAddress.parse(it)?.shortened ?: it, mono = true)
                }
                if (approval.challengeNonce.isNotBlank()) {
                    RegentMetricRow("Challenge Nonce", approval.challengeNonce.take(14), mono = true)
                }
            }

            RegentSlideToSignControl(
                label = "Slide to approve on ${approval.deviceName}",
                isLoading = isSubmitting,
                onCommit = { onDecision(approval, true) },
            )
            RegentSecondaryButton(
                text = "Reject Desktop Action",
                enabled = !isSubmitting,
                onClick = { onDecision(approval, false) },
                borderColor = RegentColors.Error.copy(alpha = 0.4f),
                textColor = RegentColors.Error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun CloakVaultGuardianScreen(
    pairedDevice: CloakPairedDevice?,
    bundle: CloakVaultGuardianBundle?,
    isSyncing: Boolean,
    statusMessage: String?,
    onSyncNow: () -> Unit,
    onVerifyBiometric: () -> Unit,
    onDeleteBackup: () -> Unit,
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var showRestoreQr by remember { mutableStateOf(false) }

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
            Text("Cloak Vault Guardian", style = RegentType.Title)
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                RegentCard {
                    RegentSectionEyebrow(text = "Encrypted .cloakvault Recovery Guardian", accent = RegentColors.Success)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Holds an HMAC-SHA256 verified, encrypted recovery bundle from your paired Cloak Desktop sealed inside Android Keystore. Export offline via QR if you ever need to restore your desktop vault.",
                        style = RegentType.Body,
                        color = RegentColors.TextMuted,
                    )
                    statusMessage?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(text = msg, style = RegentType.Caption, color = chapter.key)
                    }
                }
            }

            if (bundle == null) {
                item {
                    RegentEmptyState(
                        icon = Icons.Rounded.Shield,
                        title = "No Guardian vault stored yet",
                        message = if (pairedDevice != null) {
                            "Sync your encrypted .cloakvault bundle from ${pairedDevice.deviceName} over LAN or Tailscale."
                        } else {
                            "Pair Cloak Desktop first to back up your encrypted .cloakvault Guardian bundle."
                        },
                        actionLabel = if (pairedDevice != null) "Sync Guardian Vault" else null,
                        onAction = if (pairedDevice != null) onSyncNow else null,
                    )
                }
            } else {
                val verification = bundle.verify()
                val valid = verification is CloakVaultGuardianBundle.VerificationResult.Valid
                item {
                    RegentCard(
                        borderColor = if (valid) RegentColors.Success.copy(alpha = 0.45f) else RegentColors.Error.copy(alpha = 0.45f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = if (valid) RegentColors.Success else RegentColors.Error,
                                )
                                Text(bundle.deviceName, style = RegentType.SemiBold)
                            }
                            RegentStatusPill(
                                label = bundle.healthLabel(),
                                color = if (valid) RegentColors.Success else RegentColors.Error,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        RegentMetricRow("Format", bundle.envelope.format, mono = true)
                        RegentMetricRow("KDF", "${bundle.envelope.kdf} (${bundle.envelope.rounds} rounds)", mono = true)
                        RegentMetricRow("Wallets Protected", "${bundle.walletCount}")
                        RegentMetricRow("Checksum", bundle.shortChecksum, mono = true)
                        RegentMetricRow("HMAC Header", if (bundle.signatureVerified) "Verified" else "Unverified")

                        if (bundle.walletAddresses.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            bundle.walletAddresses.forEach { (rail, addr) ->
                                RegentMetricRow(rail.uppercase(), EvmAddress.parse(addr)?.shortened ?: addr, mono = true)
                            }
                        }

                        if (showRestoreQr && valid) {
                            val payload = remember(bundle) { runCatching { bundle.qrRestorePayloadString() }.getOrNull() }
                            if (payload != null) {
                                Spacer(Modifier.height(14.dp))
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    QrCodeImage(payload = payload, size = 220.dp)
                                    Text(
                                        "Scan this encrypted recovery QR in Cloak Desktop to restore your vault offline.",
                                        style = RegentType.Caption,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            RegentPrimaryButton(
                                text = "Sync Latest",
                                icon = Icons.Rounded.Sync,
                                loading = isSyncing,
                                enabled = pairedDevice != null,
                                onClick = onSyncNow,
                                accentColor = chapter.key,
                                contentColor = RegentColors.OnAccent,
                                modifier = Modifier.weight(1f),
                            )
                            RegentSecondaryButton(
                                text = if (showRestoreQr) "Hide QR" else "Restore QR",
                                icon = Icons.Rounded.QrCode2,
                                enabled = valid,
                                onClick = { showRestoreQr = !showRestoreQr },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            RegentSecondaryButton(
                                text = "Verify Bio",
                                onClick = onVerifyBiometric,
                                modifier = Modifier.weight(1f),
                            )
                            RegentSecondaryButton(
                                text = "Delete",
                                icon = Icons.Rounded.DeleteOutline,
                                onClick = onDeleteBackup,
                                borderColor = RegentColors.Error.copy(alpha = 0.4f),
                                textColor = RegentColors.Error,
                            )
                        }
                    }
                }
            }
        }
    }
}
