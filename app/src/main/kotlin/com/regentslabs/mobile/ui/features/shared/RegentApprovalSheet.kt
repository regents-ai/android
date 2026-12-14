package com.regentslabs.mobile.ui.features.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRemoteApprovalKind
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RegentQrSignInChallenge
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentHoldToConfirmButton
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentSettlementBurst
import com.regentslabs.mobile.ui.components.RegentSlideToSignControl
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import com.regentslabs.mobile.viewmodel.RegentApprovalTarget
import kotlinx.coroutines.delay
import java.time.Instant

/**
 * Unified biometric approval sheet mirroring iOS `RegentApprovalSheet.swift`.
 * Consolidates Regents Web / Cloak Device Link QR Sign-In approvals and Cloak Desktop
 * remote action approvals with a live 1-second expiry countdown, Slide-to-Sign approve,
 * Hold-to-Confirm reject (for Cloak remote actions), and settlement burst feedback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegentApprovalSheet(
    target: RegentApprovalTarget,
    isSubmitting: Boolean,
    settlementBurstKey: Any?,
    onQrDecision: (challenge: RegentQrSignInChallenge, approved: Boolean) -> Unit,
    onCloakDecision: (approval: CloakPendingApproval, approved: Boolean) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current

    val expiresIso = when (target) {
        is RegentApprovalTarget.QrSignIn -> target.challenge.expiresAt
        is RegentApprovalTarget.CloakRemote -> target.approval.expiresAt
    }
    val expiresEpochMs = remember(expiresIso) {
        expiresIso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    }

    var nowMs by remember(expiresEpochMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresEpochMs) {
        if (expiresEpochMs == null) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= expiresEpochMs) break
            delay(1_000L)
        }
    }

    val remainingSeconds = expiresEpochMs?.let { ((it - nowMs) / 1000L).coerceAtLeast(0L) }
    val isExpiredByClock = remainingSeconds != null && remainingSeconds <= 0L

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
                title = "Approval",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            Box(contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                when (target) {
                    is RegentApprovalTarget.QrSignIn -> {
                        val challenge = target.challenge
                        val canRespond = challenge.canRespond(nowMs) && !isExpiredByClock
                        ApprovalHeaderRow(
                            eyebrow = if (challenge.isCloakTarget) "Cloak Desktop Link" else "Web Sign-In Approval",
                            accent = chapter.key,
                            remainingSeconds = remainingSeconds,
                            expired = !canRespond,
                        )
                        Text(text = challenge.displayTitle, style = RegentType.Title)
                        Text(
                            text = if (canRespond) {
                                "Confirm this device requested access. Biometric verification is required before approval."
                            } else {
                                "This sign-in challenge is ${if (isExpiredByClock) "expired" else challenge.status}."
                            },
                            style = RegentType.Body,
                            color = if (canRespond) RegentColors.TextMuted else RegentColors.Warning,
                        )

                        RegentCard(containerColor = RegentColors.Bg) {
                            RegentMetricRow(label = "Origin", value = challenge.origin, mono = true)
                            RegentMetricRow(label = "Challenge", value = challenge.challengeId.take(16), mono = true)
                            challenge.deviceName?.let { RegentMetricRow(label = "Device", value = it) }
                            challenge.locationHint?.let { RegentMetricRow(label = "Location", value = it) }
                            RegentMetricRow(
                                label = "Status",
                                value = if (isExpiredByClock) "EXPIRED" else challenge.status.uppercase(),
                                valueColor = if (canRespond) RegentColors.Success else RegentColors.Warning,
                            )
                        }

                        if (canRespond) {
                            RegentSlideToSignControl(
                                label = if (challenge.isCloakTarget) "Slide to link Cloak Desktop" else "Slide to approve sign-in",
                                isLoading = isSubmitting,
                                onCommit = { onQrDecision(challenge, true) },
                            )
                            RegentSecondaryButton(
                                text = "Deny Sign-In",
                                enabled = !isSubmitting,
                                onClick = { onQrDecision(challenge, false) },
                                borderColor = RegentColors.Error.copy(alpha = 0.4f),
                                textColor = RegentColors.Error,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    is RegentApprovalTarget.CloakRemote -> {
                        val approval = target.approval
                        val expired = approval.isExpired(nowMs) || isExpiredByClock
                        val safetyBlock = approval.safetyBlockReason
                        val canApprove = !expired && safetyBlock == null
                        val eyebrowLabel = when {
                            approval.resolvedKind == CloakRemoteApprovalKind.SECRET_TRIPWIRE -> "Secret Tripwire Override"
                            approval.resolvedKind == CloakRemoteApprovalKind.PERMISSION_CENTER -> "Permission Center Request"
                            approval.isPrivateMoneyRail -> "Private Money Co-Sign"
                            else -> "Cloak Desktop Remote Approval"
                        }
                        val eyebrowAccent = when {
                            safetyBlock != null || approval.resolvedKind == CloakRemoteApprovalKind.SECRET_TRIPWIRE -> RegentColors.Error
                            approval.isPrivateMoneyRail || approval.resolvedKind == CloakRemoteApprovalKind.PERMISSION_CENTER -> chapter.key
                            else -> RegentColors.Warning
                        }
                        ApprovalHeaderRow(
                            eyebrow = eyebrowLabel,
                            accent = eyebrowAccent,
                            remainingSeconds = remainingSeconds,
                            expired = expired,
                        )
                        Text(text = approval.title, style = RegentType.Title)
                        if (approval.effectiveDetail.isNotBlank()) {
                            Text(text = approval.effectiveDetail, style = RegentType.Body, color = RegentColors.TextMuted)
                        }

                        if (approval.isPrivateMoneyRail || approval.privacyMetadata != null) {
                            val meta = approval.privacyMetadata
                            RegentCard(containerColor = RegentColors.Bg) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RegentSectionEyebrow(
                                        text = "Private Money Proof",
                                        accent = if (safetyBlock != null) RegentColors.Error else chapter.key,
                                        modifier = Modifier.weight(1f),
                                    )
                                    meta?.protocolBadge?.trim()?.takeIf { it.isNotEmpty() }?.let { badge ->
                                        RegentStatusPill(
                                            label = badge,
                                            color = if (safetyBlock != null) RegentColors.Error else chapter.key,
                                        )
                                    }
                                }
                                meta?.aspStatus?.trim()?.takeIf { it.isNotEmpty() }?.let { asp ->
                                    RegentMetricRow(
                                        label = "ASP status",
                                        value = asp.replaceFirstChar { it.uppercase() },
                                        valueColor = if (meta.isAspPending) RegentColors.Error else RegentColors.Success,
                                        mono = true,
                                    )
                                }
                                meta?.shortAspRoot?.let { root ->
                                    RegentMetricRow("ASP root", root, mono = true)
                                }
                                meta?.shortProofCommitment?.let { commitment ->
                                    val label = if (approval.resolvedKind == CloakRemoteApprovalKind.ZKAPI_CREDENTIAL) {
                                        "Nullifier commitment"
                                    } else {
                                        "ZK proof digest"
                                    }
                                    RegentMetricRow(label, commitment, mono = true)
                                }
                                meta?.relayerFeeFormatted?.trim()?.takeIf { it.isNotEmpty() }?.let { fee ->
                                    RegentMetricRow("Relayer fee", fee, mono = true)
                                }
                                meta?.pqScheme?.trim()?.takeIf { it.isNotEmpty() }?.let { pq ->
                                    RegentMetricRow("PQ signature", pq, mono = true)
                                }
                                meta?.frameNonce?.let { nonce ->
                                    RegentMetricRow("Frame nonce", "#$nonce", mono = true)
                                }
                                meta?.torRouted?.let { tor ->
                                    RegentMetricRow(
                                        label = "Network path",
                                        value = if (tor) "Isolated Tor circuit" else "Clearnet (blocked)",
                                        valueColor = if (tor) RegentColors.Success else RegentColors.Error,
                                    )
                                }
                                meta?.spendGuardrailCap?.trim()?.takeIf { it.isNotEmpty() }?.let { cap ->
                                    RegentMetricRow("Spend guardrail", cap, mono = true)
                                }
                                meta?.formalModelRef?.trim()?.takeIf { it.isNotEmpty() }?.let { modelRef ->
                                    RegentMetricRow("TLA+ invariant", modelRef, mono = true)
                                }
                            }
                        }

                        RegentCard(containerColor = RegentColors.Bg) {
                            RegentMetricRow("Action Kind", approval.resolvedKind.label)
                            RegentMetricRow("Desktop Device", approval.deviceName)
                            if (approval.sourceRail.isNotBlank()) RegentMetricRow("Source Rail", approval.sourceRail)
                            approval.destinationRail?.let { RegentMetricRow("Destination Rail", it) }
                            // C3: Always show canonical amount derived from amountMicroUSD (never spoofable free-text).
                            approval.displayAmountText?.takeIf { it.isNotBlank() }?.let { formatted ->
                                RegentMetricRow("Amount", formatted, mono = true)
                            } ?: approval.amount?.let { RegentMetricRow("Amount", it.formattedWithTicker(), mono = true) }
                            approval.destinationAddress?.let {
                                RegentMetricRow("Destination", EvmAddress.parse(it)?.shortened ?: it, mono = true)
                            }
                            if (approval.challengeNonce.isNotBlank()) {
                                RegentMetricRow("Challenge Nonce", approval.challengeNonce.take(14), mono = true)
                            }
                        }

                        if (safetyBlock != null) {
                            RegentCard(containerColor = RegentColors.Error.copy(alpha = 0.14f)) {
                                Text(
                                    text = safetyBlock,
                                    style = RegentType.Body14,
                                    color = RegentColors.Error,
                                )
                            }
                        } else if (approval.isPrivateMoneyRail) {
                            Text(
                                text = "Hardware biometrics co-sign only this single-use private-money intent. Shielded notes and spending keys never leave Cloak Desktop.",
                                style = RegentType.Caption,
                                color = RegentColors.Success,
                            )
                        } else if (approval.resolvedKind.isSecurityPrompt) {
                            Text(
                                text = if (approval.resolvedKind == CloakRemoteApprovalKind.SECRET_TRIPWIRE) {
                                    "Confirm only if you intentionally approved this redacted Secret Tripwire release on ${approval.deviceName}."
                                } else {
                                    "Biometric confirmation authorizes this single Permission Center prompt on ${approval.deviceName}."
                                },
                                style = RegentType.Caption,
                                color = RegentColors.Warning,
                            )
                        }

                        if (canApprove) {
                            RegentSlideToSignControl(
                                label = "Slide to approve on ${approval.deviceName}",
                                isLoading = isSubmitting,
                                onCommit = { onCloakDecision(approval, true) },
                            )
                        }
                        if (!expired) {
                            RegentHoldToConfirmButton(
                                label = "Hold to reject on ${approval.deviceName}",
                                enabled = true,
                                onConfirm = { onCloakDecision(approval, false) },
                            )
                        } else {
                            Text(
                                text = "This remote desktop request expired before confirmation.",
                                style = RegentType.Caption,
                                color = RegentColors.Warning,
                            )
                        }
                    }
                }
            }
            RegentSettlementBurst(triggerKey = settlementBurstKey)
            }
        }
    }
}

@Composable
private fun ApprovalHeaderRow(
    eyebrow: String,
    accent: androidx.compose.ui.graphics.Color,
    remainingSeconds: Long?,
    expired: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RegentSectionEyebrow(text = eyebrow, accent = accent, modifier = Modifier.weight(1f))
        if (remainingSeconds != null) {
            val mins = remainingSeconds / 60L
            val secs = remainingSeconds % 60L
            val label = when {
                expired -> "EXPIRED"
                mins > 0L -> "${mins}m ${secs.toString().padStart(2, '0')}s"
                else -> "${secs}s left"
            }
            val color = when {
                expired -> RegentColors.Error
                remainingSeconds <= 30L -> RegentColors.Warning
                else -> accent
            }
            RegentStatusPill(label = label, color = color)
        }
    }
}
