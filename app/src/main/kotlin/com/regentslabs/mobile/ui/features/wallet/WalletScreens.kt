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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakRefillTarget
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.UnifiedActivityItem
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.ui.components.QrCodeImage
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentSettlementBurst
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
    veniceBalance: VeniceAccountBalance?,
    recentActivity: List<UnifiedActivityItem>,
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
    onOpenBaseScanUrl: (String) -> Unit,
    onDismissExpressFunding: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val totalConnected = connectedVaults.fold(BaseUSDC.ZERO) { acc, w -> acc + w.usdc } +
        (cloakWallets?.totalSpendableUsdc ?: BaseUSDC.ZERO)

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Box(contentAlignment = Alignment.Center) {
                RegentCard(borderColor = chapter.key.copy(alpha = 0.28f), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = EvmAddress.parse(smartAccountAddress)?.shortened ?: "Provisioning Base account",
                            style = RegentType.Mono,
                            color = RegentColors.TextMuted,
                        )
                        RegentStatusPill(label = "BASE 8453", color = chapter.key)
                    }

                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WalletQuickAction("Send", Icons.AutoMirrored.Rounded.CallMade, chapter.key, onOpenSend, Modifier.weight(1f))
                        WalletQuickAction("Receive", Icons.AutoMirrored.Rounded.CallReceived, chapter.key, onOpenReceive, Modifier.weight(1f))
                        WalletQuickAction("Add", Icons.Rounded.Add, chapter.key, onOpenOnramp, Modifier.weight(1f))
                        WalletQuickAction("Cash Out", Icons.Rounded.Download, chapter.key, onOpenOfframp, Modifier.weight(1f))
                    }
                }
                RegentSettlementBurst(triggerKey = settlementBurstKey)
            }
        }

        if (showExpressFundingBanner && smartAccountUsdc.isZero) {
            item {
                RegentCard(containerColor = chapter.glowRest.copy(alpha = 0.72f), borderColor = chapter.key.copy(alpha = 0.45f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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
                        RegentSecondaryButton(text = "Scan QR", icon = Icons.Rounded.QrCodeScanner, onClick = onOpenScanner)
                    }
                }
            }
        }

        item {
            RegentCard(onClick = onOpenConnectedVaults, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp).clip(CircleShape).background(chapter.keyTintFill),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null, tint = chapter.key, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text(text = "Connected Vaults", style = RegentType.SemiBold, maxLines = 1)
                            Text(
                                text = "${connectedVaults.size} vault(s)" +
                                    if (cloakWallets?.signatureVerified == true) " · Cloak HMAC" else "",
                                style = RegentType.Caption,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = if (hideBalances) "••••" else totalConnected.formattedDollars(),
                        style = RegentType.NumeralLarge,
                        color = chapter.key,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        item {
            RegentCard(onClick = onOpenVeniceTopUp, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp).clip(CircleShape).background(RegentColors.Success.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, tint = RegentColors.Success, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text(text = "Venice x402 Credits", style = RegentType.SemiBold, maxLines = 1)
                            Text(text = "EIP-3009 Base USDC top-up for private AI", style = RegentType.Caption, maxLines = 2)
                        }
                    }
                    RegentStatusPill(
                        label = if (hideBalances) "••••" else (veniceBalance?.usdUsdc?.formattedDollars() ?: "Top Up"),
                        color = RegentColors.Success,
                    )
                }
            }
        }

        item {
            RegentSectionEyebrow(
                text = "Recent Activity",
                accent = chapter.key,
                trailing = {
                    TextButton(onClick = onOpenFullActivity) { Text("View all", color = chapter.key) }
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
                ActivityRowCard(item = item, hideBalances = hideBalances, onOpenBaseScanUrl = onOpenBaseScanUrl)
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
    item: UnifiedActivityItem,
    hideBalances: Boolean,
    onOpenBaseScanUrl: (String) -> Unit,
) {
    val amountColor = if (item.isInbound) RegentColors.Success else RegentColors.Chrome
    val baseScan = item.verifiedBaseScanUrl
    RegentCard(
        contentPadding = PaddingValues(14.dp),
        onClick = baseScan?.let { url -> { onOpenBaseScanUrl(url) } },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = item.title, style = RegentType.SemiBold)
                item.subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(text = it, style = RegentType.Caption)
                }
                Text(
                    text = "${item.kind.replace('_', ' ').uppercase()} · ${item.status}" +
                        if (baseScan != null) " · BaseScan ↗" else "",
                    style = RegentType.Caption,
                    color = RegentColors.TextSubtle,
                )
            }
            Text(
                text = if (hideBalances) "••••" else item.formattedSignedAmount,
                style = RegentType.Mono,
                color = amountColor,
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
            Text(text = smartAccountAddress, style = RegentType.Mono, color = RegentColors.Prose)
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
    cloakControlStatus: CloakRemoteControlStatus? = null,
    hideBalances: Boolean,
    onRefreshCloakWallets: () -> Unit,
    onToggleCloakAppsPaused: (Boolean) -> Unit = {},
    onRefillCloakTarget: (CloakRefillTarget) -> Unit,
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
            item { RegentSectionEyebrow(text = "Connected Vaults & Cloak 5-Rail Summary", accent = chapter.key) }
            item {
                RegentCard(containerColor = RegentColors.Bg, borderColor = chapter.key.copy(alpha = 0.4f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Primary Smart Account", style = RegentType.SemiBold)
                            Text(EvmAddress.parse(smartAccountAddress)?.shortened ?: "Not set", style = RegentType.Mono, color = RegentColors.TextMuted)
                        }
                        Text(if (hideBalances) "••••" else smartAccountUsdc.formattedDollars(), style = RegentType.SemiBold, color = chapter.key)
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
                        Text(if (hideBalances) "••••" else vault.usdc.formattedDollars(), style = RegentType.SemiBold)
                    }
                }
            }

            if (cloakControlStatus != null) {
                item {
                    val serving = cloakControlStatus.earn.providers.firstOrNull { it.isServing }
                    val statusText = when {
                        serving != null -> "${if (cloakControlStatus.appsPaused) "Apps Paused" else "CloakDoor On"} · ${serving.name} Serving"
                        cloakControlStatus.appsPaused -> "CloakDoor Paused"
                        else -> "CloakDoor Running"
                    }
                    RegentCard(
                        containerColor = RegentColors.Bg,
                        borderColor = (if (cloakControlStatus.appsPaused) RegentColors.Warning else RegentColors.Success).copy(alpha = 0.35f),
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${cloakControlStatus.deviceName} · ${cloakControlStatus.resolvedPlatform.shortLabel}",
                                    style = RegentType.SemiBold,
                                )
                                Text(
                                    text = statusText,
                                    style = RegentType.Caption,
                                    color = if (cloakControlStatus.appsPaused) RegentColors.Warning else RegentColors.Success,
                                )
                            }
                            RegentStatusPill(
                                label = if (cloakControlStatus.appsPaused) "Start Apps" else "Stop Apps",
                                color = if (cloakControlStatus.appsPaused) RegentColors.Success else RegentColors.Warning,
                                onClick = { onToggleCloakAppsPaused(!cloakControlStatus.appsPaused) },
                            )
                        }
                    }
                }
            }

            if (cloakWallets != null) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = RegentColors.Success, modifier = Modifier.size(16.dp))
                            Text("Cloak (${cloakWallets.deviceName})", style = RegentType.SectionHeader, color = RegentColors.Success)
                        }
                        TextButton(onClick = onRefreshCloakWallets) { Text("Sync", color = chapter.key) }
                    }
                }
                cloakWallets.surplus?.let { rail ->
                    item {
                        CloakRailCard("Surplus (${rail.network})", rail.status, rail.depositAddress, if (hideBalances) "••••" else rail.totalUsdc.formattedDollars())
                    }
                }
                cloakWallets.venice?.let { rail ->
                    item {
                        CloakRailCard("Venice (${rail.network})", rail.status, rail.depositAddress, if (hideBalances) "••••" else rail.totalUsdc.formattedDollars())
                    }
                }
                cloakWallets.boundless?.let { rail ->
                    item {
                        CloakRailCard("Boundless (${rail.network} ${rail.asset})", rail.status, rail.depositAddress, if (hideBalances) "••••" else rail.totalUsdc.formattedDollars())
                    }
                }
                cloakWallets.arc?.let { rail ->
                    item {
                        CloakRailCard(
                            "Arc Bridge (${rail.pendingCCTPBurns} pending CCTP)",
                            rail.status,
                            rail.depositAddress,
                            if (hideBalances) "••••" else rail.totalUsdc.formattedDollars(),
                        )
                    }
                }
                cloakWallets.shielded?.let { rail ->
                    item {
                        CloakRailCard(
                            "Shielded (${rail.network} · Tor ${rail.torPosture})",
                            rail.status,
                            "${rail.noteCount} shielded note(s)",
                            if (hideBalances) "••••" else (rail.shieldedBalanceText ?: "Private"),
                        )
                    }
                }
                cloakWallets.primaryBaseRefillTarget?.let { target ->
                    item {
                        RegentPrimaryButton(
                            text = "Refill ${target.title} via Base USDC",
                            onClick = { onDismiss(); onRefillCloakTarget(target) },
                            accentColor = chapter.key,
                            contentColor = RegentColors.OnAccent,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloakRailCard(title: String, status: String, subtitle: String?, amount: String) {
    RegentCard(containerColor = RegentColors.Bg, contentPadding = PaddingValues(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = RegentType.SemiBold)
                Text(
                    text = subtitle?.let { EvmAddress.parse(it)?.shortened ?: it } ?: status,
                    style = RegentType.Mono,
                    color = RegentColors.TextMuted,
                )
            }
            Text(amount, style = RegentType.SemiBold, color = RegentColors.Success)
        }
    }
}

@Composable
fun UnifiedActivityScreen(
    items: List<UnifiedActivityItem>,
    hideBalances: Boolean,
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onOpenBaseScanUrl: (String) -> Unit,
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var selectedFilter by remember { mutableStateOf("all") }
    val filters = listOf("all" to "All", "onramp" to "Deposits", "offramp" to "Cash Outs", "payment_request" to "Agents", "refill" to "Refills")
    val filtered = remember(items, selectedFilter) {
        if (selectedFilter == "all") items
        else items.filter { it.kind.equals(selectedFilter, ignoreCase = true) }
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
            Row {
                TextButton(onClick = onExportCsv) { Text("CSV", color = chapter.key) }
                TextButton(onClick = onExportJson) { Text("JSON", color = RegentColors.TextMuted) }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    ActivityRowCard(item = record, hideBalances = hideBalances, onOpenBaseScanUrl = onOpenBaseScanUrl)
                }
            }
        }
    }
}
