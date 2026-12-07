package com.regentslabs.mobile.ui.features.requests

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentSettlementBurst
import com.regentslabs.mobile.ui.components.RegentSlideToSignControl
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType

@Composable
fun RequestsTabScreen(
    paymentRequests: List<PaymentRequestRecord>,
    cloakApprovals: List<CloakPendingApproval>,
    hideBalances: Boolean,
    onRefresh: () -> Unit,
    onSelectPaymentRequest: (PaymentRequestRecord) -> Unit,
    onSelectCloakApproval: (CloakPendingApproval) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val pendingPayments = paymentRequests.filter { it.isPending }
    val pastPayments = paymentRequests.filterNot { it.isPending }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    RegentSectionEyebrow(text = "Approvals & Signing Queue", accent = chapter.key)
                    Text(
                        text = "${pendingPayments.size + cloakApprovals.size} awaiting sign-off",
                        style = RegentType.Title,
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh requests", tint = chapter.key)
                }
            }
        }

        if (cloakApprovals.isNotEmpty()) {
            item {
                RegentSectionEyebrow(text = "Cloak Desktop Remote Approvals", accent = RegentColors.Warning)
            }
            items(cloakApprovals, key = { it.id }) { approval ->
                RegentCard(
                    borderColor = RegentColors.Warning.copy(alpha = 0.4f),
                    onClick = { onSelectCloakApproval(approval) },
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Computer, contentDescription = null, tint = RegentColors.Warning)
                            Text(approval.title, style = RegentType.SemiBold)
                        }
                        RegentStatusPill(approval.kind.uppercase(), color = RegentColors.Warning)
                    }
                    if (approval.detail.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(approval.detail, style = RegentType.Body, color = RegentColors.TextMuted)
                    }
                    approval.amount?.let { amt ->
                        Spacer(Modifier.height(6.dp))
                        Text(if (hideBalances) "••••" else amt.formattedWithTicker(), style = RegentType.Mono, color = RegentColors.Warning)
                    }
                }
            }
        }

        if (pendingPayments.isNotEmpty()) {
            item {
                RegentSectionEyebrow(text = "Pending Agent USDC Requests", accent = chapter.key)
            }
            items(pendingPayments, key = { it.id }) { req ->
                PaymentRequestCard(
                    request = req,
                    hideBalances = hideBalances,
                    onClick = { onSelectPaymentRequest(req) },
                )
            }
        }

        if (pendingPayments.isEmpty() && cloakApprovals.isEmpty()) {
            item {
                RegentEmptyState(
                    icon = Icons.Rounded.CheckCircle,
                    title = "All caught up",
                    message = "When a paired agent requests Base USDC above your auto-approve policy, or Cloak Desktop requests biometric confirmation, it arrives here.",
                )
            }
        }

        if (pastPayments.isNotEmpty()) {
            item {
                RegentSectionEyebrow(text = "Completed & Declined", accent = RegentColors.TextMuted)
            }
            items(pastPayments.take(15), key = { it.id }) { req ->
                PaymentRequestCard(
                    request = req,
                    hideBalances = hideBalances,
                    onClick = { onSelectPaymentRequest(req) },
                )
            }
        }
    }
}

@Composable
private fun PaymentRequestCard(
    request: PaymentRequestRecord,
    hideBalances: Boolean,
    onClick: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val statusColor = when {
        request.isPending -> chapter.key
        request.status.equals("paid", true) -> RegentColors.Success
        else -> RegentColors.TextMuted
    }
    RegentCard(
        borderColor = if (request.isPending) chapter.key.copy(alpha = 0.42f) else RegentColors.Border,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = request.agentName, style = RegentType.SemiBold)
                Text(
                    text = request.recipientLabel
                        ?: EvmAddress.parse(request.recipient)?.shortened
                        ?: request.recipient,
                    style = RegentType.Mono,
                    color = RegentColors.TextMuted,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (hideBalances) "••••" else request.amount.formattedDollars(),
                    style = RegentType.NumeralLarge,
                    color = statusColor,
                )
                RegentStatusPill(label = request.status.uppercase(), color = statusColor)
            }
        }
        if (request.memo.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(text = request.memo, style = RegentType.Body, color = RegentColors.TextMuted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentRequestDetailSheet(
    request: PaymentRequestRecord,
    isSubmitting: Boolean,
    settlementBurstKey: Any?,
    onApproveAndSign: (PaymentRequestRecord) -> Unit,
    onDecline: (PaymentRequestRecord) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                RegentSectionEyebrow(text = "Base USDC Payment Request", accent = chapter.key)
                Text(text = request.amount.formattedWithTicker(), style = RegentType.NumeralHero, color = chapter.key)

                RegentCard(containerColor = RegentColors.Bg) {
                    RegentMetricRow("Requesting Agent", request.agentName)
                    RegentMetricRow(
                        "Recipient",
                        request.recipientLabel ?: EvmAddress.parse(request.recipient)?.shortened ?: request.recipient,
                        mono = true,
                    )
                    RegentMetricRow("Network", "Base Mainnet (8453)")
                    RegentMetricRow("Status", request.status.uppercase())
                    if (request.memo.isNotBlank()) {
                        RegentMetricRow("Memo", request.memo)
                    }
                    request.txHash?.let { hash ->
                        RegentMetricRow("Tx Hash", "${hash.take(10)}…${hash.takeLast(6)}", mono = true)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = RegentColors.Success)
                    Text(
                        text = "Calldata is verified on-device against Base USDC (0x8335…2913) before biometric signing.",
                        style = RegentType.Caption,
                        color = RegentColors.Success,
                    )
                }

                if (request.riskFlags.isNotEmpty()) {
                    RegentCard(
                        containerColor = RegentColors.Warning.copy(alpha = 0.12f),
                        borderColor = RegentColors.Warning.copy(alpha = 0.4f),
                    ) {
                        Text(
                            text = "Risk notice: ${request.riskFlags.joinToString(", ")}",
                            style = RegentType.Caption,
                            color = RegentColors.Warning,
                        )
                    }
                }

                if (request.isPending) {
                    RegentSlideToSignControl(
                        label = "Slide to approve ${request.amount.formattedDollars()}",
                        isLoading = isSubmitting,
                        onCommit = { onApproveAndSign(request) },
                    )
                    RegentSecondaryButton(
                        text = "Decline Request",
                        enabled = !isSubmitting,
                        onClick = { onDecline(request) },
                        borderColor = RegentColors.Error.copy(alpha = 0.4f),
                        textColor = RegentColors.Error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            RegentSettlementBurst(triggerKey = settlementBurstKey)
        }
    }
}
