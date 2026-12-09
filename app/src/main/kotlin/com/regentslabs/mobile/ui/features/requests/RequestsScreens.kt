package com.regentslabs.mobile.ui.features.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.OfflineWalletSnapshot
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentDividerTone
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentHairlineList
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.components.YukonSignalBars
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentType
import com.regentslabs.mobile.ui.theme.YukonTileTone

/**
 * Exact 1:1 visual port of Regents iOS 3.0 `RequestsTabView.swift` (Lilac chapter `#968EF1`):
 * - Signed out / empty: centered `RegentEmptyState` over `.field` backdrop.
 * - Populated: unboxed hairline sections (`Waiting for Your Signature` & `History`) over `.glows` backdrop.
 */
@Composable
fun RequestsTabScreen(
    isSignedIn: Boolean,
    paymentRequests: List<PaymentRequestRecord>,
    cloakApprovals: List<CloakPendingApproval>,
    hideBalances: Boolean,
    networkStatus: NetworkMonitor.Status = NetworkMonitor.Status(),
    walletSnapshotCachedAtMs: Long? = null,
    onOpenSignIn: () -> Unit,
    onViewAgents: () -> Unit,
    onRefresh: () -> Unit,
    onSelectPaymentRequest: (PaymentRequestRecord) -> Unit,
    onSelectCloakApproval: (CloakPendingApproval) -> Unit,
) {
    val chapter = LocalRegentChapter.current

    if (!isSignedIn) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            RegentEmptyState(
                title = "Payment requests",
                message = "Sign in to review Base USDC requests. Each payment needs your signature.",
                actionLabel = "Sign In",
                onAction = onOpenSignIn,
            )
        }
        return
    }

    if (paymentRequests.isEmpty() && cloakApprovals.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            RegentEmptyState(
                title = "You’re all caught up",
                message = "When a paired agent requests USDC, you’ll see the amount and recipient here.",
                actionLabel = "View Agents",
                onAction = onViewAgents,
            )
        }
        return
    }

    val waitingPayments = paymentRequests.filter { it.isWaiting }
    val resolvedPayments = paymentRequests.filterNot { it.isWaiting }
    val pendingTotalCount = waitingPayments.size + cloakApprovals.size
    val pendingUsdc = waitingPayments.fold(BaseUSDC.ZERO) { acc, r -> acc + r.parsedAmount }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Warm Ochre Yukon mineral hero summary card for pending approvals
        item {
            YukonMineralCard(
                tone = YukonTileTone.WARM_OCHRE,
                contentPadding = PaddingValues(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Biometric approval queue",
                            style = RegentType.Eyebrow,
                            color = RegentColors.MineralInkSecondary,
                        )
                        Text(
                            text = if (pendingTotalCount > 0) {
                                "$pendingTotalCount waiting for signature"
                            } else {
                                "All requests resolved"
                            },
                            style = RegentType.Title,
                            color = RegentColors.MineralInkPrimary,
                        )
                    }
                    YukonSignalBars(
                        activeBars = pendingTotalCount.coerceIn(1, 3),
                        size = 28.dp,
                    )
                }
                if (waitingPayments.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (hideBalances) {
                            "Pending amount hidden"
                        } else {
                            "${pendingUsdc.formattedDollars()} USDC awaiting your Slide-to-Sign"
                        },
                        style = RegentType.MonoSmall,
                        color = RegentColors.MineralInkSecondary,
                    )
                }
            }
        }
        if (networkStatus.posture.isLowBandwidth) {
            item {
                val label = when (networkStatus.posture) {
                    NetworkPosture.OFFLINE -> {
                        val age = walletSnapshotCachedAtMs?.let { OfflineWalletSnapshot(cachedAtEpochMs = it).freshnessLabel() }
                        if (age != null) "Offline · Saved $age" else "Offline · Showing saved requests"
                    }
                    else -> "Low bandwidth · Compact sync"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(RegentColors.Surface)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(RegentColors.Warning),
                    )
                    Text(text = label, style = RegentType.MonoSmall, color = RegentColors.Chrome)
                }
            }
        }
        if (cloakApprovals.isNotEmpty()) {
            item {
                RegentCard(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RegentSectionEyebrow(text = "Cloak Desktop Approvals", accent = RegentColors.Warning)
                    Spacer(Modifier.height(6.dp))
                    RegentHairlineList(items = cloakApprovals, tone = RegentDividerTone.BORDER) { _, approval ->
                        CloakApprovalHairlineRow(
                            approval = approval,
                            hideBalances = hideBalances,
                            onClick = { onSelectCloakApproval(approval) },
                        )
                    }
                }
            }
        }

        if (waitingPayments.isNotEmpty()) {
            item {
                RegentCard(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RegentSectionEyebrow(text = "Waiting for Your Signature", accent = chapter.key)
                    Spacer(Modifier.height(6.dp))
                    RegentHairlineList(items = waitingPayments, tone = RegentDividerTone.BORDER) { _, req ->
                        PaymentRequestHairlineRow(
                            request = req,
                            hideBalances = hideBalances,
                            onClick = { onSelectPaymentRequest(req) },
                        )
                    }
                }
            }
        }

        if (resolvedPayments.isNotEmpty()) {
            item {
                RegentCard(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RegentSectionEyebrow(text = "History", accent = chapter.key)
                    Spacer(Modifier.height(6.dp))
                    RegentHairlineList(items = resolvedPayments.take(20), tone = RegentDividerTone.BORDER) { _, req ->
                        PaymentRequestHairlineRow(
                            request = req,
                            hideBalances = hideBalances,
                            onClick = { onSelectPaymentRequest(req) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloakApprovalHairlineRow(
    approval: CloakPendingApproval,
    hideBalances: Boolean,
    onClick: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val tone = when {
        approval.safetyBlockReason != null -> RegentColors.Error
        approval.isPrivateMoneyRail -> chapter.key
        else -> RegentColors.Warning
    }
    val badgeLabel = when {
        approval.safetyBlockReason != null -> "Blocked"
        !approval.privacyMetadata?.protocolBadge.isNullOrBlank() -> approval.privacyMetadata?.protocolBadge.orEmpty().take(16)
        approval.isPrivateMoneyRail -> approval.resolvedKind.label
        else -> "Cloak"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = approval.title,
                style = RegentType.DisplayItem,
                color = tone,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (approval.effectiveDetail.isNotBlank()) {
                Text(
                    text = approval.effectiveDetail,
                    style = RegentType.Body14,
                    color = RegentColors.TextMuted,
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val amountDisplay = approval.formattedAmount?.takeIf { it.isNotBlank() }
                ?: approval.amount?.let { "${it.formattedDollars()} USDC" }
            if (amountDisplay != null) {
                Text(
                    text = if (hideBalances) "••••" else amountDisplay,
                    style = RegentType.NumeralRowLarge,
                    color = tone,
                )
            }
            RequestStatusBadge(
                label = badgeLabel,
                icon = Icons.Rounded.Computer,
                tone = tone,
            )
        }
    }
}

/**
 * Exact 1:1 port of iOS `PaymentRequestRow` (`RequestsTabView.swift`):
 * Unboxed hairline row: Lilac Display agent name + muted note on left; Lilac Numeral `$12.50 USDC` + tinted status capsule on right.
 */
@Composable
private fun PaymentRequestHairlineRow(
    request: PaymentRequestRecord,
    hideBalances: Boolean,
    onClick: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val isPaid = request.status.equals("paid", ignoreCase = true)
    val statusColor = when {
        request.isWaiting -> RegentColors.Warning
        isPaid -> RegentColors.Success
        else -> RegentColors.TextMuted
    }
    val statusLabel = when {
        request.isWaiting -> "Waiting"
        isPaid -> "Paid"
        else -> "Declined"
    }
    val statusIcon = when {
        request.isWaiting -> Icons.Rounded.Schedule
        isPaid -> Icons.Rounded.Check
        else -> Icons.Rounded.Remove
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = request.agentName,
                style = RegentType.DisplayItem,
                color = chapter.key,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (request.effectiveNote.isNotBlank()) {
                Text(
                    text = request.effectiveNote,
                    style = RegentType.Body14,
                    color = RegentColors.TextMuted,
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (hideBalances) "••••" else "${request.parsedAmount.formattedDollars()} USDC",
                style = if (request.isWaiting) RegentType.NumeralRowLarge else RegentType.NumeralRow,
                color = chapter.key,
                maxLines = 1,
            )
            RequestStatusBadge(
                label = statusLabel,
                icon = statusIcon,
                tone = statusColor,
            )
        }
    }
}

@Composable
private fun RequestStatusBadge(
    label: String,
    icon: ImageVector,
    tone: Color,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(tone.copy(alpha = RegentColors.TintFillAlpha))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tone,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = label,
            style = RegentType.ModelPill.copy(fontSize = 12.sp),
            color = tone,
        )
    }
}
