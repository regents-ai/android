package com.regentslabs.mobile.ui.features.agents

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakScreenshotFolder
import com.regentslabs.mobile.core.model.CloakScreenshotSearchSession
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.OfflineWalletSnapshot
import com.regentslabs.mobile.core.model.PairingCodeIssued
import com.regentslabs.mobile.core.model.PairingCodeStatus
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.WritingModelOrder
import com.regentslabs.mobile.data.hardware.NetworkMonitor
import com.regentslabs.mobile.ui.components.QrCodeImage
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentCardSlice
import com.regentslabs.mobile.ui.components.RegentDivider
import com.regentslabs.mobile.ui.components.RegentDividerTone
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentHairlineList
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.components.YukonMatrixGrid
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.components.YukonRadarRing
import com.regentslabs.mobile.ui.components.normalizeDisplayName
import com.regentslabs.mobile.ui.components.pluralize
import com.regentslabs.mobile.ui.theme.YukonTileTone
import com.regentslabs.mobile.ui.features.help.RegentHelpButton
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val MAX_AGENT_NAME_LENGTH = 64

/**
 * Exact 1:1 visual port of Regents iOS 3.0 `AgentsTabView.swift` (Coral chapter `#EB7D81`):
 * Unboxed sections separated by crisp Coral eyebrows & 1dp Coral hairlines:
 * `Techtree -> Tweet Writer`, `Cloak Desktop -> Find screenshots`, and ranked `Base wallets` rows.
 */
