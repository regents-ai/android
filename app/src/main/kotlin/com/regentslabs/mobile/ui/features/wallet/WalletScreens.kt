package com.regentslabs.mobile.ui.features.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.ActivityRecord
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RampOption
import com.regentslabs.mobile.core.model.RampSession
import com.regentslabs.mobile.core.model.RegentFundingWaterfallPolicy
import com.regentslabs.mobile.core.model.VeniceX402Balance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.ui.components.QrCodeImage
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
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
fun WalletTabScreen(
    smartAccountAddress: String?,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    cloakWallets: CloakWalletsSummaryResponse?,
    veniceX402Balance: VeniceX402Balance?,
    recentActivity: List<ActivityRecord>,
    hideBalances: Boolean,
    showExpressFundingBanner: Boolean,
    isRefreshing: Boolean,
    settlementBurstKey: Any?,
    onRefresh: () -> Unit,
    onOpenSend: () -> Unit,
    onOpenReceive: () -> Unit,
    onOpenOnramp: () -> Unit,
    onOpenOfframp: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenConnectedVaults: () -> Unit,
    onOpenVeniceTopUp: () -> Unit,
    onOpenFullActivity: () -> Unit,
    onDismissExpressFunding: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val totalConnected = connectedVaults.fold(BaseUSDC.ZERO) { acc, w -> acc + w.usdc } +
        (cloakWallets?.wallets?.fold(BaseUSDC.ZERO) { acc, w -> acc + w.usdc } ?: BaseUSDC.ZERO)

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Hero Balance Card
        item {
            Box(contentAlignment = Alignment.Center) {
                RegentCard(
                    borderColor = chapter.key.copy(alpha = 0.28f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RegentSectionEyebrow(text = "Base USDC · Smart Account", accent = chapter.key, modifier = Modifier.weight(1f))
                        IconButton(onClick = onRefresh, modifier = Modifier.size(30.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh balances",
                                tint = if (isRefreshing) chapter.key else RegentColors.TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (hideBalances) "••••••" else smartAccountUsdc.formattedDollars(),
                        style = RegentType.NumeralHero,
                        color = RegentColors.Chrome,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = EvmAddress.parse(smartAccountAddress)?.shortened ?: "Provisioning Base account",
                            style = RegentType.Mono,
                            color = RegentColors.TextMuted,
                        )
                        RegentStatusPill(label = "BASE 8453", color = chapter.key)
                    }

                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WalletQuickAction("Send", Icons.AutoMirrored.Rounded.CallMade, chapter.key, onOpenSend, Modifier.weight(1f))
                        WalletQuickAction("Receive", Icons.AutoMirrored.Rounded.CallReceived, chapter.key, onOpenReceive, Modifier.weight(1f))
                        WalletQuickAction("Add", Icons.Rounded.Add, chapter.key, onOpenOnramp, Modifier.weight(1f))
                        WalletQuickAction("Cash Out", Icons.Rounded.Download, chapter.key, onOpenOfframp, Modifier.weight(1f))
                    }
                }
                RegentSettlementBurst(triggerKey = settlementBurstKey)
            }
        }

        // Express Funding Onboarding Card (when balance is $0)
        if (showExpressFundingBanner && smartAccountUsdc.isZero) {
            item {
                RegentCard(
                    containerColor = chapter.glowRest.copy(alpha = 0.72f),
                    borderColor = chapter.key.copy(alpha = 0.45f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RegentSectionEyebrow(text = "Express Base Funding", accent = chapter.key, modifier = Modifier.weight(1f))
                        IconButton(onClick = onDismissExpressFunding, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = RegentColors.TextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Fund with Google Pay, Debit Card, or Coinbase in under 30 seconds to activate instant USDC payments and agent budgets.",
                        style = RegentType.Body,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RegentPrimaryButton(
                            text = "Add Base USDC",
                            onClick = onOpenOnramp,
                            accentColor = chapter.key,
                            contentColor = RegentColors.OnAccent,
                            modifier = Modifier.weight(1f),
                        )
                        RegentSecondaryButton(
                            text = "Scan QR",
                            icon = Icons.Rounded.QrCodeScanner,
                            onClick = onOpenScanner,
                        )
                    }
                }
            }
        }

        // Connected Vaults & Cloak Wallets Summary
        item {
            RegentCard(onClick = onOpenConnectedVaults, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(chapter.keyTintFill),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null, tint = chapter.key, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text(text = "Connected Vaults", style = RegentType.SemiBold)
                            Text(
                                text = "${connectedVaults.size + (cloakWallets?.wallets?.size ?: 0)} linked vault(s)" +
                                    if (cloakWallets?.signatureVerified == true) " · Cloak HMAC verified" else "",
                                style = RegentType.Caption,
                            )
                        }
                    }
                    Text(
                        text = if (hideBalances) "••••" else totalConnected.formattedDollars(),
                        style = RegentType.NumeralLarge,
                        color = chapter.key,
                    )
                }
            }
        }

        // Venice x402 Private Inference Credits
        item {
            RegentCard(onClick = onOpenVeniceTopUp, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(RegentColors.Success.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, tint = RegentColors.Success, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text(text = "Venice x402 Credits", style = RegentType.SemiBold)
                            Text(text = "Pay-as-you-go Base USDC for TEE private AI", style = RegentType.Caption)
                        }
                    }
                    RegentStatusPill(
                        label = if (hideBalances) "••••" else (veniceX402Balance?.balance?.formattedDollars() ?: "Top Up"),
                        color = RegentColors.Success,
                    )
                }
            }
        }

        // Recent Activity Preview
        item {
            RegentSectionEyebrow(
                text = "Recent Activity",
                accent = chapter.key,
                trailing = {
                    TextButton(onClick = onOpenFullActivity) {
                        Text("View all", color = chapter.key)
                    }
                },
            )
        }

        if (recentActivity.isEmpty()) {
            item {
                RegentEmptyState(
                    icon = Icons.Rounded.AccountBalanceWallet,
                    title = "No Base USDC activity yet",
                    message = "Payments, agent settlements, Venice x402 top-ups, and Coinbase ramps appear here in one unified ledger.",
                )
            }
        } else {
            items(recentActivity.take(6), key = { it.id }) { item ->
                ActivityRowCard(item = item, hideBalances = hideBalances)
            }
        }
    }
}

