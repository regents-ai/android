package com.regentslabs.mobile.ui.features.wallet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RampOptions
import com.regentslabs.mobile.core.model.RampTransaction
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentQuickAmountBar
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import com.regentslabs.mobile.viewmodel.RegentFundingMode

/**
 * Unified funding, shortfall top-up, and Coinbase onramp/offramp sheet mirroring
 * iOS `RegentFundingSheet.swift`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegentFundingSheet(
    mode: RegentFundingMode,
    smartAccountAddress: String? = null,
    buyOptions: RampOptions?,
    sellOptions: RampOptions?,
    recentSessions: List<RampTransaction>,
    isSubmitting: Boolean,
    onStartHostedCheckout: (direction: RampDirection, amount: BaseUSDC, paymentMethod: String) -> Unit,
    onSignOfframpTransfer: (RampTransaction) -> Unit = {},
    onOpenCoinbaseApp: () -> Unit,
    onOpenReceiveQr: () -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val direction = when (mode) {
        is RegentFundingMode.Ramp -> mode.direction
        RegentFundingMode.Onboarding,
        is RegentFundingMode.Shortfall,
        -> RampDirection.BUY
    }
    val isBuy = direction == RampDirection.BUY
    val initialAmount = when (mode) {
        is RegentFundingMode.Ramp -> mode.initialAmountDollars
        is RegentFundingMode.Shortfall -> mode.requiredAmount.formattedDollars(includeSymbol = false)
        RegentFundingMode.Onboarding -> "25.00"
    }
    val options = if (isBuy) buyOptions else sellOptions

    var amountText by remember(mode) { mutableStateOf(initialAmount) }
    val methods = remember(options, isBuy) {
        val serverMethods = options?.paymentMethods.orEmpty()
        if (serverMethods.isNotEmpty()) serverMethods
        else if (isBuy) listOf("GOOGLE_PAY", "CARD", "COINBASE_BALANCE", "ACH_BANK_ACCOUNT")
        else listOf("CARD", "ACH_BANK_ACCOUNT")
    }
    var selectedMethod by remember(methods) { mutableStateOf(methods.first()) }
    val parsedAmount = BaseUSDC.parse(amountText)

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
                title = if (isBuy) "Add Base USDC" else "Cash Out",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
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
                RegentFundingMode.Onboarding -> {
                    RegentSectionEyebrow(text = "Express Base Funding", accent = chapter.key)
                    Text(
                        text = "Fund your Base Smart Account in under 30 seconds to activate instant USDC transfers, agent budgets, and Venice x402 credits.",
                        style = RegentType.Body,
                        color = RegentColors.TextMuted,
                    )
                }

                is RegentFundingMode.Shortfall -> {
                    RegentSectionEyebrow(text = "Top Up Base USDC", accent = RegentColors.Warning)
                    RegentCard(
                        containerColor = RegentColors.Warning.copy(alpha = 0.12f),
                        borderColor = RegentColors.Warning.copy(alpha = 0.35f),
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        Text(
                            text = "Add ${mode.requiredAmount.formattedDollars()} to complete: ${mode.reason}",
                            style = RegentType.Caption,
                            color = RegentColors.Warning,
                        )
                    }
                }

                is RegentFundingMode.Ramp -> {
                    RegentSectionEyebrow(
                        text = if (isBuy) "Add Base USDC" else "Cash Out Base USDC",
                        accent = chapter.key,
                    )
                    Text(
                        text = if (isBuy) {
                            "Hosted Coinbase checkout via Chrome Custom Tabs"
                        } else {
                            "Sell Base USDC directly to debit card or bank"
                        },
                        style = RegentType.Body,
                        color = RegentColors.TextMuted,
                    )
                }
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount (USD / USDC)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )

            RegentQuickAmountBar(
                presets = listOf("10.00", "25.00", "50.00", "100.00"),
                selectedAmount = amountText,
                accent = chapter.key,
                onSelect = { amountText = it },
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                methods.forEach { method ->
                    val chosen = method == selectedMethod
                    RegentCard(
                        containerColor = if (chosen) chapter.keyTintFill else RegentColors.Bg,
                        borderColor = if (chosen) chapter.key.copy(alpha = 0.55f) else RegentColors.Border,
                        contentPadding = PaddingValues(12.dp),
                        onClick = { selectedMethod = method },
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = formatRampMethodLabel(method),
                                style = RegentType.SemiBold,
                            )
                            if (chosen) RegentStatusPill("Selected", color = chapter.key)
                        }
                    }
                }
            }

            RegentPrimaryButton(
                text = if (isBuy) "Continue to Hosted Checkout" else "Start Cash Out",
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                loading = isSubmitting,
                enabled = parsedAmount != null && parsedAmount.isPositive,
                onClick = { if (parsedAmount != null) onStartHostedCheckout(direction, parsedAmount, selectedMethod) },
                accentColor = chapter.key,
                contentColor = RegentColors.OnAccent,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                RegentSecondaryButton(
                    text = "Coinbase App",
                    icon = Icons.Rounded.QrCode2,
                    onClick = onOpenCoinbaseApp,
                    modifier = Modifier.weight(1f),
                )
                if (isBuy) {
                    RegentSecondaryButton(
                        text = "Receive QR",
                        onClick = {
                            onDismiss()
                            onOpenReceiveQr()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val walletAddr = remember(smartAccountAddress) { EvmAddress.parse(smartAccountAddress) }
            val readySellRamp = remember(recentSessions, walletAddr) {
                walletAddr?.let { addr ->
                    recentSessions.firstOrNull { it.transferForSigning(addr) != null }
                }
            }
            if (!isBuy && readySellRamp != null) {
                val transfer = readySellRamp.transferForSigning(walletAddr!!)
                if (transfer != null) {
                    RegentCard(
                        containerColor = chapter.keyTintFill,
                        borderColor = chapter.key.copy(alpha = 0.55f),
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        RegentSectionEyebrow(text = "Offramp Transfer Ready", accent = chapter.key)
                        Text(
                            text = "Sign verified Base USDC transfer of $${transfer.amount} to ${EvmAddress.parse(transfer.address)?.shortened ?: transfer.address} to complete cash-out.",
                            style = RegentType.Caption,
                            color = RegentColors.Prose,
                        )
                        RegentPrimaryButton(
                            text = "Sign & Send $${transfer.amount} USDC",
                            loading = isSubmitting,
                            onClick = { onSignOfframpTransfer(readySellRamp) },
                            accentColor = chapter.key,
                            contentColor = RegentColors.OnAccent,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
            }

            recentSessions.firstOrNull()?.let { latest ->
                Text(
                    text = "Latest ${latest.direction.wire}: ${latest.parsedAmount.formattedDollars()} · ${latest.status}",
                    style = RegentType.Caption,
                )
            }
            }
        }
    }
}

private fun formatRampMethodLabel(method: String): String = when (method.uppercase()) {
    "GOOGLE_PAY" -> "Google Pay"
    "CARD" -> "Debit Card"
    "COINBASE_BALANCE" -> "Coinbase Balance"
    "ACH_BANK_ACCOUNT" -> "ACH Bank Account"
    else -> method.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}
