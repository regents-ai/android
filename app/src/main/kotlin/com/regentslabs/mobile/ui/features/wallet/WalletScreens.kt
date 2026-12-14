package com.regentslabs.mobile.ui.features.wallet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakRefillTarget
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.OfflineWalletSnapshot
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.UnifiedActivityItem
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.ui.components.QrCodeImage
import com.regentslabs.mobile.ui.components.RegentActionDisc
import com.regentslabs.mobile.ui.components.RegentBalanceGlow
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentCopyLabel
import com.regentslabs.mobile.ui.components.RegentDivider
import com.regentslabs.mobile.ui.components.RegentDividerTone
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentFactRow
import com.regentslabs.mobile.ui.components.RegentHairlineList
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentSettlementBurst
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.components.YukonSteppedFrontierCurve
import com.regentslabs.mobile.ui.components.formatCount
import com.regentslabs.mobile.ui.components.normalizeDisplayName
import com.regentslabs.mobile.ui.components.pluralize
import com.regentslabs.mobile.ui.theme.YukonTileTone
import com.regentslabs.mobile.ui.features.help.RegentHelpButton
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.delay

/**
 * Exact 1:1 visual port of Regents iOS 3.0 `WalletTabView.swift` + `ConnectedVaultsDrawer.swift`:
 * - Signed out: centered unboxed `RegentEmptyState` opening `SignInSheet`.
 * - Signed in: unboxed centered giant Lime balance hero over `RegentBalanceGlow`, 4 circular Track action discs,
 *   inline collapsible `ConnectedVaultsDrawer`, hairline Wallet Facts, `Unified Activity & Exports` link card,
 *   unboxed `Venice credit`, and unboxed hairline `Wallet Activity`.
 */
