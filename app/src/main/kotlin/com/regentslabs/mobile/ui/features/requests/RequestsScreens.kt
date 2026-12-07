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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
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
    val waitingPayments = paymentRequests.filter { it.isWaiting }
    val pastPayments = paymentRequests.filterNot { it.isWaiting }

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
                        text = "${waitingPayments.size + cloakApprovals.size} awaiting sign-off",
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
                        RegentStatusPill(approval.kind.replace('_', ' ').uppercase(), color = RegentColors.Warning)
                    }
                    if (approval.effectiveDetail.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(approval.effectiveDetail, style = RegentType.Body, color = RegentColors.TextMuted)
                    }
                    approval.amount?.let { amt ->
                        Spacer(Modifier.height(6.dp))
                        Text(if (hideBalances) "••••" else amt.formattedWithTicker(), style = RegentType.Mono, color = RegentColors.Warning)
                    }
                }
            }
        }

        if (waitingPayments.isNotEmpty()) {
            item {
                RegentSectionEyebrow(text = "Waiting Agent USDC Requests", accent = chapter.key)
            }
            items(waitingPayments, key = { it.id }) { req ->
                PaymentRequestCard(
                    request = req,
                    hideBalances = hideBalances,
                    onClick = { onSelectPaymentRequest(req) },
                )
            }
        }

        if (waitingPayments.isEmpty() && cloakApprovals.isEmpty()) {
            item {
                RegentEmptyState(
                    icon = Icons.Rounded.CheckCircle,
                    title = "All caught up",
                    message = "When a paired agent requests Base USDC above your guardrail policy, or Cloak Desktop requests biometric confirmation, it arrives here.",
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
        request.isWaiting -> chapter.key
        request.status.equals("paid", true) -> RegentColors.Success
        else -> RegentColors.TextMuted
    }
    RegentCard(
        borderColor = if (request.isWaiting) chapter.key.copy(alpha = 0.42f) else RegentColors.Border,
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
                        ?: EvmAddress.parse(request.effectiveRecipient)?.shortened
                        ?: request.effectiveRecipient,
                    style = RegentType.Mono,
                    color = RegentColors.TextMuted,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (hideBalances) "••••" else request.parsedAmount.formattedDollars(),
                    style = RegentType.NumeralLarge,
                    color = statusColor,
                )
                RegentStatusPill(label = request.status.uppercase(), color = statusColor)
            }
        }
        if (request.effectiveNote.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(text = request.effectiveNote, style = RegentType.Body, color = RegentColors.TextMuted)
        }
    }
}
