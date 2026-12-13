package com.regentslabs.mobile.ui.features.wallet

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.RegentFundingWaterfallPolicy
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.SpendPolicyDecision
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentHoldToConfirmButton
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentQuickAmountBar
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentSettlementBurst
import com.regentslabs.mobile.ui.components.RegentSlideToSignControl
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import com.regentslabs.mobile.viewmodel.RegentTransferMode

/**
 * Unified transfer & payment execution sheet mirroring iOS `RegentTransferSheet.swift`.
 * Consolidates Direct Base USDC Send, Venice x402 EIP-3009 Top-Up, Cloak Desktop Rail Refill,
 * and SIWA Agent Payment Request Approval into one consistent Slide-to-Sign surface with
 * `RegentQuickAmountBar`, paired agent quick-pick chips, and inline waterfall shortfall recovery.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegentTransferSheet(
    mode: RegentTransferMode,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    agents: List<AgentRecord>,
    veniceBalance: VeniceAccountBalance?,
    applicableSpendPolicy: RegentSpendPolicy?,
    isSubmitting: Boolean,
    settlementBurstKey: Any?,
    onOpenScanner: () -> Unit,
    onOpenFundingForShortfall: (requiredAmount: BaseUSDC, reason: String) -> Unit,
    onSendUsdc: (recipient: EvmAddress, amount: BaseUSDC, memo: String) -> Unit,
    onTopUpVenice: (amount: BaseUSDC) -> Unit,
    onApprovePaymentRequest: (PaymentRequestRecord) -> Unit,
    onDeclinePaymentRequest: (PaymentRequestRecord) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current

    val sheetTitle = when (mode) {
        is RegentTransferMode.DirectSend -> "Send Base USDC"
        is RegentTransferMode.CloakRefill -> "Refill Cloak"
        RegentTransferMode.VeniceTopUp -> "Venice Top-Up"
        is RegentTransferMode.PaymentRequest -> "Payment Request"
    }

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
                title = sheetTitle,
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            Box(contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp)
                        .padding(top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                when (mode) {
                    is RegentTransferMode.DirectSend -> DirectSendContent(
                        initialRecipient = mode.initialRecipient,
                        initialAmount = mode.initialAmount,
                        initialMemo = mode.initialMemo,
                        smartAccountUsdc = smartAccountUsdc,
                        connectedVaults = connectedVaults,
                        agents = agents,
                        isSubmitting = isSubmitting,
                        onOpenScanner = onOpenScanner,
                        onOpenShortfall = { req ->
                            onDismiss()
                            onOpenFundingForShortfall(req, "Direct Base USDC transfer")
                        },
                        onSendUsdc = onSendUsdc,
                    )

                    is RegentTransferMode.CloakRefill -> CloakRefillContent(
                        mode = mode,
                        smartAccountUsdc = smartAccountUsdc,
                        connectedVaults = connectedVaults,
                        isSubmitting = isSubmitting,
                        onOpenShortfall = { req ->
                            onDismiss()
                            onOpenFundingForShortfall(req, "Refill ${mode.target.title}")
                        },
                        onSendUsdc = onSendUsdc,
                    )

                    RegentTransferMode.VeniceTopUp -> VeniceTopUpContent(
                        veniceBalance = veniceBalance,
                        smartAccountUsdc = smartAccountUsdc,
                        connectedVaults = connectedVaults,
                        isSubmitting = isSubmitting,
                        onOpenShortfall = { req ->
                            onDismiss()
                            onOpenFundingForShortfall(req, "Venice Private x402 credits")
                        },
                        onTopUpVenice = onTopUpVenice,
                    )

                    is RegentTransferMode.PaymentRequest -> PaymentRequestContent(
                        request = mode.request,
                        applicablePolicy = applicableSpendPolicy,
                        smartAccountUsdc = smartAccountUsdc,
                        connectedVaults = connectedVaults,
                        isSubmitting = isSubmitting,
                        onOpenShortfall = { req ->
                            onDismiss()
                            onOpenFundingForShortfall(req, "Approve ${mode.request.agentName} request")
                        },
                        onApprove = onApprovePaymentRequest,
                        onDecline = onDeclinePaymentRequest,
                        accent = chapter.key,
                    )
                }
            }
            RegentSettlementBurst(triggerKey = settlementBurstKey)
            }
        }
    }
}

@Composable
private fun DirectSendContent(
    initialRecipient: String,
    initialAmount: String,
    initialMemo: String,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    agents: List<AgentRecord>,
    isSubmitting: Boolean,
    onOpenScanner: () -> Unit,
    onOpenShortfall: (BaseUSDC) -> Unit,
    onSendUsdc: (EvmAddress, BaseUSDC, String) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var recipientInput by remember(initialRecipient) { mutableStateOf(initialRecipient) }
    var amountInput by remember(initialAmount) { mutableStateOf(initialAmount) }
    var memoInput by remember(initialMemo) { mutableStateOf(initialMemo) }

    val parsedRecipient = EvmAddress.parse(recipientInput)
    val parsedAmount = BaseUSDC.parse(amountInput)
    val fundingPlan = evaluateWaterfall(parsedAmount, smartAccountUsdc, connectedVaults)

    RegentSectionEyebrow(text = "Send Base USDC", accent = chapter.key)
    Text(text = "Available: ${smartAccountUsdc.formattedWithTicker()}", style = RegentType.Caption)

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = recipientInput,
            onValueChange = { recipientInput = it },
            label = { Text("Recipient 0x address") },
            singleLine = true,
            shape = RoundedCornerShape(RegentDimens.InputRadius),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onOpenScanner) {
            Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Scan recipient QR", tint = chapter.key)
        }
    }

    // Quick-pick paired agent addresses (matching iOS RegentTransferSheet)
    val agentChips = remember(agents) { agents.filter { EvmAddress.isValid(it.walletAddress) }.take(5) }
    if (agentChips.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            agentChips.forEach { agent ->
                val selected = recipientInput.equals(agent.walletAddress, ignoreCase = true)
                RegentStatusPill(
                    label = agent.name,
                    color = if (selected) chapter.key else RegentColors.TextMuted,
                    onClick = { recipientInput = agent.walletAddress },
                )
            }
        }
    }

    OutlinedTextField(
        value = amountInput,
        onValueChange = { amountInput = it },
        label = { Text("Amount (USDC)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(RegentDimens.InputRadius),
        modifier = Modifier.fillMaxWidth(),
    )

    RegentQuickAmountBar(
        presets = listOf("5.00", "10.00", "25.00", "50.00"),
        selectedAmount = amountInput,
        maxBalance = smartAccountUsdc,
        accent = chapter.key,
        onSelect = { amountInput = it },
    )

    OutlinedTextField(
        value = memoInput,
        onValueChange = { memoInput = it.take(280) },
        label = { Text("Memo (optional)") },
        singleLine = true,
        shape = RoundedCornerShape(RegentDimens.InputRadius),
        modifier = Modifier.fillMaxWidth(),
    )

    RegentFundingShortfallBanner(
        fundingPlan = fundingPlan,
        onOpenFunding = { amount -> onOpenShortfall(amount) },
    )

    // R4: Never block a user's money press using stale cached balance; surface shortfall banner as guidance only.
    val canSubmit = parsedRecipient != null &&
        parsedAmount != null &&
        parsedAmount.isPositive

    RegentSlideToSignControl(
        label = if (parsedAmount != null && parsedAmount.isPositive) {
            "Slide to send ${parsedAmount.formattedDollars()}"
        } else {
            "Enter address & amount"
        },
        enabled = canSubmit,
        isLoading = isSubmitting,
        onCommit = {
            if (parsedRecipient != null && parsedAmount != null) {
                onSendUsdc(parsedRecipient, parsedAmount, memoInput.trim())
            }
        },
    )
}

@Composable
private fun CloakRefillContent(
    mode: RegentTransferMode.CloakRefill,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    isSubmitting: Boolean,
    onOpenShortfall: (BaseUSDC) -> Unit,
    onSendUsdc: (EvmAddress, BaseUSDC, String) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val target = mode.target
    var amountInput by remember(target) { mutableStateOf("10.00") }
    val parsedAmount = BaseUSDC.parse(amountInput)
    val fundingPlan = evaluateWaterfall(parsedAmount, smartAccountUsdc, connectedVaults)

    RegentSectionEyebrow(text = "Refill ${target.title}", accent = chapter.key)
    Text(text = "Base USDC transfer to ${target.deviceName}", style = RegentType.Title)

    RegentCard(containerColor = RegentColors.Bg) {
        RegentMetricRow("Target Rail", "${target.title} (${target.network})")
        RegentMetricRow("Deposit Address", target.depositAddress.shortened, mono = true)
        RegentMetricRow("Current Rail Balance", target.currentBalance.formattedDollars(), mono = true)
        RegentMetricRow("Smart Account USDC", smartAccountUsdc.formattedDollars(), mono = true)
    }

    OutlinedTextField(
        value = amountInput,
        onValueChange = { amountInput = it },
        label = { Text("Refill amount (USDC)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(RegentDimens.InputRadius),
        modifier = Modifier.fillMaxWidth(),
    )

    RegentQuickAmountBar(
        presets = listOf("5.00", "10.00", "25.00", "50.00"),
        selectedAmount = amountInput,
        maxBalance = smartAccountUsdc,
        accent = chapter.key,
        onSelect = { amountInput = it },
    )

    RegentFundingShortfallBanner(
        fundingPlan = fundingPlan,
        onOpenFunding = { amount -> onOpenShortfall(amount) },
    )

    val canSubmit = parsedAmount != null && parsedAmount.isPositive

    RegentSlideToSignControl(
        label = if (canSubmit) "Slide to refill ${parsedAmount.formattedDollars()}" else "Enter refill amount",
        enabled = canSubmit,
        isLoading = isSubmitting,
        onCommit = {
            if (parsedAmount != null) {
                onSendUsdc(target.depositAddress, parsedAmount, "Refill ${target.title} (${target.deviceName})")
            }
        },
    )
}

@Composable
private fun VeniceTopUpContent(
    veniceBalance: VeniceAccountBalance?,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    isSubmitting: Boolean,
    onOpenShortfall: (BaseUSDC) -> Unit,
    onTopUpVenice: (BaseUSDC) -> Unit,
) {
    var amountText by remember { mutableStateOf("5.00") }
    val parsed = BaseUSDC.parse(amountText)
    val fundingPlan = evaluateWaterfall(parsed, smartAccountUsdc, connectedVaults)
    val canPay = parsed != null && parsed.isPositive

    RegentSectionEyebrow(text = "Venice Private x402 Top-Up", accent = RegentColors.Success)
    Text(text = "Sign EIP-3009 Base USDC authorization for zero-retention AI", style = RegentType.Title)

    RegentCard(containerColor = RegentColors.Bg) {
        RegentMetricRow("Venice Balance", veniceBalance?.usdUsdc?.formattedDollars() ?: "$0.00", mono = true)
        RegentMetricRow("Smart Account USDC", smartAccountUsdc.formattedDollars(), mono = true)
    }

    RegentQuickAmountBar(
        presets = listOf("2.00", "5.00", "10.00", "25.00"),
        selectedAmount = amountText,
        accent = RegentColors.Success,
        onSelect = { amountText = it },
    )

    OutlinedTextField(
        value = amountText,
        onValueChange = { amountText = it },
        label = { Text("Top-up amount (USDC)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(RegentDimens.InputRadius),
        modifier = Modifier.fillMaxWidth(),
    )

    RegentFundingShortfallBanner(
        fundingPlan = fundingPlan,
        onOpenFunding = { amount -> onOpenShortfall(amount) },
    )

    RegentSlideToSignControl(
        label = if (canPay) "Slide to authorize ${parsed.formattedDollars()} x402" else "Enter top-up amount",
        enabled = canPay,
        isLoading = isSubmitting,
        onCommit = { if (parsed != null) onTopUpVenice(parsed) },
    )
}

@Composable
private fun PaymentRequestContent(
    request: PaymentRequestRecord,
    applicablePolicy: RegentSpendPolicy?,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    isSubmitting: Boolean,
    onOpenShortfall: (BaseUSDC) -> Unit,
    onApprove: (PaymentRequestRecord) -> Unit,
    onDecline: (PaymentRequestRecord) -> Unit,
    accent: androidx.compose.ui.graphics.Color,
) {
    val decision = RegentSpendPolicy.evaluateOptional(applicablePolicy, request.parsedAmount)
    val fundingPlan = evaluateWaterfall(request.parsedAmount, smartAccountUsdc, connectedVaults)

    RegentSectionEyebrow(text = "Base USDC Payment Request", accent = accent)
    Text(text = request.parsedAmount.formattedWithTicker(), style = RegentType.NumeralHero, color = accent)

    RegentCard(containerColor = RegentColors.Bg) {
        RegentMetricRow("Requesting Agent", request.agentName)
        request.recipientLabel?.takeIf { it.isNotBlank() }?.let { label ->
            RegentMetricRow("Recipient Name", label)
        }
        // T16: Always show the actual Base recipient address so an agent name can never masquerade as another payee.
        RegentMetricRow(
            "Recipient Address",
            request.recipientAddress?.shortened ?: request.effectiveRecipient,
            mono = true,
        )
        RegentMetricRow("Network", "Base Mainnet (8453)")
        RegentMetricRow("Status", request.status.uppercase())
        RegentMetricRow(
            "Guardrail",
            when (decision) {
                is SpendPolicyDecision.AutoApprove -> "Auto (${decision.remainingDailyUsdc.formattedDollars()} left)"
                is SpendPolicyDecision.RequireBiometric -> "Biometric required"
                is SpendPolicyDecision.Deny -> if (applicablePolicy?.isPaused == true) "Policy paused" else "Blocked by policy"
            },
            valueColor = when (decision) {
                is SpendPolicyDecision.AutoApprove -> RegentColors.Success
                is SpendPolicyDecision.RequireBiometric -> accent
                is SpendPolicyDecision.Deny -> RegentColors.Error
            },
        )
        if (request.effectiveNote.isNotBlank()) {
            RegentMetricRow("Note", request.effectiveNote)
        }
        request.txHash?.let { hash ->
            RegentMetricRow("Tx Hash", "${hash.take(10)}…${hash.takeLast(6)}", mono = true)
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = RegentColors.Success)
        Text(
            text = "Calldata is verified on-device against Base USDC (0x8335…2913) before signing.",
            style = RegentType.Caption,
            color = RegentColors.Success,
        )
    }

    if (request.isWaiting) {
        RegentFundingShortfallBanner(
            fundingPlan = fundingPlan,
            onOpenFunding = { amount -> onOpenShortfall(amount) },
        )

        // R4: Allow approval slide to reach the wallet even if cached balance is stale; only user's spend policy pause blocks.
        val readyToSign = decision !is SpendPolicyDecision.Deny

        RegentSlideToSignControl(
            label = when {
                decision is SpendPolicyDecision.Deny ->
                    if (applicablePolicy?.isPaused == true) "Agent spend policy paused" else "Blocked by spend guardrail"
                else -> "Slide to approve ${request.parsedAmount.formattedDollars()}"
            },
            enabled = readyToSign,
            isLoading = isSubmitting,
            onCommit = { onApprove(request) },
        )
        RegentHoldToConfirmButton(
            label = "Hold to decline request",
            enabled = true,
            onConfirm = { onDecline(request) },
        )
    }
}

@Composable
internal fun RegentFundingShortfallBanner(
    fundingPlan: RegentFundingWaterfallPolicy.FundingPlan?,
    onOpenFunding: (BaseUSDC) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    when (fundingPlan) {
        is RegentFundingWaterfallPolicy.FundingPlan.TransferFromVault -> {
            RegentCard(
                containerColor = RegentColors.Warning.copy(alpha = 0.12f),
                borderColor = RegentColors.Warning.copy(alpha = 0.35f),
            ) {
                Text(
                    text = "Cached balance is ${fundingPlan.shortfall.formattedDollars()} short. Transfer from '${fundingPlan.recommendedVault.label}' (${fundingPlan.recommendedVault.baseUsdcBalance.formattedDollars()}) to your Receive address, or buy USDC via Coinbase.",
                    style = RegentType.Caption,
                    color = RegentColors.Warning,
                )
                Spacer(Modifier.height(8.dp))
                RegentPrimaryButton(
                    text = "Buy ${fundingPlan.shortfall.formattedDollars()} via Coinbase",
                    onClick = { onOpenFunding(fundingPlan.shortfall) },
                    accentColor = chapter.key,
                    contentColor = RegentColors.OnAccent,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        is RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp -> {
            RegentCard(
                containerColor = RegentColors.Warning.copy(alpha = 0.12f),
                borderColor = RegentColors.Warning.copy(alpha = 0.35f),
            ) {
                Text(
                    text = "You need ${fundingPlan.shortfall.formattedDollars()} more Base USDC.",
                    style = RegentType.Caption,
                    color = RegentColors.Warning,
                )
                Spacer(Modifier.height(8.dp))
                RegentPrimaryButton(
                    text = "Add ${fundingPlan.suggestedTopUpAmount.formattedDollars()} via Coinbase",
                    onClick = { onOpenFunding(fundingPlan.suggestedTopUpAmount) },
                    accentColor = chapter.key,
                    contentColor = RegentColors.OnAccent,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        else -> Unit
    }
}

@Composable
private fun evaluateWaterfall(
    required: BaseUSDC?,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
): RegentFundingWaterfallPolicy.FundingPlan? = remember(required, smartAccountUsdc, connectedVaults) {
    if (required == null || !required.isPositive) null
    else RegentFundingWaterfallPolicy.evaluate(
        required = required,
        smartAccountBalance = smartAccountUsdc,
        connectedVaults = connectedVaults.mapNotNull { w ->
            EvmAddress.parse(w.address)?.let { addr ->
                RegentFundingWaterfallPolicy.VaultCandidate(w.address, w.label, addr, w.usdc, w.source)
            }
        },
    )
}
