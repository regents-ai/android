package com.regentslabs.mobile.ui.features.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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
                        val needsRiskAck = approval.requiresExplicitRiskAck
                        var riskAcknowledged by remember(approval.id) { mutableStateOf(false) }
                        val canApprove = !expired && safetyBlock == null && (!needsRiskAck || riskAcknowledged)
                        ApprovalHeaderRow(
                            eyebrow = when {
                                approval.isAztecZkTlsAction -> "Aztec · zk.money zkTLS Co-Sign"
                                approval.isPrivateMoneyRail -> "Private Money Co-Sign"
                                approval.isClearSignWalletAction -> "ERC-7730 Wallet Clear-Sign"
                                approval.resolvedKind == CloakRemoteApprovalKind.AGENT_HOME_PROPOSAL -> "Agent Home Proposal"
                                else -> "Cloak Desktop Remote Approval"
                            },
                            accent = if (safetyBlock != null) RegentColors.Error else if (approval.isPrivateMoneyRail || approval.isClearSignWalletAction) chapter.key else RegentColors.Warning,
                            remainingSeconds = remainingSeconds,
                            expired = expired,
                        )
                        Text(text = approval.title, style = RegentType.Title)
                        if (approval.effectiveDetail.isNotBlank()) {
                            Text(text = approval.effectiveDetail, style = RegentType.Body, color = RegentColors.TextMuted)
                        }

                        approval.aztecZkTlsMetadata?.let { az ->
                            RegentCard(
                                containerColor = RegentColors.Bg,
                                borderColor = if (safetyBlock != null) RegentColors.Error.copy(alpha = 0.55f) else chapter.key.copy(alpha = 0.45f),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RegentSectionEyebrow(
                                        text = "Aztec · zkTLS Proof",
                                        accent = if (safetyBlock != null) RegentColors.Error else chapter.key,
                                        modifier = Modifier.weight(1f),
                                    )
                                    az.protocolBadge?.trim()?.takeIf { it.isNotEmpty() }?.let { badge ->
                                        RegentStatusPill(
                                            label = badge,
                                            color = if (safetyBlock != null) RegentColors.Error else chapter.key,
                                            leadingIcon = Icons.Rounded.VerifiedUser,
                                        )
                                    }
                                }
                                RegentMetricRow(
                                    label = "Network",
                                    value = az.resolvedNetwork.label,
                                    valueColor = if (az.isPreviewSafeNetwork) RegentColors.Success else RegentColors.Error,
                                )
                                RegentMetricRow(
                                    label = "Fiat Rail",
                                    value = listOfNotNull(
                                        az.fiatRail.replaceFirstChar { it.uppercase() },
                                        az.fiatAmountDisplay?.takeIf { it.isNotBlank() },
                                    ).joinToString(" · "),
                                )
                                az.zkTlsScheme?.trim()?.takeIf { it.isNotEmpty() }?.let { scheme ->
                                    RegentMetricRow("zkTLS Scheme", scheme, mono = true)
                                }
                                az.notaryLabel?.trim()?.takeIf { it.isNotEmpty() }?.let { notary ->
                                    RegentMetricRow("Notary", notary)
                                }
                                RegentMetricRow(
                                    label = "Local Proof",
                                    value = if (az.localProofVerified) "Verified on Android" else "Not verified (blocked)",
                                    valueColor = if (az.localProofVerified) RegentColors.Success else RegentColors.Error,
                                )
                                RegentMetricRow(
                                    label = "Network Path",
                                    value = when {
                                        az.torRouted -> "Isolated Tor circuit"
                                        !az.resolvedNetwork.requiresTor -> "Local Sandbox loopback"
                                        else -> "Clearnet (blocked)"
                                    },
                                    valueColor = if (az.torRouted || !az.resolvedNetwork.requiresTor) RegentColors.Success else RegentColors.Error,
                                )
                                az.aztecRecipientShort?.trim()?.takeIf { it.isNotEmpty() }?.let { recipient ->
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        RegentMetricRow("Aztec Recipient", recipient, mono = true)
                                    }
                                }
                                az.shortProofCommitment?.let { commit ->
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        RegentMetricRow("Proof Commitment", commit, mono = true)
                                    }
                                }
                                az.shortNullifierHash?.let { nullifier ->
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        RegentMetricRow("Nullifier Hash", nullifier, mono = true)
                                    }
                                }
                                if (az.warnings.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    az.warnings.forEach { warn ->
                                        if (warn.isNotBlank()) {
                                            Text(
                                                text = "Notice: $warn",
                                                style = RegentType.Caption,
                                                color = RegentColors.Warning,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        approval.clearSignMetadata?.let { cs ->
                            RegentCard(
                                containerColor = RegentColors.Bg,
                                borderColor = if (cs.requiresExplicitRiskAck) RegentColors.Warning.copy(alpha = 0.55f) else RegentColors.Border,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RegentSectionEyebrow(
                                        text = "Clear-Sign Intent",
                                        accent = if (cs.requiresExplicitRiskAck) RegentColors.Warning else chapter.key,
                                        modifier = Modifier.weight(1f),
                                    )
                                    cs.protocolName?.trim()?.takeIf { it.isNotEmpty() }?.let { proto ->
                                        RegentStatusPill(
                                            label = proto,
                                            color = chapter.key,
                                            leadingIcon = Icons.Rounded.VerifiedUser,
                                        )
                                    }
                                }
                                if (cs.intentLabel.isNotBlank()) {
                                    Text(text = cs.intentLabel, style = RegentType.SemiBold)
                                }
                                if (cs.isUnlimitedApproval || cs.isUpgradeableProxy) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (cs.isUnlimitedApproval) {
                                            RegentStatusPill(
                                                label = "Unlimited approval",
                                                color = RegentColors.Error,
                                                leadingIcon = Icons.Rounded.WarningAmber,
                                            )
                                        }
                                        if (cs.isUpgradeableProxy) {
                                            RegentStatusPill(
                                                label = "Upgradeable proxy",
                                                color = RegentColors.Warning,
                                                leadingIcon = Icons.Rounded.WarningAmber,
                                            )
                                        }
                                    }
                                }
                                cs.contractAddress?.trim()?.takeIf { it.isNotEmpty() }?.let { addr ->
                                    RegentMetricRow(
                                        label = "Contract",
                                        value = EvmAddress.parse(addr)?.shortened ?: addr,
                                        mono = true,
                                    )
                                }
                                cs.chainId?.let { cid ->
                                    RegentMetricRow("Chain ID", cid.toString(), mono = true)
                                }
                                cs.zodiacDailyCapSummary?.trim()?.takeIf { it.isNotEmpty() }?.let { cap ->
                                    RegentMetricRow("Daily cap", cap, mono = true)
                                }
                                cs.fields.forEach { field ->
                                    if (field.label.isNotBlank() && field.value.isNotBlank()) {
                                        RegentMetricRow(label = field.label, value = field.value, mono = true)
                                    }
                                }
                                cs.shortGuardHash?.let { guard ->
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        RegentMetricRow("Clear-sign guard", guard, mono = true)
                                    }
                                }
                                if (cs.warnings.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    cs.warnings.forEach { warn ->
                                        if (warn.isNotBlank()) {
                                            Text(
                                                text = "Warning: $warn",
                                                style = RegentType.Caption,
                                                color = RegentColors.Warning,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        approval.agentHomeMetadata?.let { ah ->
                            RegentCard(containerColor = RegentColors.Bg) {
                                RegentSectionEyebrow(text = "Agent Home Proposal", accent = chapter.key)
                                ah.packName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                                    RegentMetricRow("Pack", it)
                                }
                                ah.proposingAgent?.trim()?.takeIf { it.isNotEmpty() }?.let {
                                    RegentMetricRow("From agent", it)
                                }
                                ah.targetAgent?.trim()?.takeIf { it.isNotEmpty() }?.let {
                                    RegentMetricRow("Target agent", it)
                                }
                                ah.fileCount?.let { count ->
                                    RegentMetricRow("Files", count.toString(), mono = true)
                                }
                                ah.excerpt?.trim()?.takeIf { it.isNotEmpty() }?.let { excerpt ->
                                    Text(text = excerpt, style = RegentType.Caption, color = RegentColors.TextMuted)
                                }
                            }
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
                            if (approval.isBindingV3) {
                                RegentMetricRow(
                                    label = "Binding Proof",
                                    value = "ApprovalBindingV3 (JCS)",
                                    valueColor = if (approval.bindingV3ValidationError == null) RegentColors.Success else RegentColors.Error,
                                    mono = true,
                                )
                                approval.stage?.trim()?.takeIf { it.isNotEmpty() }?.let { stg ->
                                    RegentMetricRow("Stage", stg, mono = true)
                                }
                                approval.policyEpoch?.let { epoch ->
                                    RegentMetricRow("Policy Epoch", "#$epoch", mono = true)
                                }
                                approval.shortArtifactSha256?.let { sha ->
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        RegentMetricRow("Artifact SHA-256", sha, mono = true)
                                    }
                                }
                                approval.shortPostureHash?.let { posture ->
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        RegentMetricRow("Posture Hash", posture, mono = true)
                                    }
                                }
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
                        }

                        if (!expired && safetyBlock == null && needsRiskAck) {
                            RegentCard(
                                containerColor = RegentColors.Bg,
                                borderColor = RegentColors.Warning.copy(alpha = 0.5f),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable { riskAcknowledged = !riskAcknowledged },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Checkbox(
                                        checked = riskAcknowledged,
                                        onCheckedChange = { riskAcknowledged = it },
                                    )
                                    Text(
                                        text = if (approval.isAztecZkTlsAction) {
                                            "I confirm this is an Aztec Sandbox/Testnet preview action and verified the zkTLS commitment above."
                                        } else {
                                            "I reviewed the warnings above and explicitly confirm this wallet action."
                                        },
                                        style = RegentType.Caption,
                                        color = RegentColors.Prose,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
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