@Composable
fun WalletTabScreen(
    isSignedIn: Boolean,
    account: RegentsAccountSummary = RegentsAccountSummary(),
    smartAccountAddress: String?,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    agents: List<AgentRecord>,
    pairedCloak: CloakPairedDevice?,
    cloakWallets: CloakWalletsSummaryResponse?,
    cloakControlStatus: CloakRemoteControlStatus?,
    cloakApprovals: List<CloakPendingApproval>,
    veniceBalance: VeniceAccountBalance?,
    recentActivity: List<UnifiedActivityItem>,
    hideBalances: Boolean,
    showExpressFundingBanner: Boolean,
    isRefreshing: Boolean,
    settlementBurstKey: Any?,
    networkStatus: NetworkMonitor.Status = NetworkMonitor.Status(),
    walletSnapshotCachedAtMs: Long? = null,
    onOpenSignIn: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSend: () -> Unit,
    onOpenReceive: () -> Unit,
    onOpenOnramp: () -> Unit,
    onOpenOfframp: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenConnectedVaults: () -> Unit,
    onOpenVeniceTopUp: () -> Unit,
    onOpenFullActivity: () -> Unit,
    onOpenCloakHandoff: () -> Unit,
    onOpenGuardian: () -> Unit,
    onToggleCloakAppsPaused: (Boolean) -> Unit,
    onRefillCloakTarget: (CloakRefillTarget) -> Unit,
    onSelectCloakApproval: (CloakPendingApproval) -> Unit,
    onOpenBaseScanUrl: (String) -> Unit,
    onDismissExpressFunding: () -> Unit,
) {
    val chapter = LocalRegentChapter.current

    if (!isSignedIn) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            RegentEmptyState(
                title = "Your Base wallet",
                message = "Sign in to fund your smart account, send USDC, and review requests from your agents.",
                actionLabel = "Sign In",
                onAction = onOpenSignIn,
            )
        }
        return
    }

    val agentsUsdc = agents.fold(BaseUSDC.ZERO) { acc, a -> acc.saturatingPlus(a.balanceUsdc ?: BaseUSDC.ZERO) }
    val totalWithAgents = smartAccountUsdc.saturatingPlus(agentsUsdc)
    val balanceDigits = if (hideBalances) "••••" else smartAccountUsdc.formattedDollars(includeSymbol = false)
    val fontScale = LocalDensity.current.fontScale
    val isLargeFont = fontScale >= 1.4f

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // 1. Forest Pine Yukon Mineral Hero Card (Base Smart Account)
        item {
            Box(modifier = Modifier.fillMaxWidth()) {
                YukonMineralCard(
                    tone = YukonTileTone.FOREST_PINE,
                    contentPadding = PaddingValues(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val heroStatusLabel = if (networkStatus.posture.isLowBandwidth) {
                        when (networkStatus.posture) {
                            NetworkPosture.OFFLINE -> {
                                val age = walletSnapshotCachedAtMs?.let { ts ->
                                    OfflineWalletSnapshot(cachedAtEpochMs = ts).freshnessLabel()
                                }
                                if (age != null) "Offline · $age" else "Offline cache"
                            }
                            else -> "Compact sync"
                        }
                    } else {
                        "base.org · Base USDC"
                    }

                    if (isLargeFont) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Base Smart Account",
                                style = RegentType.Eyebrow,
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = heroStatusLabel,
                                style = RegentType.MonoSmall,
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Base Smart Account",
                                style = RegentType.Eyebrow,
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = heroStatusLabel,
                                style = RegentType.MonoSmall,
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    YukonSteppedFrontierCurve(
                        points = listOf(0.32f, 0.32f, 0.48f, 0.48f, 0.64f, 0.72f, 0.86f, 0.86f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                    )

                    Spacer(Modifier.height(12.dp))

                    val heroDisplayText = if (hideBalances) "••••" else "$$balanceDigits"
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val effectiveUnitSp = (RegentType.NumeralUnit.fontSize.value / fontScale.coerceAtLeast(1f))
                            .coerceIn(11f, RegentType.NumeralUnit.fontSize.value).sp
                        val unitReserveDp = (56f * (effectiveUnitSp.value * fontScale / 16f)).coerceAtLeast(52f)
                        val availForDigitsDp = (maxWidth.value - unitReserveDp - 12f).coerceAtLeast(100f)
                        val fittedSp = (availForDigitsDp / (heroDisplayText.length.coerceAtLeast(5) * 0.72f)) / fontScale
                        val effectiveHeroSp = fittedSp.coerceIn(12f, RegentType.NumeralWalletHero.fontSize.value).sp
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                text = heroDisplayText,
                                style = RegentType.NumeralWalletHero.copy(
                                    fontSize = effectiveHeroSp,
                                    lineHeight = effectiveHeroSp * 1.08f,
                                ),
                                color = RegentColors.MineralInkPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .alignByBaseline(),
                            )
                            Text(
                                text = "USDC",
                                style = RegentType.NumeralUnit.copy(fontSize = effectiveUnitSp),
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.alignByBaseline(),
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    val parsedHeroAddr = EvmAddress.parse(smartAccountAddress)
                    val addrLabel = parsedHeroAddr?.shortened ?: "Base Mainnet"
                    val totalHeroLabel = if (agentsUsdc.isPositive) {
                        if (hideBalances) "Total ••••" else "Total ${totalWithAgents.formattedDollars()}"
                    } else {
                        null
                    }
                    if (isLargeFont) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = addrLabel,
                                style = RegentType.MonoSmall,
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                            )
                            if (totalHeroLabel != null) {
                                Text(
                                    text = totalHeroLabel,
                                    style = RegentType.MonoSmall,
                                    color = RegentColors.MineralInkSecondary,
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = addrLabel,
                                style = RegentType.MonoSmall,
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (totalHeroLabel != null) {
                                Text(
                                    text = totalHeroLabel,
                                    style = RegentType.MonoSmall,
                                    color = RegentColors.MineralInkSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
                RegentSettlementBurst(triggerKey = settlementBurstKey)
            }
        }

        // 2. Crisp White 4-Button Action Bar (Add money, Cash out, Send, Receive)
        item {
            RegentCard(
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WalletDiscAction("Add money", Icons.Rounded.Add, onOpenOnramp, Modifier.weight(1f))
                    WalletDiscAction("Cash out", Icons.Rounded.SouthWest, onOpenOfframp, Modifier.weight(1f))
                    WalletDiscAction("Send", Icons.Rounded.NorthEast, onOpenSend, Modifier.weight(1f))
                    WalletDiscAction("Receive", Icons.Rounded.QrCode2, onOpenReceive, Modifier.weight(1f))
                }
            }
        }

        // 3. Inline Collapsible ConnectedVaultsDrawer Card
        item {
            ConnectedVaultsDrawerCard(
                account = account,
                connectedVaults = connectedVaults,
                pairedCloak = pairedCloak,
                cloakWallets = cloakWallets,
                cloakControlStatus = cloakControlStatus,
                cloakApprovals = cloakApprovals,
                agents = agents,
                veniceBalance = veniceBalance,
                hideBalances = hideBalances,
                onRefreshCloak = onRefresh,
                onToggleCloakAppsPaused = onToggleCloakAppsPaused,
                onRefillTarget = onRefillCloakTarget,
                onOpenCloakHandoff = onOpenCloakHandoff,
                onOpenGuardian = onOpenGuardian,
                onOpenVeniceTopUp = onOpenVeniceTopUp,
                onSelectApproval = onSelectCloakApproval,
            )
        }

        // 4. Crisp White Wallet Facts Card (Network, Address, Cross-Surface Privy Wallet, Total with Agents)
        item {
            val parsedAddr = EvmAddress.parse(smartAccountAddress)
            val crossSurfacePrimary = account.primarySmartAccount
                ?.let { EvmAddress.parse(it) }
                ?.takeIf { parsedAddr == null || !it.equalsIgnoreCase(parsedAddr) }
            RegentCard(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                RegentFactRow(label = "Network", value = "Base Mainnet")
                if (parsedAddr != null) {
                    RegentDivider(tone = RegentDividerTone.BORDER)
                    RegentFactRow(label = if (crossSurfacePrimary != null) "Android Signer" else "Address") {
                        RegentCopyLabel(
                            valueToCopy = parsedAddr.value,
                            displayLabel = parsedAddr.shortened,
                        )
                    }
                }
                if (crossSurfacePrimary != null) {
                    RegentDivider(tone = RegentDividerTone.BORDER)
                    RegentFactRow(label = "iOS Smart Account") {
                        RegentCopyLabel(
                            valueToCopy = crossSurfacePrimary.value,
                            displayLabel = crossSurfacePrimary.shortened,
                        )
                    }
                }
                if (agentsUsdc.isPositive) {
                    RegentDivider(tone = RegentDividerTone.BORDER)
                    RegentFactRow(
                        label = "Total (with Agents)",
                        value = if (hideBalances) "••••" else "${totalWithAgents.formattedDollars()} USDC",
                        mono = true,
                    )
                }
            }
        }

        // 5. Crisp White Wallet Activity Card
        item {
            RegentCard(
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RegentSectionEyebrow(text = "Wallet Activity", accent = chapter.key)
                    if (recentActivity.isEmpty()) {
                        Text(
                            text = "Your Coinbase purchases and cash outs appear here.",
                            style = RegentType.Body14,
                            color = RegentColors.TextMuted,
                        )
                    } else {
                        RegentHairlineList(items = recentActivity.take(5), tone = RegentDividerTone.BORDER) { _, item ->
                            WalletActivityHairlineRow(
                                item = item,
                                hideBalances = hideBalances,
                                onOpenBaseScanUrl = onOpenBaseScanUrl,
                            )
                        }
                    }
                }
            }
        }

        // 6. Single Compact Unified Activity & Exports Card Link
        item {
            RegentCard(
                contentPadding = PaddingValues(14.dp),
                onClick = onOpenFullActivity,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        contentDescription = null,
                        tint = chapter.key,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Unified Activity & Exports",
                            style = RegentType.SemiBold.copy(fontSize = 15.sp),
                            color = RegentColors.Chrome,
                        )
                        Text(
                            text = "Coinbase deposits, agent approvals & refills · CSV / JSON",
                            style = RegentType.Caption,
                            color = RegentColors.TextMuted,
                            maxLines = 2,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = RegentColors.TextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // 7. Slate Cobalt Yukon Mineral Card for Venice Credit (Private Cloud)
        item {
            YukonMineralCard(
                tone = YukonTileTone.SLATE_COBALT,
                contentPadding = PaddingValues(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Venice credit",
                        style = RegentType.Eyebrow,
                        color = RegentColors.MineralInkSecondary,
                    )
                    Text(
                        text = "x402 · private cloud",
                        style = RegentType.MonoSmall,
                        color = RegentColors.MineralInkSecondary,
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (veniceBalance?.usd != null) {
                    Text(
                        text = if (hideBalances) "••••" else veniceBalance.usdUsdc.formattedDollars(),
                        style = RegentType.NumeralSection,
                        color = RegentColors.MineralInkPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    text = "Pay for private cloud inference with Base USDC using x402.",
                    style = RegentType.Body14,
                    color = RegentColors.MineralInkSecondary,
                )
                Spacer(Modifier.height(14.dp))
                RegentPrimaryButton(
                    text = "Top Up Credit",
                    onClick = onOpenVeniceTopUp,
                    accentColor = Color.White,
                    contentColor = Color(0xFF0E4166),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun WalletDiscAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RegentActionDisc(
            icon = icon,
            contentDescription = label,
            diameter = 48.dp,
            iconSize = 20.dp,
        )
        Text(
            text = label,
            style = RegentType.Medium.copy(fontSize = 13.sp),
            color = RegentColors.Chrome,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConnectedVaultsDrawerCard(
    account: RegentsAccountSummary = RegentsAccountSummary(),
    connectedVaults: List<WalletSummaryItem> = emptyList(),
    pairedCloak: CloakPairedDevice?,
    cloakWallets: CloakWalletsSummaryResponse?,
    cloakControlStatus: CloakRemoteControlStatus?,
    cloakApprovals: List<CloakPendingApproval>,
    agents: List<AgentRecord>,
    veniceBalance: VeniceAccountBalance?,
    hideBalances: Boolean,
    onRefreshCloak: () -> Unit,
    onToggleCloakAppsPaused: (Boolean) -> Unit,
    onRefillTarget: (CloakRefillTarget) -> Unit,
    onOpenCloakHandoff: () -> Unit,
    onOpenGuardian: () -> Unit,
    onOpenVeniceTopUp: () -> Unit,
    onSelectApproval: (CloakPendingApproval) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var expanded by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "vaultsChevron")

    val crossSurfaceWallets = remember(account, connectedVaults) {
        val fromPortfolio = connectedVaults
        val seen = fromPortfolio.map { it.address.lowercase() }.toMutableSet()
        account.activeSignerAddress?.lowercase()?.let { seen.add(it) }
        val extra = account.linkedWallets.filterNot { it.address.lowercase() in seen }.map { lw ->
            WalletSummaryItem(
                address = lw.address,
                label = lw.displayRoleLabel(account.activeSignerAddress),
                kind = lw.kind,
                usdcMicroUnits = 0L,
                isPrimary = lw.isPrimary,
                isConnectedVault = true,
                source = lw.surface ?: "privy",
            )
        }
        fromPortfolio + extra
    }

    val summarySubtitle = remember(crossSurfaceWallets, pairedCloak, cloakWallets, agents, veniceBalance, hideBalances) {
        val parts = mutableListOf<String>()
        if (crossSurfaceWallets.isNotEmpty()) {
            parts += if (crossSurfaceWallets.size == 1) "1 linked wallet" else "${crossSurfaceWallets.size} linked wallets"
        }
        if (cloakWallets != null) {
            val shortOs = pairedCloak?.resolvedPlatform?.shortLabel ?: "Desktop"
            parts += if (hideBalances) "$shortOs ••••" else "$shortOs ${cloakWallets.formattedTotalUSD}"
        } else if (pairedCloak?.confirmed == true) {
            parts += pairedCloak.deviceName
        }
        if (agents.isNotEmpty()) {
            parts += pluralize(agents.size, "agent")
        }
        veniceBalance?.usd?.let {
            parts += if (hideBalances) "Venice ••••" else "Venice ${veniceBalance.usdUsdc.formattedDollars()}"
        }
        if (parts.isEmpty()) "Privy Wallets, Cloak Desktop & Venice" else parts.joinToString(" · ")
    }

    RegentCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(chapter.keyTintFill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = chapter.key,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Connected vaults",
                        style = RegentType.SemiBold.copy(fontSize = 15.sp),
                        color = RegentColors.Chrome,
                    )
                    if (cloakApprovals.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(RegentColors.Warning)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "${cloakApprovals.size}",
                                style = RegentType.MonoSmall,
                                color = RegentColors.OnChrome,
                            )
                        }
                    }
                }
                Text(
                    text = summarySubtitle,
                    style = RegentType.MonoSmall.copy(fontSize = 12.sp),
                    color = RegentColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = RegentColors.TextMuted,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(chevronRotation),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                RegentDivider(tone = RegentDividerTone.BORDER)

                // Unified Privy Cross-Surface Wallets (iOS CDP Smart Account, Web Wallet, etc.)
                if (crossSurfaceWallets.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null, tint = chapter.key, modifier = Modifier.size(15.dp))
                            Text("Unified Privy Wallets", style = RegentType.EyebrowSmall, color = chapter.key)
                        }
                        crossSurfaceWallets.forEach { wallet ->
                            DrawerRailRow(
                                title = wallet.label,
                                subtitle = "${wallet.kind} · ${EvmAddress.parse(wallet.address)?.shortened ?: wallet.address}",
                                amount = if (hideBalances) "••••" else wallet.usdc.formattedDollars(),
                                healthy = true,
                            )
                        }
                    }
                    RegentDivider(tone = RegentDividerTone.BORDER)
                }

                // Cloak Desktop section
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Computer, contentDescription = null, tint = chapter.key, modifier = Modifier.size(15.dp))
                            Text(
                                text = normalizeDisplayName(pairedCloak?.deviceName ?: "Cloak Desktop"),
                                style = RegentType.EyebrowSmall,
                                color = chapter.key,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (pairedCloak?.confirmed == true) {
                            RegentStatusPill(
                                label = pairedCloak.activeTransport,
                                color = RegentColors.Success,
                                modifier = Modifier.widthIn(max = 132.dp),
                            )
                        }
                    }

                    if (pairedCloak?.confirmed != true) {
                        Text(
                            text = "Pair Cloak Desktop (macOS, Windows, or Linux) to monitor local wallets, control Cloak Incognito & idle earn, and refill over Base USDC.",
                            style = RegentType.Body14.copy(fontSize = 13.sp),
                            color = RegentColors.TextMuted,
                        )
                        RegentSecondaryButton(
                            text = "Pair Cloak Desktop",
                            onClick = onOpenCloakHandoff,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        cloakControlStatus?.let { ctrl ->
                            val serving = ctrl.earn.providers.firstOrNull { it.isServing }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = if (ctrl.appsPaused) Icons.Rounded.PauseCircle else Icons.Rounded.Shield,
                                        contentDescription = null,
                                        tint = if (ctrl.appsPaused) RegentColors.Warning else RegentColors.Success,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = when {
                                            serving != null -> "${if (ctrl.appsPaused) "Apps Paused" else "Cloak Incognito On"} · ${serving.name} Serving"
                                            ctrl.appsPaused -> "Cloak Incognito Paused"
                                            else -> "Cloak Incognito Running"
                                        },
                                        style = RegentType.MonoSmall,
                                        color = RegentColors.Chrome,
                                    )
                                }
                                RegentStatusPill(
                                    label = if (ctrl.appsPaused) "Start Apps" else "Stop Apps",
                                    color = if (ctrl.appsPaused) RegentColors.Success else RegentColors.Warning,
                                    onClick = { onToggleCloakAppsPaused(!ctrl.appsPaused) },
                                )
                            }
                        }

                        cloakApprovals.firstOrNull()?.let { approval ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(RegentDimens.CardRadius))
                                    .background(RegentColors.Warning.copy(alpha = RegentColors.TintFillAlpha))
                                    .clickable { onSelectApproval(approval) }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Approval waiting", style = RegentType.SemiBold.copy(fontSize = 13.sp), color = RegentColors.Warning)
                                    Text(
                                        text = normalizeDisplayName(approval.title),
                                        style = RegentType.Caption,
                                        color = RegentColors.Chrome,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = RegentColors.Warning, modifier = Modifier.size(16.dp))
                            }
                        }

                        if (cloakWallets != null) {
                            cloakWallets.surplus?.let {
                                DrawerRailRow("Surplus", "${it.network} · ${it.status}", if (hideBalances) "••••" else it.totalUsdc.formattedDollars(), true)
                            }
                            cloakWallets.venice?.let {
                                DrawerRailRow("Venice", "${it.network} · ${it.status}", if (hideBalances) "••••" else it.totalUsdc.formattedDollars(), true)
                            }
                            cloakWallets.boundless?.let {
                                DrawerRailRow("Boundless", "${it.network} · ${it.asset}", if (hideBalances) "••••" else it.totalUsdc.formattedDollars(), true)
                            }
                            cloakWallets.arc?.let {
                                DrawerRailRow(
                                    "Arc Bridge",
                                    if (it.pendingCCTPBurns > 0) "${formatCount(it.pendingCCTPBurns)} pending CCTP" else it.status,
                                    if (hideBalances) "••••" else it.totalUsdc.formattedDollars(),
                                    true,
                                )
                            }
                            cloakWallets.shielded?.let {
                                DrawerRailRow(
                                    "Shielded",
                                    "${it.network} · ${it.torPosture} · ${pluralize(it.noteCount, "note")}",
                                    if (hideBalances) "••••" else (it.shieldedBalanceText ?: it.status),
                                    it.isAvailable,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                cloakWallets.primaryBaseRefillTarget?.let { target ->
                                    RegentPrimaryButton(
                                        text = "Refill",
                                        onClick = { onRefillTarget(target) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                RegentSecondaryButton(
                                    text = "Vault Guardian",
                                    icon = Icons.Rounded.Lock,
                                    onClick = onOpenGuardian,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Tap to refresh local wallets from ${pairedCloak.deviceName}.",
                                    style = RegentType.Caption,
                                    color = RegentColors.TextMuted,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onRefreshCloak) {
                                    Text("Refresh", color = chapter.key)
                                }
                            }
                        }
                    }
                }

                if (agents.isNotEmpty()) {
                    RegentDivider(tone = RegentDividerTone.BORDER)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Memory, contentDescription = null, tint = chapter.key, modifier = Modifier.size(15.dp))
                            Text("Paired agents", style = RegentType.EyebrowSmall, color = chapter.key)
                        }
                        agents.take(3).forEach { agent ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = agent.name,
                                    style = RegentType.Medium.copy(fontSize = 14.sp),
                                    color = RegentColors.Chrome,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                agent.balanceUsdc?.let { bal ->
                                    Text(
                                        text = if (hideBalances) "••••" else bal.formattedDollars(),
                                        style = RegentType.Mono,
                                        color = RegentColors.Chrome,
                                    )
                                }
                            }
                        }
                    }
                }

                RegentDivider(tone = RegentDividerTone.BORDER)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Venice credit", style = RegentType.EyebrowSmall, color = chapter.key)
                        Text(
                            text = veniceBalance?.usd?.let {
                                if (hideBalances) "••••" else veniceBalance.usdUsdc.formattedDollars()
                            } ?: "Pay per token via x402",
                            style = RegentType.Mono,
                            color = RegentColors.Chrome,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(RegentColors.Track)
                            .clickable(onClick = onOpenVeniceTopUp)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        Text("Top Up", style = RegentType.SemiBold.copy(fontSize = 13.sp), color = RegentColors.Chrome)
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerRailRow(
    title: String,
    subtitle: String,
    amount: String,
    healthy: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (healthy) RegentColors.Success else RegentColors.TextMuted),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = RegentType.SemiBold.copy(fontSize = 14.sp), color = RegentColors.Chrome)
            Text(subtitle, style = RegentType.MonoSmall, color = RegentColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(amount, style = RegentType.Mono, color = RegentColors.Chrome)
    }
}