@Composable
private fun WalletQuickAction(
    label: String,
    icon: ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(RegentColors.Bg)
            .border(1.dp, RegentColors.Border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = accent, modifier = Modifier.size(20.dp))
        Text(text = label, style = RegentType.Caption, color = RegentColors.Chrome)
    }
}

@Composable
fun ActivityRowCard(
    item: ActivityRecord,
    hideBalances: Boolean,
) {
    val isIn = item.direction.equals("in", ignoreCase = true)
    val amountColor = if (isIn) RegentColors.Success else RegentColors.Chrome
    RegentCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = item.title, style = RegentType.SemiBold)
                if (item.subtitle.isNotBlank()) {
                    Text(text = item.subtitle, style = RegentType.Caption)
                }
                Text(text = "${item.kind.uppercase()} · ${item.status}", style = RegentType.Caption, color = RegentColors.TextSubtle)
            }
            item.amount?.let { amt ->
                Text(
                    text = if (hideBalances) "••••" else "${if (isIn) "+" else "-"}${amt.formattedDollars()}",
                    style = RegentType.Mono,
                    color = amountColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendUsdcSheet(
    initialRecipient: String = "",
    initialAmount: String = "",
    initialMemo: String = "",
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    isSubmitting: Boolean,
    onOpenScanner: () -> Unit,
    onOpenOnrampForShortfall: (BaseUSDC) -> Unit,
    onSend: (recipient: EvmAddress, amount: BaseUSDC, memo: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var recipientInput by remember(initialRecipient) { mutableStateOf(initialRecipient) }
    var amountInput by remember(initialAmount) { mutableStateOf(initialAmount) }
    var memoInput by remember(initialMemo) { mutableStateOf(initialMemo) }

    val parsedRecipient = EvmAddress.parse(recipientInput)
    val parsedAmount = BaseUSDC.parse(amountInput)
    val fundingPlan = remember(parsedAmount, smartAccountUsdc, connectedVaults) {
        if (parsedAmount == null || !parsedAmount.isPositive) null
        else RegentFundingWaterfallPolicy.evaluate(
            required = parsedAmount,
            smartAccountBalance = smartAccountUsdc,
            connectedVaults = connectedVaults.mapNotNull { w ->
                EvmAddress.parse(w.address)?.let { addr ->
                    RegentFundingWaterfallPolicy.VaultCandidate(
                        id = w.address,
                        label = w.label,
                        address = addr,
                        baseUsdcBalance = w.usdc,
                        source = w.source,
                    )
                }
            },
        )
    }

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RegentSectionEyebrow(text = "Send Base USDC", accent = chapter.key)
            Text(
                text = "Available: ${smartAccountUsdc.formattedWithTicker()}",
                style = RegentType.Caption,
            )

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

            OutlinedTextField(
                value = amountInput,
                onValueChange = { amountInput = it },
                label = { Text("Amount (USDC)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("5.00", "10.00", "25.00").forEach { preset ->
                    RegentStatusPill(
                        label = "$$preset",
                        color = chapter.key,
                        onClick = { amountInput = preset },
                    )
                }
                if (smartAccountUsdc.isPositive) {
                    RegentStatusPill(
                        label = "Max",
                        color = RegentColors.Success,
                        onClick = { amountInput = smartAccountUsdc.formattedDollars(includeSymbol = false) },
                    )
                }
            }

            OutlinedTextField(
                value = memoInput,
                onValueChange = { memoInput = it },
                label = { Text("Memo (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )

            when (val plan = fundingPlan) {
                is RegentFundingWaterfallPolicy.FundingPlan.TransferFromVault -> {
                    RegentCard(containerColor = RegentColors.Warning.copy(alpha = 0.12f), borderColor = RegentColors.Warning.copy(alpha = 0.35f)) {
                        Text(
                            text = "Shortfall of ${plan.shortfall.formattedDollars()} on smart account. Top up from connected vault '${plan.recommendedVault.label}' (${plan.recommendedVault.baseUsdcBalance.formattedDollars()}) or add funds.",
                            style = RegentType.Caption,
                            color = RegentColors.Warning,
                        )
                    }
                }
                is RegentFundingWaterfallPolicy.FundingPlan.FundViaOnramp -> {
                    RegentCard(containerColor = RegentColors.Warning.copy(alpha = 0.12f), borderColor = RegentColors.Warning.copy(alpha = 0.35f)) {
                        Text(
                            text = "You need ${plan.shortfall.formattedDollars()} more Base USDC.",
                            style = RegentType.Caption,
                            color = RegentColors.Warning,
                        )
                        Spacer(Modifier.height(8.dp))
                        RegentPrimaryButton(
                            text = "Add ${plan.suggestedTopUpAmount.formattedDollars()} via Coinbase",
                            onClick = {
                                onDismiss()
                                onOpenOnrampForShortfall(plan.suggestedTopUpAmount)
                            },
                            accentColor = chapter.key,
                            contentColor = RegentColors.OnAccent,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                else -> Unit
            }

            val canSubmit = parsedRecipient != null &&
                parsedAmount != null &&
                parsedAmount.isPositive &&
                fundingPlan is RegentFundingWaterfallPolicy.FundingPlan.Ready

            RegentSlideToSignControl(
                label = if (parsedAmount != null) "Slide to send ${parsedAmount.formattedDollars()}" else "Enter address & amount",
                enabled = canSubmit,
                isLoading = isSubmitting,
                onCommit = {
                    if (parsedRecipient != null && parsedAmount != null) {
                        onSend(parsedRecipient, parsedAmount, memoInput.trim())
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveUsdcSheet(
    smartAccountAddress: String,
    onShareAddress: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val eip681Payload = "ethereum:${BaseChain.USDC_CONTRACT}@${BaseChain.CHAIN_ID}/transfer?address=$smartAccountAddress"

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
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RegentSectionEyebrow(text = "Receive Base USDC", accent = chapter.key)
            QrCodeImage(payload = eip681Payload, size = 216.dp)
            Text(
                text = smartAccountAddress,
                style = RegentType.Mono,
                color = RegentColors.Prose,
            )
            Text(
                text = "Send only USDC on Base Mainnet (Chain ID 8453) to this smart account address.",
                style = RegentType.Caption,
                color = RegentColors.Warning,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                RegentPrimaryButton(
                    text = "Copy Address",
                    icon = Icons.Rounded.ContentCopy,
                    onClick = { clipboard.setText(AnnotatedString(smartAccountAddress)) },
                    accentColor = chapter.key,
                    contentColor = RegentColors.OnAccent,
                    modifier = Modifier.weight(1f),
                )
                RegentSecondaryButton(
                    text = "Share",
                    icon = Icons.Rounded.Share,
                    onClick = { onShareAddress(smartAccountAddress) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectedVaultsSheet(
    smartAccountAddress: String?,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    cloakWallets: CloakWalletsSummaryResponse?,
    hideBalances: Boolean,
    onRefreshCloakWallets: () -> Unit,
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
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp),
        ) {
            item {
                RegentSectionEyebrow(text = "Connected Vaults & Wallets", accent = chapter.key)
            }
            item {
                RegentCard(containerColor = RegentColors.Bg, borderColor = chapter.key.copy(alpha = 0.4f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Primary Smart Account", style = RegentType.SemiBold)
                            Text(EvmAddress.parse(smartAccountAddress)?.shortened ?: "Not set", style = RegentType.Mono, color = RegentColors.TextMuted)
                        }
                        Text(
                            if (hideBalances) "••••" else smartAccountUsdc.formattedDollars(),
                            style = RegentType.SemiBold,
                            color = chapter.key,
                        )
                    }
                }
            }
            items(connectedVaults, key = { it.address }) { vault ->
                RegentCard(containerColor = RegentColors.Bg) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(vault.label, style = RegentType.SemiBold)
                            Text(EvmAddress.parse(vault.address)?.shortened ?: vault.address, style = RegentType.Mono, color = RegentColors.TextMuted)
                        }
                        Text(
                            if (hideBalances) "••••" else vault.usdc.formattedDollars(),
                            style = RegentType.SemiBold,
                        )
                    }
                }
            }
            if (cloakWallets != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = RegentColors.Success, modifier = Modifier.size(16.dp))
                            Text("Cloak Desktop (${cloakWallets.deviceName})", style = RegentType.SectionHeader, color = RegentColors.Success)
                        }
                        TextButton(onClick = onRefreshCloakWallets) {
                            Text("Sync", color = chapter.key)
                        }
                    }
                }
                items(cloakWallets.wallets, key = { it.id }) { cw ->
                    RegentCard(containerColor = RegentColors.Bg) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(cw.label, style = RegentType.SemiBold)
                                Text(EvmAddress.parse(cw.address)?.shortened ?: cw.address, style = RegentType.Mono, color = RegentColors.TextMuted)
                            }
                            Text(if (hideBalances) "••••" else cw.usdc.formattedDollars(), style = RegentType.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RampSheet(
    direction: String, // "onramp" | "offramp"
    initialAmountDollars: String = "25.00",
    options: List<RampOption>,
    recentSessions: List<RampSession>,
    isSubmitting: Boolean,
    onStartHostedCheckout: (amount: BaseUSDC, paymentMethod: String) -> Unit,
    onOpenCoinbaseApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val isOnramp = direction == "onramp"
    var amountText by remember(initialAmountDollars) { mutableStateOf(initialAmountDollars) }
    val filteredOptions = remember(options, direction) {
        val matching = options.filter { it.direction.equals(direction, ignoreCase = true) && it.enabled }
        if (matching.isNotEmpty()) matching else defaultAndroidRampOptions(direction)
    }
    var selectedMethod by remember(filteredOptions) { mutableStateOf(filteredOptions.first().paymentMethod) }
    val parsedAmount = BaseUSDC.parse(amountText)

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RegentSectionEyebrow(
                text = if (isOnramp) "Add Base USDC" else "Cash Out Base USDC",
                accent = chapter.key,
            )
            Text(
                text = if (isOnramp) "Hosted Coinbase checkout via Chrome Custom Tabs" else "Sell Base USDC directly to bank or debit card",
                style = RegentType.Body,
                color = RegentColors.TextMuted,
            )

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount (USD / USDC)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("10.00", "25.00", "50.00", "100.00").forEach { preset ->
                    RegentStatusPill(label = "$$preset", color = chapter.key, onClick = { amountText = preset })
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredOptions.forEach { opt ->
                    val chosen = opt.paymentMethod == selectedMethod
                    RegentCard(
                        containerColor = if (chosen) chapter.keyTintFill else RegentColors.Bg,
                        borderColor = if (chosen) chapter.key.copy(alpha = 0.55f) else RegentColors.Border,
                        contentPadding = PaddingValues(12.dp),
                        onClick = { selectedMethod = opt.paymentMethod },
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(opt.displayName, style = RegentType.SemiBold)
                                Text("${opt.etaSummary} · ${opt.feeSummary}", style = RegentType.Caption)
                            }
                            if (chosen) RegentStatusPill("Selected", color = chapter.key)
                        }
                    }
                }
            }

            RegentPrimaryButton(
                text = if (isOnramp) "Continue to Hosted Checkout" else "Start Cash Out",
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                loading = isSubmitting,
                enabled = parsedAmount != null && parsedAmount.isPositive,
                onClick = {
                    if (parsedAmount != null) onStartHostedCheckout(parsedAmount, selectedMethod)
                },
                accentColor = chapter.key,
                contentColor = RegentColors.OnAccent,
                modifier = Modifier.fillMaxWidth(),
            )

            RegentSecondaryButton(
                text = "Open Coinbase Android App",
                icon = Icons.Rounded.QrCode2,
                onClick = onOpenCoinbaseApp,
                modifier = Modifier.fillMaxWidth(),
            )

            if (recentSessions.isNotEmpty()) {
                val latest = recentSessions.first()
                Text(
                    text = "Latest ${latest.direction}: ${latest.amount.formattedDollars()} · ${latest.status}",
                    style = RegentType.Caption,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VeniceX402TopUpSheet(
    currentBalance: VeniceX402Balance?,
    smartAccountUsdc: BaseUSDC,
    isSubmitting: Boolean,
    onTopUp: (BaseUSDC) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var amountText by remember { mutableStateOf("5.00") }
    val parsed = BaseUSDC.parse(amountText)
    val canPay = parsed != null && parsed.isPositive && smartAccountUsdc >= parsed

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RegentSectionEyebrow(text = "Venice Private x402 Top-Up", accent = RegentColors.Success)
            Text(text = "Fund zero-retention TEE inference with Base USDC", style = RegentType.Title)
            RegentCard(containerColor = RegentColors.Bg) {
                RegentMetricRow("Venice x402 Balance", currentBalance?.balance?.formattedDollars() ?: "$0.00", mono = true)
                RegentMetricRow("Smart Account USDC", smartAccountUsdc.formattedDollars(), mono = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("2.00", "5.00", "10.00", "25.00").forEach { preset ->
                    RegentStatusPill(label = "$$preset", color = RegentColors.Success, onClick = { amountText = preset })
                }
            }
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Top-up amount (USDC)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )
            RegentSlideToSignControl(
                label = if (canPay) "Slide to fund ${parsed.formattedDollars()}" else "Insufficient smart account USDC",
                enabled = canPay,
                isLoading = isSubmitting,
                onCommit = { if (parsed != null) onTopUp(parsed) },
            )
        }
    }
}

@Composable
fun UnifiedActivityScreen(
    items: List<ActivityRecord>,
    hideBalances: Boolean,
    onExportCsv: () -> Unit,
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var selectedFilter by remember { mutableStateOf("all") }
    val filters = listOf("all" to "All", "payment" to "Payments", "onramp" to "Ramps", "agent" to "Agents", "venice_topup" to "Venice")
    val filtered = remember(items, selectedFilter) {
        if (selectedFilter == "all") items
        else items.filter { it.kind.equals(selectedFilter, ignoreCase = true) || (selectedFilter == "onramp" && it.kind.contains("ramp", true)) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = RegentColors.Chrome)
                }
                Text(text = "Unified Activity", style = RegentType.Title)
            }
            TextButton(onClick = onExportCsv) {
                Text("Export CSV", color = chapter.key)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            filters.forEach { (key, label) ->
                RegentStatusPill(
                    label = label,
                    color = if (selectedFilter == key) chapter.key else RegentColors.TextMuted,
                    onClick = { selectedFilter = key },
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (filtered.isEmpty()) {
                item {
                    RegentEmptyState(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        title = "No matching records",
                        message = "Switch filters or refresh your Base account.",
                    )
                }
            } else {
                items(filtered, key = { it.id }) { record ->
                    ActivityRowCard(item = record, hideBalances = hideBalances)
                }
            }
        }
    }
}

private fun defaultAndroidRampOptions(direction: String): List<RampOption> =
    if (direction == "onramp") {
        listOf(
            RampOption("gpay", "onramp", "coinbase", "Google Pay (Instant)", "google_pay", feeSummary = "No gas fee on Base", etaSummary = "Instant"),
            RampOption("debit", "onramp", "coinbase", "Debit Card", "debit_card", feeSummary = "Standard card fee", etaSummary = "Instant"),
            RampOption("coinbase_bal", "onramp", "coinbase", "Coinbase Balance", "coinbase_balance", feeSummary = "Zero fee", etaSummary = "Instant"),
            RampOption("ach", "onramp", "coinbase", "Bank Transfer (ACH)", "ach", feeSummary = "Lowest fee", etaSummary = "1–3 business days"),
        )
    } else {
        listOf(
            RampOption("debit_out", "offramp", "coinbase", "Instant Debit Card Payout", "debit_card", feeSummary = "Instant cash out", etaSummary = "Minutes"),
            RampOption("ach_out", "offramp", "coinbase", "Bank Account (ACH)", "ach", feeSummary = "Zero / low fee", etaSummary = "1–2 business days"),
        )
    }
