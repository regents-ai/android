package com.regentslabs.mobile.ui.features.agents

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakScreenshotFolder
import com.regentslabs.mobile.core.model.CloakScreenshotSearchSession
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.PairingCodeIssued
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.WritingModelOrder
import com.regentslabs.mobile.ui.components.QrCodeImage
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentEmptyState
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType

@Composable
fun AgentsTabScreen(
    agents: List<AgentRecord>,
    globalSpendPolicy: RegentSpendPolicy,
    agentPolicies: Map<String, RegentSpendPolicy>,
    pairedCloak: CloakPairedDevice?,
    writingOrdersCount: Int,
    hideBalances: Boolean,
    onOpenPairAgent: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenSpendPolicy: (AgentRecord?) -> Unit,
    onToggleAgentPause: (AgentRecord) -> Unit,
    onDeleteAgent: (AgentRecord) -> Unit,
    onOpenScreenshotSearch: () -> Unit,
    onOpenWritingTraining: () -> Unit,
) {
    val chapter = LocalRegentChapter.current

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            RegentCard(borderColor = chapter.key.copy(alpha = 0.28f)) {
                RegentSectionEyebrow(text = "Autonomous Agents · SIWA", accent = chapter.key)
                Spacer(Modifier.height(6.dp))
                Text(text = "${agents.size} Paired Agent${if (agents.size == 1) "" else "s"}", style = RegentType.Title)
                Spacer(Modifier.height(4.dp))
                Text(text = globalSpendPolicy.humanRuleSummary, style = RegentType.Caption)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    RegentPrimaryButton(
                        text = "Pair Agent",
                        icon = Icons.Rounded.Add,
                        onClick = onOpenPairAgent,
                        accentColor = chapter.key,
                        contentColor = RegentColors.OnAccent,
                        modifier = Modifier.weight(1f),
                    )
                    RegentSecondaryButton(
                        text = "Guardrails",
                        icon = Icons.Rounded.Security,
                        onClick = { onOpenSpendPolicy(null) },
                    )
                    IconButton(onClick = onOpenScanner) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Scan Agent QR", tint = chapter.key)
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                RegentCard(onClick = onOpenScreenshotSearch, contentPadding = PaddingValues(14.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.ImageSearch, contentDescription = null, tint = chapter.key, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Screenshot Search", style = RegentType.SemiBold)
                    Text(text = pairedCloak?.deviceName ?: "Pair Cloak Desktop", style = RegentType.Caption)
                }

                RegentCard(onClick = onOpenWritingTraining, contentPadding = PaddingValues(14.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.EditNote, contentDescription = null, tint = chapter.key, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Writing Models", style = RegentType.SemiBold)
                    Text(
                        text = if (writingOrdersCount > 0) "$writingOrdersCount Techtree order(s)" else "Train personal style",
                        style = RegentType.Caption,
                    )
                }
            }
        }

        item { RegentSectionEyebrow(text = "Paired Agents", accent = chapter.key) }

        if (agents.isEmpty()) {
            item {
                RegentEmptyState(
                    icon = Icons.Rounded.SmartToy,
                    title = "No paired agents yet",
                    message = "Scan an agent's SIWA QR code or issue an 8-character pairing code to authorize scoped Base USDC guardrails.",
                    actionLabel = "Pair an Agent",
                    onAction = onOpenPairAgent,
                )
            }
        } else {
            items(agents, key = { it.id }) { agent ->
                val policy = agentPolicies[agent.id] ?: globalSpendPolicy
                val isPaused = policy.isPaused || agent.status.equals("paused", ignoreCase = true)

                RegentCard(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "${agent.name} · ${agent.agentKind.displayName}", style = RegentType.SemiBold)
                            if (agent.walletAddress.isNotBlank()) {
                                Text(
                                    text = EvmAddress.parse(agent.walletAddress)?.shortened ?: agent.walletAddress,
                                    style = RegentType.Mono,
                                    color = RegentColors.TextMuted,
                                )
                            }
                        }
                        RegentStatusPill(
                            label = if (isPaused) "PAUSED" else agent.effectiveTrustLabel.uppercase(),
                            color = if (isPaused) RegentColors.Warning else RegentColors.Success,
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(text = policy.humanRuleSummary, style = RegentType.Caption)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Daily guardrail usage", style = RegentType.Caption)
                        Text(
                            text = if (hideBalances) "••••" else "${policy.spentToday.formattedDollars()} / ${policy.dailyAutoApproveLimit.formattedDollars()}",
                            style = RegentType.Mono,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { policy.dailyUtilizationFraction },
                        color = chapter.key,
                        trackColor = RegentColors.Track,
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    )

                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onOpenSpendPolicy(agent) }) { Text("Spend guardrails", color = chapter.key) }
                        Row {
                            IconButton(onClick = { onToggleAgentPause(agent) }) {
                                Icon(
                                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = if (isPaused) "Resume agent" else "Pause agent",
                                    tint = RegentColors.Prose,
                                )
                            }
                            IconButton(onClick = { onDeleteAgent(agent) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove agent", tint = RegentColors.Error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairAgentSheet(
    initialCode: String = "",
    generatedCode: PairingCodeIssued?,
    isBusy: Boolean,
    onConfirmCode: (String) -> Unit,
    onGenerateCode: (name: String, kind: AgentKind) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var codeInput by remember(initialCode) { mutableStateOf(initialCode) }
    var nameInput by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf(AgentKind.MUSE) }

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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RegentSectionEyebrow(text = "SIWA Agent Pairing", accent = chapter.key)
            Text(text = "Pair an autonomous agent with your Regents wallet", style = RegentType.Title)

            OutlinedTextField(
                value = codeInput,
                onValueChange = { codeInput = it.uppercase() },
                label = { Text("Enter 8-char code (e.g. ABCD-EFGH)") },
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )
            RegentPrimaryButton(
                text = "Confirm Agent Code",
                loading = isBusy,
                enabled = codeInput.trim().length >= 8,
                onClick = { onConfirmCode(codeInput.trim()) },
                accentColor = chapter.key,
                contentColor = RegentColors.OnAccent,
                modifier = Modifier.fillMaxWidth(),
            )

            RegentCard(containerColor = RegentColors.Bg) {
                RegentSectionEyebrow(text = "Or Issue a New Pairing Code", accent = RegentColors.TextMuted)
                Spacer(Modifier.height(8.dp))
                if (generatedCode != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QrCodeImage(payload = "regentsmobile://pair-agent?code=${generatedCode.code}", size = 180.dp)
                        Text(text = generatedCode.code, style = RegentType.Display, color = chapter.key)
                        Text(text = "Share this code with ${generatedCode.name.ifBlank { "your agent" }}.", style = RegentType.Caption)
                    }
                } else {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Agent name (e.g. Muse Research)") },
                        singleLine = true,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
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
                        text = "Generate Pairing Code",
                        enabled = !isBusy,
                        onClick = { onGenerateCode(nameInput.trim(), selectedKind) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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
                text = agent?.let { "Guardrails · ${it.name}" } ?: "Global Spend Guardrails",
                accent = chapter.key,
            )
            Text(text = previewPolicy.humanRuleSummary, style = RegentType.Caption, color = chapter.key)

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
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = biometricText,
                onValueChange = { biometricText = it },
                label = { Text("Require biometrics above (USDC)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )

            RegentPrimaryButton(
                text = "Save Guardrails",
                loading = isSaving,
                enabled = BaseUSDC.parse(dailyText) != null && BaseUSDC.parse(biometricText) != null,
                onClick = { onSave(previewPolicy) },
                accentColor = chapter.key,
                contentColor = RegentColors.OnAccent,
                modifier = Modifier.fillMaxWidth(),
            )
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
                Text("Cloak Screenshot Search", style = RegentType.Title)
            }
            if (pairedDevice != null) {
                TextButton(onClick = onRefreshFolders) { Text("Folders", color = chapter.key) }
            }
        }

        if (pairedDevice == null) {
            Box(Modifier.padding(16.dp)) {
                RegentEmptyState(
                    icon = Icons.Rounded.ImageSearch,
                    title = "No paired Cloak Desktop",
                    message = "Pair Cloak Desktop from the Chat Cloak Deck to semantically search desktop screenshots over private LAN/Tailscale.",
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
                    shape = RoundedCornerShape(RegentDimens.InputRadius),
                    modifier = Modifier.weight(1f),
                )
                RegentPrimaryButton(
                    text = "Find",
                    loading = isSearching,
                    enabled = query.isNotBlank(),
                    onClick = { onSearch(query.trim(), selectedFolderId) },
                    accentColor = chapter.key,
                    contentColor = RegentColors.OnAccent,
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
                                    text = "Load Private Preview (<1.48 MB)",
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
                Text("Writing Model Training", style = RegentType.Title)
            }
            TextButton(onClick = onRefresh) { Text("Refresh", color = chapter.key) }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                RegentCard {
                    RegentSectionEyebrow("Techtree First-Party Fine-Tuning", accent = chapter.key)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Start a `tweet-writer-v5` writing style adapter order on $siteHost (authenticated with Privy-Id-Token). Upload samples and complete payment on your verified Techtree order page.",
                        style = RegentType.Body,
                        color = RegentColors.TextMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                    RegentPrimaryButton(
                        text = "Start Writing Model Draft",
                        loading = isBusy,
                        onClick = onCreateDraftOrder,
                        accentColor = chapter.key,
                        contentColor = RegentColors.OnAccent,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item { RegentSectionEyebrow("Your Techtree Orders (${orders.size})", accent = chapter.key) }

            if (orders.isEmpty()) {
                item {
                    RegentEmptyState(
                        icon = Icons.Rounded.EditNote,
                        title = "No writing model orders yet",
                        message = "Draft and active Techtree writing orders appear here across all 13 training stages.",
                    )
                }
            } else {
                items(orders, key = { it.id }) { order ->
                    val verifiedUrl = order.verifiedWebsiteUrl(siteHost)
                    RegentCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(order.handle ?: (order.product ?: "Writing Model"), style = RegentType.SemiBold)
                            RegentStatusPill(order.stageLabel.uppercase(), color = chapter.key)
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
