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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.OfflineWalletSnapshot
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.data.hardware.NotificationAccessState
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentCardSlice
import com.regentslabs.mobile.ui.components.RegentDividerTone
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentHairlineList
import com.regentslabs.mobile.ui.components.RegentNotificationRecoveryNotice
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.components.YukonSignalBars
import com.regentslabs.mobile.ui.components.formatCount
import com.regentslabs.mobile.ui.components.normalizeDisplayName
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
    notificationAccessState: NotificationAccessState = NotificationAccessState.ENABLED,
    onRequestNotificationPermission: () -> Unit = {},
    onOpenNotificationSettings: () -> Unit = {},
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
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RegentEmptyState(
                    title = "You’re all caught up",
                    message = "When a paired agent requests USDC, you’ll see the amount and recipient here.",
                    actionLabel = "View Agents",
                    onAction = onViewAgents,
                )
                if (notificationAccessState != NotificationAccessState.ENABLED) {
                    RegentNotificationRecoveryNotice(
                        accessState = notificationAccessState,
                        permissionMessage = "Approval alerts are off. Enable notifications for pending requests.",
                        blockedMessage = "Approval alerts are blocked in Android Settings.",
                        onEnable = onRequestNotificationPermission,
                        onOpenSettings = onOpenNotificationSettings,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
        }
        return
    }

    val waitingPayments = paymentRequests.filter { it.isWaiting }
    val resolvedPayments = paymentRequests.filterNot { it.isWaiting }
    val pendingTotalCount = waitingPayments.size + cloakApprovals.size
    val pendingUsdc = waitingPayments.fold(BaseUSDC.ZERO) { acc, r -> acc.saturatingPlus(r.parsedAmount) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.Top,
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Biometric approval queue",
                            style = RegentType.Eyebrow,
                            color = RegentColors.MineralInkSecondary,
                        )
                        Text(
                            text = if (pendingTotalCount > 0) {
                                "${formatCount(pendingTotalCount)} waiting for signature"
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
        if (notificationAccessState != NotificationAccessState.ENABLED) {
            item {
                RegentNotificationRecoveryNotice(
                    accessState = notificationAccessState,
                    permissionMessage = "Approval alerts are off.",
                    blockedMessage = "Approval alerts are blocked in Android Settings.",
                    onEnable = onRequestNotificationPermission,
                    onOpenSettings = onOpenNotificationSettings,
                    modifier = Modifier.padding(top = 12.dp),
                )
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
                        .padding(top = 14.dp)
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
        // Virtualized LazyColumn slices for Cloak approvals, Waiting payments, and History (smooth at 1,000+ rows)
        if (cloakApprovals.isNotEmpty()) {
            itemsIndexed(
                items = cloakApprovals,
                key = { _, app -> "cloak_app_${app.id}" },
            ) { idx, approval ->
                RegentCardSlice(
                    isFirst = idx == 0,
                    isLast = idx == cloakApprovals.lastIndex,
                    modifier = Modifier.padding(top = if (idx == 0) 16.dp else 0.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (idx == 0) 14.dp else 0.dp,
                        bottom = if (idx == cloakApprovals.lastIndex) 10.dp else 0.dp,
                    ),
                ) {
                    if (idx == 0) {
                        RegentSectionEyebrow(text = "Cloak Desktop Approvals", accent = RegentColors.Warning)
                        Spacer(Modifier.height(6.dp))
                    }
                    CloakApprovalHairlineRow(
                        approval = approval,
                        hideBalances = hideBalances,
                        onClick = { onSelectCloakApproval(approval) },
                    )
                }
            }
        }

        if (waitingPayments.isNotEmpty()) {
            itemsIndexed(
                items = waitingPayments,
                key = { _, req -> "waiting_req_${req.id}" },
            ) { idx, req ->
                RegentCardSlice(
                    isFirst = idx == 0,
                    isLast = idx == waitingPayments.lastIndex,
                    modifier = Modifier.padding(top = if (idx == 0) 16.dp else 0.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (idx == 0) 14.dp else 0.dp,
                        bottom = if (idx == waitingPayments.lastIndex) 10.dp else 0.dp,
                    ),
                ) {
                    if (idx == 0) {
                        RegentSectionEyebrow(text = "Waiting for Your Signature", accent = chapter.key)
                        Spacer(Modifier.height(6.dp))
                    }
                    PaymentRequestHairlineRow(
                        request = req,
                        hideBalances = hideBalances,
                        onClick = { onSelectPaymentRequest(req) },
                    )
                }
            }
        }

        if (resolvedPayments.isNotEmpty()) {
            val recentResolved = resolvedPayments.take(50)
            itemsIndexed(
                items = recentResolved,
                key = { _, req -> "resolved_req_${req.id}" },
            ) { idx, req ->
                RegentCardSlice(
                    isFirst = idx == 0,
                    isLast = idx == recentResolved.lastIndex,
                    modifier = Modifier.padding(top = if (idx == 0) 16.dp else 0.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (idx == 0) 14.dp else 0.dp,
                        bottom = if (idx == recentResolved.lastIndex) 10.dp else 0.dp,
                    ),
                ) {
                    if (idx == 0) {
                        RegentSectionEyebrow(text = "History", accent = chapter.key)
                        Spacer(Modifier.height(6.dp))
                    }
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

@Composable
private fun CloakApprovalHairlineRow(
    approval: CloakPendingApproval,
    hideBalances: Boolean,
    onClick: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val isLargeFont = LocalDensity.current.fontScale >= 1.4f
    val tone = when {
        approval.safetyBlockReason != null -> RegentColors.Error
        approval.isPrivateMoneyRail -> chapter.key
        else -> RegentColors.Warning
    }
    val badgeLabel = when {
        approval.safetyBlockReason != null -> "Blocked"
        !approval.privacyMetadata?.protocolBadge.isNullOrBlank() -> approval.privacyMetadata?.protocolBadge.orEmpty()
        approval.isPrivateMoneyRail -> approval.resolvedKind.label
        else -> "Cloak"
    }
    val amountDisplay = approval.formattedAmount?.takeIf { it.isNotBlank() }
        ?: approval.amount?.let { "${it.formattedDollars()} USDC" }

    // Clean 2-tier layout: amount + status badge header above full-width title & clamped description
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isLargeFont) {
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
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (amountDisplay != null) {
                    Text(
                        text = if (hideBalances) "••••" else amountDisplay,
                        style = RegentType.NumeralRowLarge,
                        color = tone,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                RequestStatusBadge(
                    label = badgeLabel,
                    icon = Icons.Rounded.Computer,
                    tone = tone,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }

        Text(
            text = normalizeDisplayName(approval.title),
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
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Payment request hairline row using the 2-tier Yukon layout so amounts stay untruncated and
 * titles/notes get 100% full row width at 320dp and 200% accessibility font scale.
 */
@Composable
private fun PaymentRequestHairlineRow(
    request: PaymentRequestRecord,
    hideBalances: Boolean,
    onClick: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val isLargeFont = LocalDensity.current.fontScale >= 1.4f
    val statusNorm = request.status.trim().lowercase()
    val isPaid = statusNorm == "paid"
    val isSubmitted = statusNorm == "submitted" || statusNorm == "broadcast_unconfirmed"
    val statusColor = when {
        request.isWaiting -> RegentColors.Warning
        isPaid -> RegentColors.Success
        isSubmitted -> chapter.key
        else -> RegentColors.TextMuted
    }
    val statusLabel = when {
        request.isWaiting -> "Waiting"
        isPaid -> "Paid"
        isSubmitted -> "Submitted"
        statusNorm == "expired" -> "Expired"
        statusNorm == "failed" -> "Failed"
        statusNorm == "cancelled" || statusNorm == "canceled" -> "Cancelled"
        statusNorm == "declined" || statusNorm == "rejected" -> "Declined"
        else -> request.status.replaceFirstChar { it.uppercase() }
    }
    val statusIcon = when {
        request.isWaiting || isSubmitted -> Icons.Rounded.Schedule
        isPaid -> Icons.Rounded.Check
        else -> Icons.Rounded.Remove
    }
    val amountText = if (hideBalances) "••••" else "${request.parsedAmount.formattedDollars()} USDC"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isLargeFont) {
            Text(
                text = amountText,
                style = if (request.isWaiting) RegentType.NumeralRowLarge else RegentType.NumeralRow,
                color = chapter.key,
            )
            RequestStatusBadge(
                label = statusLabel,
                icon = statusIcon,
                tone = statusColor,
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = amountText,
                    style = if (request.isWaiting) RegentType.NumeralRowLarge else RegentType.NumeralRow,
                    color = chapter.key,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(end = 10.dp),
                )
                RequestStatusBadge(
                    label = statusLabel,
                    icon = statusIcon,
                    tone = statusColor,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }

        Text(
            text = normalizeDisplayName(request.agentName).ifBlank { "Agent" },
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
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RequestStatusBadge(
    label: String,
    icon: ImageVector,
    tone: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