@Composable
fun AgentsTabScreen(
    isSignedIn: Boolean,
    agents: List<AgentRecord>,
    globalSpendPolicy: RegentSpendPolicy,
    agentPolicies: Map<String, RegentSpendPolicy>,
    pairedCloak: CloakPairedDevice?,
    writingOrdersCount: Int,
    hideBalances: Boolean,
    networkStatus: NetworkMonitor.Status = NetworkMonitor.Status(),
    walletSnapshotCachedAtMs: Long? = null,
    onOpenSignIn: () -> Unit,
    onOpenPairAgent: () -> Unit,
    onOpenScanner: () -> Unit,
    onSendUsdcToAgent: (AgentRecord) -> Unit,
    onOpenSpendPolicy: (AgentRecord?) -> Unit,
    onRenameAgent: (AgentRecord, String) -> Unit = { _, _ -> },
    onToggleAgentPause: (AgentRecord) -> Unit,
    onDeleteAgent: (AgentRecord) -> Unit,
    onOpenScreenshotSearch: () -> Unit,
    onOpenWritingTraining: () -> Unit,
    onOpenCloakOrTrio: () -> Unit = {},
) {
    val chapter = LocalRegentChapter.current
    var agentToRename by remember { mutableStateOf<AgentRecord?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    agentToRename?.let { target ->
        AlertDialog(
            onDismissRequest = { agentToRename = null },
            containerColor = RegentColors.Surface,
            titleContentColor = RegentColors.Chrome,
            textContentColor = RegentColors.Prose,
            title = { Text("Rename Agent", style = RegentType.Title) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it.take(MAX_AGENT_NAME_LENGTH) },
                    label = { Text("Agent name") },
                    supportingText = {
                        Text(
                            text = "${renameDraft.length}/$MAX_AGENT_NAME_LENGTH",
                            style = RegentType.MonoSmall,
                            color = RegentColors.TextMuted,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(RegentDimens.CardRadius),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameDraft.trim().isNotEmpty(),
                    onClick = {
                        val trimmed = renameDraft.trim()
                        agentToRename = null
                        onRenameAgent(target, trimmed)
                    },
                ) { Text("Save", color = chapter.key) }
            },
            dismissButton = {
                TextButton(onClick = { agentToRename = null }) { Text("Cancel", color = RegentColors.TextMuted) }
            },
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.Top,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (networkStatus.posture.isLowBandwidth) {
            item {
                val label = when (networkStatus.posture) {
                    NetworkPosture.OFFLINE -> {
                        val age = walletSnapshotCachedAtMs?.let { OfflineWalletSnapshot(cachedAtEpochMs = it).freshnessLabel() }
                        if (age != null) "Offline · Saved $age" else "Offline · Showing saved agents"
                    }
                    else -> "Low bandwidth · Compact sync"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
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
        // 1. Top 2-Column Yukon Mineral Bento Row (Cerulean Cloak Desktop + Midnight Steel Find Screenshots)
        item {
            val confirmedCloak = pairedCloak?.takeIf { it.confirmed }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                YukonMineralCard(
                    tone = YukonTileTone.CERULEAN_OCEAN,
                    contentPadding = PaddingValues(16.dp),
                    onClick = onOpenCloakOrTrio,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = confirmedCloak?.activeTransport ?: "cloak · mesh",
                            style = RegentType.MonoSmall,
                            color = RegentColors.MineralInkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        YukonRadarRing(size = 24.dp)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = normalizeDisplayName(confirmedCloak?.deviceName ?: "Cloak Desktop"),
                        style = RegentType.DisplayItem,
                        color = RegentColors.MineralInkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (confirmedCloak != null) "Connected companion" else "Pair Mac, Win or Linux",
                        style = RegentType.Caption,
                        color = RegentColors.MineralInkSecondary,
                        maxLines = 2,
                    )
                }

                YukonMineralCard(
                    tone = YukonTileTone.MIDNIGHT_STEEL,
                    contentPadding = PaddingValues(16.dp),
                    onClick = onOpenScreenshotSearch,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "local · index",
                            style = RegentType.MonoSmall,
                            color = RegentColors.MineralInkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        YukonMatrixGrid(activeCount = 5, size = 24.dp)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "Find Screenshots",
                        style = RegentType.DisplayItem,
                        color = RegentColors.MineralInkPrimary,
                        maxLines = 2,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Search desktop captures",
                        style = RegentType.Caption,
                        color = RegentColors.MineralInkSecondary,
                        maxLines = 2,
                    )
                }
            }
        }

        // 2. Burnt Terracotta Paired Agents Summary + Crisp White Agent Rows Card
        if (!isSignedIn) {
            item {
                Spacer(Modifier.height(18.dp))
                RegentEmptyState(
                    title = "Agent wallets",
                    message = "Sign in to pair a Regent agent, track its Base balance, and receive its payment requests.",
                    actionLabel = "Sign In",
                    onAction = onOpenSignIn,
                )
            }
        } else if (agents.isEmpty()) {
            item {
                Spacer(Modifier.height(18.dp))
                RegentEmptyState(
                    title = "Pair your first agent",
                    message = "Connect an agent with a one-time SIWA code. You can also watch a Base address from the Add menu.",
                    actionLabel = "Pair an Agent",
                    onAction = onOpenPairAgent,
                )
            }
        } else {
            val agentsTotalUsdc = agents.fold(BaseUSDC.ZERO) { acc, a -> acc.saturatingPlus(a.balanceUsdc ?: BaseUSDC.ZERO) }
            item(key = "agents_summary_card") {
                val totalLabel = if (hideBalances) "•••• USDC" else "${agentsTotalUsdc.formattedDollars()} USDC"
                val fontScale = LocalDensity.current.fontScale
                YukonMineralCard(
                    tone = YukonTileTone.BURNT_TERRACOTTA,
                    contentPadding = PaddingValues(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp),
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
                                text = "SIWA · Base agent wallets",
                                style = RegentType.Eyebrow,
                                color = RegentColors.MineralInkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val fittedSp = (maxWidth.value / (totalLabel.length.coerceAtLeast(8) * 0.62f)) / fontScale
                                val effectiveSp = fittedSp.coerceIn(15f, RegentType.NumeralSection.fontSize.value).sp
                                Text(
                                    text = totalLabel,
                                    style = RegentType.NumeralSection.copy(
                                        fontSize = effectiveSp,
                                        lineHeight = effectiveSp * 1.15f,
                                    ),
                                    color = RegentColors.MineralInkPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        YukonMatrixGrid(activeCount = agents.size.coerceIn(1, 9), size = 28.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "${pluralize(agents.size, "paired agent")} · Default guardrail ${globalSpendPolicy.dailyAutoApproveLimit.formattedDollars()}/day",
                        style = RegentType.MonoSmall,
                        color = RegentColors.MineralInkSecondary,
                    )
                }
            }

            // Virtualized LazyColumn rows inside Yukon card slices (handles 1,000+ agents smoothly at 60fps)
            itemsIndexed(
                items = agents,
                key = { _, agent -> "agent_row_${agent.id}" },
            ) { idx, agent ->
                val policy = agentPolicies[agent.id] ?: globalSpendPolicy
                RegentCardSlice(
                    isFirst = idx == 0,
                    isLast = idx == agents.lastIndex,
                    modifier = Modifier.padding(top = if (idx == 0) 12.dp else 0.dp),
                ) {
                    AgentRankedHairlineRow(
                        agent = agent,
                        rank = idx + 1,
                        policy = policy,
                        hideBalances = hideBalances,
                        onSendUsdc = { onSendUsdcToAgent(agent) },
                        onSpendGuardrails = { onOpenSpendPolicy(agent) },
                        onRename = { renameDraft = normalizeDisplayName(agent.name).take(MAX_AGENT_NAME_LENGTH); agentToRename = agent },
                        onTogglePause = { onToggleAgentPause(agent) },
                        onRemove = { onDeleteAgent(agent) },
                    )
                }
            }
        }

        // 3. Muted Frosted Stone Card for Techtree Tweet Writer · Coming Soon
        item {
            Spacer(Modifier.height(18.dp))
            TweetWriterComingSoonRow()
        }
    }
}

@Composable
private fun TweetWriterComingSoonRow() {
    RegentCard(
        containerColor = RegentColors.Track.copy(alpha = 0.72f),
        borderColor = RegentColors.CardBorder,
        contentPadding = PaddingValues(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(0.84f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.EditNote,
                    contentDescription = null,
                    tint = RegentColors.TextMuted,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Techtree · Tweet Writer",
                    style = RegentType.SemiBold.copy(fontSize = 15.sp),
                    color = RegentColors.TextMuted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Coming Soon",
                    style = RegentType.MonoSmall.copy(fontSize = 10.sp),
                    color = RegentColors.TextMuted,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(RegentColors.Surface)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Text(
                text = "Trains a personal writing model on Techtree from your best posts, then downloads to Inkling & Cloak so your local AI drafts tweets and replies in your exact voice — privately on-device. Payments aren’t live yet.",
                style = RegentType.Body14.copy(fontSize = 13.sp),
                color = RegentColors.TextMuted,
            )
        }
    }
}

@Composable
private fun AgentsLinkRow(
    title: String,
    icon: ImageVector,
    badge: String? = null,
    badgePositive: Boolean = false,
    onClick: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = chapter.key,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = title,
                style = RegentType.Body,
                color = chapter.key,
                modifier = Modifier.weight(1f),
            )
            if (badge != null) {
                Text(
                    text = badge,
                    style = RegentType.MonoSmall.copy(fontSize = 11.sp),
                    color = if (badgePositive) RegentColors.Success else RegentColors.TextMuted,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (badgePositive) RegentColors.Success.copy(alpha = RegentColors.TintFillAlpha)
                            else RegentColors.Track,
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = RegentColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        RegentDivider(tone = RegentDividerTone.RULE)
    }
}

/**
 * Exact 1:1 port of iOS `AgentRowView` (`AgentsTabView.swift`):
 * `01` Coral-muted rank | Coral Display agent name + Mint `Paired` + mono address + guardrail caption | Coral Numeral balance + `USDC` + `⋯` menu.
 */
@Composable
private fun AgentRankedHairlineRow(
    agent: AgentRecord,
    rank: Int,
    policy: RegentSpendPolicy,
    hideBalances: Boolean,
    onSendUsdc: () -> Unit,
    onSpendGuardrails: () -> Unit,
    onRename: () -> Unit = {},
    onTogglePause: () -> Unit,
    onRemove: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var menuExpanded by remember { mutableStateOf(false) }
    val isPaused = policy.isPaused || agent.status.equals("paused", ignoreCase = true)
    val displayName = remember(agent.name) { normalizeDisplayName(agent.name).ifBlank { "Unnamed agent" } }
    val isLargeFont = LocalDensity.current.fontScale >= 1.4f
    val balanceDisplay = when {
        hideBalances -> "••••"
        agent.balanceUsdc != null -> "${agent.balanceUsdc!!.formattedDollars()} USDC"
        else -> "— USDC"
    }
    val addressDisplay = remember(agent.walletAddress) {
        if (agent.walletAddress.isBlank()) null
        else EvmAddress.parse(agent.walletAddress)?.shortened ?: agent.walletAddress
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSpendGuardrails)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Tier 1: Rank + full-width agent name + anchored ⋯ menu (never squeezed or clipped)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = String.format(Locale.US, "%02d", rank),
                style = RegentType.EyebrowSmall.copy(fontSize = 14.sp),
                color = chapter.keyMuted,
                modifier = Modifier.padding(top = 3.dp),
            )
            Text(
                text = displayName,
                style = RegentType.DisplayItem,
                color = chapter.key,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "Actions for $displayName",
                        tint = RegentColors.Chrome,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(RegentColors.Surface),
                ) {
                    DropdownMenuItem(
                        text = { Text("Send Base USDC", style = RegentType.Body14, color = RegentColors.Chrome) },
                        leadingIcon = { Icon(Icons.Rounded.NorthEast, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onSendUsdc() },
                    )
                    DropdownMenuItem(
                        text = { Text("Spend Guardrails", style = RegentType.Body14, color = RegentColors.Chrome) },
                        leadingIcon = { Icon(Icons.Rounded.Speed, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onSpendGuardrails() },
                    )
                    DropdownMenuItem(
                        text = { Text("Rename Agent", style = RegentType.Body14, color = RegentColors.Chrome) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (isPaused) "Resume Agent" else "Pause Agent", style = RegentType.Body14, color = RegentColors.Chrome) },
                        leadingIcon = { Icon(if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onTogglePause() },
                    )
                    if (agent.walletAddress.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text("Copy Base Address", style = RegentType.Body14, color = RegentColors.Chrome) },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, tint = RegentColors.Chrome, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; clipboard.setText(AnnotatedString(agent.walletAddress)) },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Remove Agent", style = RegentType.Body14, color = RegentColors.Error) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = RegentColors.Error, modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onRemove() },
                    )
                }
            }
        }

        // Tier 2: Untruncated balance + status/address/guardrail (stacks cleanly at 200% font scale)
        if (isLargeFont) {
            Text(
                text = balanceDisplay,
                style = RegentType.NumeralRow,
                color = chapter.key,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = agent.effectiveTrustLabel,
                style = RegentType.Medium.copy(fontSize = 13.sp),
                color = if (agent.isPaired) RegentColors.Success else RegentColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (addressDisplay != null) {
                Text(
                    text = addressDisplay,
                    style = RegentType.MonoSmall.copy(fontSize = 12.sp),
                    color = RegentColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = if (isPaused) {
                    "Guardrail · Paused"
                } else {
                    "Guardrail · ${policy.dailyAutoApproveLimit.formattedDollars()}/day"
                },
                style = RegentType.MonoSmall,
                color = if (isPaused) RegentColors.Warning else RegentColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = agent.effectiveTrustLabel,
                        style = RegentType.Medium.copy(fontSize = 13.sp),
                        color = if (agent.isPaired) RegentColors.Success else RegentColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (addressDisplay != null) {
                        Text(
                            text = addressDisplay,
                            style = RegentType.MonoSmall.copy(fontSize = 12.sp),
                            color = RegentColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = balanceDisplay,
                    style = RegentType.NumeralRow,
                    color = chapter.key,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = if (isPaused) {
                    "Guardrail · Paused"
                } else {
                    "Guardrail · ${policy.dailyAutoApproveLimit.formattedDollars()}/day"
                },
                style = RegentType.MonoSmall,
                color = if (isPaused) RegentColors.Warning else RegentColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairAgentSheet(
    initialCode: String = "",
    generatedCode: PairingCodeIssued?,
    pairingStatus: PairingCodeStatus? = null,
    isBusy: Boolean,
    onConfirmCode: (String) -> Unit,
    onGenerateCode: (name: String, kind: AgentKind) -> Unit,
    onDiscardCode: () -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var codeInput by remember(initialCode) { mutableStateOf(initialCode) }
    var nameInput by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf(AgentKind.MUSE) }
    var copiedCode by remember(generatedCode?.code) { mutableStateOf(false) }

    val handleDismiss: () -> Unit = {
        if (generatedCode != null) onDiscardCode()
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = handleDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RegentSheetToolbar(
                title = "Pair Agent",
                dismissLabel = "Cancel",
                dismissEnabled = !isBusy,
                onDismiss = handleDismiss,
                onOpenHelp = onOpenHelp,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                RegentSectionEyebrow(text = "Pair Agent", accent = chapter.key)
                Text(text = "Connect an agent with a one-time SIWA code", style = RegentType.Display, color = chapter.key)

                if (generatedCode != null) {
                    RegentCard {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QrCodeImage(payload = "regentsmobile://pair-agent?code=${generatedCode.code}", size = 168.dp)
                            Text(text = generatedCode.code, style = RegentType.Display, color = chapter.key)
                            Text(
                                text = "Share this code with ${generatedCode.name.ifBlank { "your agent" }}.",
                                style = RegentType.Caption,
                                color = RegentColors.TextMuted,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RegentSecondaryButton(
                                    text = if (copiedCode) "Copied!" else "Copy Code",
                                    icon = Icons.Rounded.ContentCopy,
                                    onClick = {
                                        clipboard.setText(AnnotatedString(generatedCode.code))
                                        copiedCode = true
                                    },
                                )
                                TextButton(onClick = { onOpenUrl("https://siwa.regents.sh/skill.md") }) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("SIWA Key Setup", style = RegentType.Caption, color = chapter.key)
                                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = chapter.key, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }

                    RegentCard {
                        RegentSectionEyebrow(text = "Verification", accent = chapter.key)
                        Spacer(Modifier.height(8.dp))
                        when {
                            pairingStatus?.isReadyToConfirm == true -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.CheckCircle, null, tint = RegentColors.Success, modifier = Modifier.size(18.dp))
                                        Text("Agent signature verified", style = RegentType.SemiBold, color = RegentColors.Success)
                                    }
                                    pairingStatus.walletAddress?.let { w ->
                                        Text("Wallet: $w", style = RegentType.MonoSmall, color = RegentColors.TextMuted)
                                    }
                                    RegentPrimaryButton(
                                        text = "Confirm Pairing",
                                        loading = isBusy,
                                        onClick = { onConfirmCode(generatedCode.code) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            pairingStatus?.isExpired == true -> {
                                Text(
                                    text = "This pairing code expired. Close and generate a new code.",
                                    style = RegentType.Body14,
                                    color = RegentColors.Error,
                                )
                            }
                            else -> {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = chapter.key)
                                    Text("Waiting for the agent to sign…", style = RegentType.Body14, color = RegentColors.TextMuted)
                                }
                                Spacer(Modifier.height(10.dp))
                                RegentSecondaryButton(
                                    text = "Confirm Manually",
                                    enabled = !isBusy,
                                    onClick = { onConfirmCode(generatedCode.code) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.uppercase() },
                        label = { Text("Enter 8-char code (e.g. ABCD-EFGH)") },
                        singleLine = true,
                        shape = RoundedCornerShape(RegentDimens.CardRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val normalizedTypedCode = com.regentslabs.mobile.core.qr.RegentUniversalQR.normalizeAgentCode(codeInput)
                    RegentPrimaryButton(
                        text = "Confirm Agent Code",
                        loading = isBusy,
                        enabled = normalizedTypedCode != null,
                        onClick = { if (normalizedTypedCode != null) onConfirmCode(normalizedTypedCode) },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    RegentCard {
                        RegentSectionEyebrow(text = "Or generate a pairing code", accent = chapter.key)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it.take(MAX_AGENT_NAME_LENGTH) },
                            label = { Text("Agent name (e.g. Muse Alpha)") },
                            singleLine = true,
                            shape = RoundedCornerShape(RegentDimens.CardRadius),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AgentKind.entries.forEach { kind ->
                                RegentStatusPill(
                                    label = kind.displayName,
                                    color = if (selectedKind == kind) chapter.key else RegentColors.TextMuted,
                                    onClick = { selectedKind = kind },
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        RegentSecondaryButton(
                            text = "Generate 10-Minute Pairing Code",
                            enabled = !isBusy,
                            onClick = { onGenerateCode(nameInput.trim(), selectedKind) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddAgentAddressSheet(
    isBusy: Boolean,
    onAddAgent: (name: String, kind: AgentKind, address: EvmAddress) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var nameInput by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf(AgentKind.OTHER) }
    var addressInput by remember { mutableStateOf("") }
    val parsedAddress = remember(addressInput) { EvmAddress.parse(addressInput) }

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
                title = "Add Base Address",
                dismissLabel = "Cancel",
                dismissEnabled = !isBusy,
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
                    .padding(top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RegentSectionEyebrow(text = "Address-Only Agent", accent = chapter.key)
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(MAX_AGENT_NAME_LENGTH) },
                    label = { Text("Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(RegentDimens.CardRadius),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AgentKind.entries.forEach { kind ->
                        RegentStatusPill(
                            label = kind.displayName,
                            color = if (selectedKind == kind) chapter.key else RegentColors.TextMuted,
                            onClick = { selectedKind = kind },
                        )
                    }
                }
                OutlinedTextField(
                    value = addressInput,
                    onValueChange = { addressInput = it.trim() },
                    label = { Text("0x… Base Wallet Address") },
                    singleLine = true,
                    shape = RoundedCornerShape(RegentDimens.CardRadius),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (addressInput.isNotBlank() && parsedAddress == null) {
                    Text("Enter a valid 42-character 0x Base address.", style = RegentType.Caption, color = RegentColors.Warning)
                }
                RegentPrimaryButton(
                    text = "Add Agent",
                    loading = isBusy,
                    enabled = !isBusy && nameInput.trim().isNotEmpty() && parsedAddress != null,
                    onClick = {
                        if (parsedAddress != null) {
                            onAddAgent(nameInput.trim(), selectedKind, parsedAddress)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentSpendPolicySheet(
    agent: AgentRecord?,
    currentPolicy: RegentSpendPolicy,
    isSaving: Boolean,
    onSave: (RegentSpendPolicy) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var isPaused by remember(currentPolicy) { mutableStateOf(currentPolicy.isPaused) }
    var dailyText by remember(currentPolicy) { mutableStateOf(currentPolicy.dailyAutoApproveLimit.formattedDollars(includeSymbol = false)) }
    var biometricText by remember(currentPolicy) { mutableStateOf(currentPolicy.biometricThreshold.formattedDollars(includeSymbol = false)) }

    val parsedDaily = BaseUSDC.parse(dailyText) ?: BaseUSDC.ZERO
    val parsedBio = BaseUSDC.parse(biometricText) ?: BaseUSDC.ZERO
    val previewPolicy = currentPolicy.copy(
        subjectId = agent?.id ?: currentPolicy.subjectId,
        subjectName = agent?.name ?: currentPolicy.subjectName,
        isPaused = isPaused,
        dailyAutoApproveLimitMicroUsdc = parsedDaily.microUnits,
        biometricThresholdMicroUsdc = parsedBio.microUnits,
    )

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
                title = "Spend Guardrails",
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
                    .padding(top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RegentSectionEyebrow(
                text = agent?.let { "Guardrails · ${it.name}" } ?: "Global Spend Guardrails",
                accent = chapter.key,
            )
            Text(text = previewPolicy.humanRuleSummary, style = RegentType.Body14, color = chapter.keyMuted)

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RegentSpendPolicy.allPresets.forEach { preset ->
                    RegentStatusPill(
                        label = preset.title,
                        color = chapter.key,
                        onClick = {
                            isPaused = false
                            dailyText = preset.dailyLimit.formattedDollars(includeSymbol = false)
                            biometricText = preset.biometricThreshold.formattedDollars(includeSymbol = false)
                        },
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pause all spending", style = RegentType.SemiBold)
                    Text("Fail-closed: immediately denies every payment request.", style = RegentType.Caption)
                }
                Switch(
                    checked = isPaused,
                    onCheckedChange = { isPaused = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = RegentColors.Error, checkedThumbColor = RegentColors.Chrome),
                )
            }

            OutlinedTextField(
                value = dailyText,
                onValueChange = { dailyText = it },
                label = { Text("Daily auto-approve limit (USDC)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.CardRadius),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = biometricText,
                onValueChange = { biometricText = it },
                label = { Text("Require biometrics above (USDC)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.CardRadius),
                modifier = Modifier.fillMaxWidth(),
            )

            RegentPrimaryButton(
                text = "Save Guardrails",
                loading = isSaving,
                enabled = BaseUSDC.parse(dailyText) != null && BaseUSDC.parse(biometricText) != null,
                onClick = { onSave(previewPolicy) },
                modifier = Modifier.fillMaxWidth(),
            )
            }
        }
    }
}

@Composable
fun ScreenshotSearchScreen(
    pairedDevice: CloakPairedDevice?,
    folders: List<CloakScreenshotFolder>,
    session: CloakScreenshotSearchSession?,
    previewBytesByResultId: Map<String, ByteArray>,
    isSearching: Boolean,
    onRefreshFolders: () -> Unit,
    onSearch: (query: String, folderId: String?) -> Unit,
    onLoadPreview: (searchId: String, resultId: String) -> Unit,
    onClearSearch: (searchId: String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var query by remember { mutableStateOf("") }
    var selectedFolderId by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = RegentColors.Chrome) }
                RegentHelpButton(onClick = onOpenHelp)
                Text("Find screenshots", style = RegentType.NavTitle, modifier = Modifier.padding(start = 4.dp))
            }
            if (pairedDevice != null) {
                TextButton(onClick = onRefreshFolders) { Text("Folders", color = chapter.key) }
            }
        }

        if (pairedDevice == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                RegentEmptyState(
                    title = "No paired Cloak Desktop",
                    message = "Pair Cloak Desktop from the Chat Cloak Deck to privately search desktop screenshots over LAN or Tailscale.",
                )
            }
            return
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search desktop screenshots…", style = RegentType.Caption) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = chapter.key) },
                    singleLine = true,
                    shape = RoundedCornerShape(RegentDimens.CardRadius),
                    modifier = Modifier.weight(1f),
                )
                RegentPrimaryButton(
                    text = "Find",
                    loading = isSearching,
                    enabled = query.isNotBlank(),
                    onClick = { onSearch(query.trim(), selectedFolderId) },
                )
            }

            if (folders.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RegentStatusPill("All folders", color = if (selectedFolderId == null) chapter.key else RegentColors.TextMuted, onClick = { selectedFolderId = null })
                    folders.take(4).forEach { folder ->
                        RegentStatusPill(
                            label = "${folder.label} (${folder.itemCount})",
                            color = if (selectedFolderId == folder.id) chapter.key else RegentColors.TextMuted,
                            onClick = { selectedFolderId = folder.id },
                        )
                    }
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (session != null) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            RegentSectionEyebrow("${session.results.size} result(s)", accent = chapter.key, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onClearSearch(session.id) }) { Text("Clear session", color = RegentColors.TextMuted) }
                        }
                    }
                    items(session.results, key = { it.id }) { res ->
                        val bytes = previewBytesByResultId[res.id]
                        val bitmap by produceState<ImageBitmap?>(initialValue = null, bytes) {
                            value = if (bytes == null) {
                                null
                            } else {
                                withContext(Dispatchers.Default) {
                                    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
                                }
                            }
                        }
                        RegentCard(modifier = Modifier.fillMaxWidth()) {
                            Text(text = res.caption.ifBlank { res.folderLabel }, style = RegentType.SemiBold)
                            res.capturedAt?.let { Text(text = it, style = RegentType.Caption) }
                            Spacer(Modifier.height(8.dp))
                            val decoded = bitmap
                            if (decoded != null) {
                                Image(
                                    bitmap = decoded,
                                    contentDescription = res.caption,
                                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(10.dp)),
                                )
                            } else {
                                RegentSecondaryButton(
                                    text = "Load Private Preview",
                                    onClick = { onLoadPreview(session.id, res.id) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WritingModelTrainingScreen(
    orders: List<WritingModelOrder>,
    siteHost: String,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onCreateDraftOrder: () -> Unit,
    onOpenOrderUrl: (String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = RegentColors.Chrome) }
                RegentHelpButton(onClick = onOpenHelp)
                Text("Tweet Writer", style = RegentType.NavTitle, modifier = Modifier.padding(start = 4.dp))
            }
            TextButton(onClick = onRefresh) { Text("Refresh", color = chapter.key) }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                RegentCard {
                    RegentSectionEyebrow("Techtree writing model", accent = chapter.key)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Start a tweet-writer-v5 writing adapter order on $siteHost. Upload samples and complete checkout on your verified Techtree page.",
                        style = RegentType.Body14,
                        color = RegentColors.TextMuted,
                    )
                    Spacer(Modifier.height(14.dp))
                    RegentPrimaryButton(
                        text = "Start Writing Model Draft",
                        loading = isBusy,
                        onClick = onCreateDraftOrder,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item { RegentSectionEyebrow("Your Techtree orders (${orders.size})", accent = chapter.key) }

            if (orders.isEmpty()) {
                item {
                    RegentEmptyState(
                        title = "No writing model orders",
                        message = "Draft and active Techtree writing orders appear here across all training stages.",
                    )
                }
            } else {
                items(orders, key = { it.id }) { order ->
                    val verifiedUrl = order.verifiedWebsiteUrl(siteHost)
                    RegentCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(order.handle ?: (order.product ?: "Writing Model"), style = RegentType.SemiBold)
                            RegentStatusPill(order.stageLabel, color = chapter.key)
                        }
                        Spacer(Modifier.height(6.dp))
                        RegentMetricRow("Order ID", order.id.take(14), mono = true)
                        order.quote?.let { q ->
                            RegentMetricRow("Quote", "${q.formattedUsd} ${q.currency}", mono = true)
                        }
                        if (verifiedUrl != null) {
                            Spacer(Modifier.height(10.dp))
                            RegentSecondaryButton(
                                text = "Open Verified Techtree Page",
                                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                onClick = { onOpenOrderUrl(verifiedUrl) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