@Composable
private fun WalletActivityHairlineRow(
    item: UnifiedActivityItem,
    hideBalances: Boolean,
    onOpenBaseScanUrl: (String) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val baseScan = item.verifiedBaseScanUrl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (baseScan != null) it.clickable { onOpenBaseScanUrl(baseScan) } else it }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.title,
                style = RegentType.DisplaySub,
                color = chapter.key,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                item.status.replaceFirstChar { it.uppercase() }.takeIf { it.isNotBlank() },
                item.subtitle?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = RegentType.Body14.copy(fontSize = 13.sp),
                    color = RegentColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = if (hideBalances) "••••" else item.formattedSignedAmount,
            style = RegentType.NumeralRow,
            color = chapter.key,
            maxLines = 1,
        )
        if (baseScan != null) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = RegentColors.Chrome,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun ActivityRowCard(
    item: UnifiedActivityItem,
    hideBalances: Boolean,
    onOpenBaseScanUrl: (String) -> Unit,
) {
    WalletActivityHairlineRow(
        item = item,
        hideBalances = hideBalances,
        onOpenBaseScanUrl = onOpenBaseScanUrl,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveUsdcSheet(
    smartAccountAddress: String,
    onShareAddress: (String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var copyTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(copyTick) {
        if (copyTick > 0) {
            delay(1500L)
            copied = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RegentSheetToolbar(
                title = "Receive on Base",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(top = 8.dp, bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = "Send USDC or ETH on Base Mainnet only.",
                style = RegentType.Body,
                color = chapter.key,
                textAlign = TextAlign.Center,
            )
            QrCodeImage(payload = smartAccountAddress, size = 220.dp)
            Text(
                text = smartAccountAddress,
                style = RegentType.Mono,
                color = chapter.key,
                textAlign = TextAlign.Center,
            )
            RegentPrimaryButton(
                text = if (copied) "Copied!" else "Copy Base Address",
                icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                onClick = {
                    clipboard.setText(AnnotatedString(smartAccountAddress))
                    copied = true
                    copyTick += 1
                },
                modifier = Modifier.fillMaxWidth(),
            )
            RegentSecondaryButton(
                text = "Share Base Address",
                icon = Icons.Rounded.Share,
                onClick = { onShareAddress(smartAccountAddress) },
                modifier = Modifier.fillMaxWidth(),
            )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectedVaultsSheet(
    account: RegentsAccountSummary = RegentsAccountSummary(),
    smartAccountAddress: String?,
    smartAccountUsdc: BaseUSDC,
    connectedVaults: List<WalletSummaryItem>,
    cloakWallets: CloakWalletsSummaryResponse?,
    cloakControlStatus: CloakRemoteControlStatus? = null,
    hideBalances: Boolean,
    onRefreshCloakWallets: () -> Unit,
    onToggleCloakAppsPaused: (Boolean) -> Unit = {},
    onRefillCloakTarget: (CloakRefillTarget) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val allLinkedVaults = remember(account, connectedVaults, smartAccountAddress) {
        val seen = connectedVaults.map { it.address.lowercase() }.toMutableSet()
        smartAccountAddress?.lowercase()?.let { seen.add(it) }
        val extras = account.linkedWallets.filterNot { it.address.lowercase() in seen }.map { lw ->
            WalletSummaryItem(
                address = lw.address,
                label = lw.displayRoleLabel(account.activeSignerAddress ?: smartAccountAddress),
                kind = lw.kind,
                usdcMicroUnits = 0L,
                isPrimary = lw.isPrimary,
                isConnectedVault = true,
                source = lw.surface ?: "privy",
            )
        }
        connectedVaults + extras
    }
    val hasDistinctSmartAccount = account.primarySmartAccount != null &&
        smartAccountAddress != null &&
        !account.primarySmartAccount.equals(smartAccountAddress, ignoreCase = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RegentSheetToolbar(
                title = "Connected Vaults",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp),
            ) {
            item { RegentSectionEyebrow(text = "Unified Privy Wallets", accent = chapter.key) }
            item {
                RegentCard(borderColor = chapter.key.copy(alpha = 0.35f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (hasDistinctSmartAccount) "Android Embedded Wallet" else "Primary Smart Account",
                                    style = RegentType.SemiBold,
                                )
                                RegentStatusPill(label = "Active Signer", color = chapter.key)
                            }
                            Text(EvmAddress.parse(smartAccountAddress)?.shortened ?: "Not set", style = RegentType.MonoSmall, color = RegentColors.TextMuted)
                        }
                        Text(if (hideBalances) "••••" else smartAccountUsdc.formattedDollars(), style = RegentType.SemiBold, color = chapter.key)
                    }
                }
            }
            items(allLinkedVaults, key = { it.address.lowercase() }) { vault ->
                RegentCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vault.label, style = RegentType.SemiBold)
                            Text(
                                text = "${vault.kind} · ${EvmAddress.parse(vault.address)?.shortened ?: vault.address}",
                                style = RegentType.MonoSmall,
                                color = RegentColors.TextMuted,
                            )
                        }
                        Text(if (hideBalances) "••••" else vault.usdc.formattedDollars(), style = RegentType.SemiBold)
                    }
                }
            }

            if (cloakControlStatus != null) {
                item {
                    val serving = cloakControlStatus.earn.providers.firstOrNull { it.isServing }
                    val statusText = when {
                        serving != null -> "${if (cloakControlStatus.appsPaused) "Apps Paused" else "Cloak Incognito On"} · ${serving.name} Serving"
                        cloakControlStatus.appsPaused -> "Cloak Incognito Paused"
                        else -> "Cloak Incognito Running"
                    }
                    RegentCard(contentPadding = PaddingValues(12.dp)) {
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
                    item { DrawerRailRow("Surplus", "${rail.network} · ${rail.status}", if (hideBalances) "••••" else rail.totalUsdc.formattedDollars(), true) }
                }
                cloakWallets.venice?.let { rail ->
                    item { DrawerRailRow("Venice", "${rail.network} · ${rail.status}", if (hideBalances) "••••" else rail.totalUsdc.formattedDollars(), true) }
                }
                cloakWallets.boundless?.let { rail ->
                    item { DrawerRailRow("Boundless", "${rail.network} · ${rail.asset}", if (hideBalances) "••••" else rail.totalUsdc.formattedDollars(), true) }
                }
                cloakWallets.arc?.let { rail ->
                    item { DrawerRailRow("Arc Bridge", "${rail.pendingCCTPBurns} pending CCTP", if (hideBalances) "••••" else rail.totalUsdc.formattedDollars(), true) }
                }
                cloakWallets.shielded?.let { rail ->
                    item { DrawerRailRow("Shielded", "${rail.network} · Tor ${rail.torPosture}", if (hideBalances) "••••" else (rail.shieldedBalanceText ?: "Private"), rail.isAvailable) }
                }
                cloakWallets.primaryBaseRefillTarget?.let { target ->
                    item {
                        RegentPrimaryButton(
                            text = "Refill ${target.title} via Base USDC",
                            onClick = { onDismiss(); onRefillCloakTarget(target) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            }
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
    onOpenHelp: () -> Unit = {},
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
                RegentHelpButton(onClick = onOpenHelp)
                Text(text = "Unified Activity", style = RegentType.NavTitle, modifier = Modifier.padding(start = 4.dp))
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
            modifier = Modifier.fillMaxSize(),
        ) {
            if (filtered.isEmpty()) {
                item {
                    RegentEmptyState(
                        title = "No matching records",
                        message = "Switch filters or refresh your Base account.",
                    )
                }
            } else {
                itemsIndexed(filtered, key = { idx, item -> "${item.id}_$idx" }) { idx, item ->
                    if (idx > 0) RegentDivider(tone = RegentDividerTone.RULE)
                    ActivityRowCard(item = item, hideBalances = hideBalances, onOpenBaseScanUrl = onOpenBaseScanUrl)
                }
            }
        }
    }
}
