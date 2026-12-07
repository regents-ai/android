package com.regentslabs.mobile.ui.features.agents

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.AgentPairingCodeRecord
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakScreenshotFolder
import com.regentslabs.mobile.core.model.CloakScreenshotSearchSession
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.SpendPolicy
import com.regentslabs.mobile.core.model.TechtreeWritingOrder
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
    globalSpendPolicy: SpendPolicy,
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
        // Header + Quick Pair CTA
        item {
            RegentCard(borderColor = chapter.key.copy(alpha = 0.28f)) {
                RegentSectionEyebrow(text = "Autonomous Agents · SIWA", accent = chapter.key)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${agents.size} Paired Agent${if (agents.size == 1) "" else "s"}",
                    style = RegentType.Title,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (globalSpendPolicy.enabled) {
                        "Global policy active · ${globalSpendPolicy.perTxLimit.formattedDollars()}/tx · ${globalSpendPolicy.dailyLimit.formattedDollars()}/day"
                    } else {
                        "Autonomous agent spending is paused"
                    },
                    style = RegentType.Caption,
                )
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
                        text = "Limits",
                        icon = Icons.Rounded.Security,
                        onClick = { onOpenSpendPolicy(null) },
                    )
                    IconButton(onClick = onOpenScanner) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Scan Agent QR", tint = chapter.key)
                    }
                }
            }
        }

        // Companion Capabilities (Screenshot Search + Techtree Writing Training)
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                RegentCard(
                    onClick = onOpenScreenshotSearch,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.ImageSearch, contentDescription = null, tint = chapter.key, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Screenshot Search", style = RegentType.SemiBold)
                    Text(
                        text = if (pairedCloak != null) pairedCloak.deviceName else "Pair Cloak Desktop",
                        style = RegentType.Caption,
                    )
                }

                RegentCard(
                    onClick = onOpenWritingTraining,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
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

        item {
            RegentSectionEyebrow(text = "Paired Agents", accent = chapter.key)
        }

        if (agents.isEmpty()) {
            item {
                RegentEmptyState(
                    icon = Icons.Rounded.SmartToy,
                    title = "No paired agents yet",
                    message = "Scan an agent's SIWA QR code or generate an 8-character pairing code to authorize scoped Base USDC spending.",
                    actionLabel = "Pair an Agent",
                    onAction = onOpenPairAgent,
                )
            }
        } else {
            items(agents, key = { it.id }) { agent ->
                val isPaused = agent.status.equals("paused", ignoreCase = true)
                val limit = agent.dailyLimit ?: globalSpendPolicy.dailyLimit
                val ratio = if (limit.microUnits > 0L) {
                    (agent.spentToday.microUnits.toFloat() / limit.microUnits.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                RegentCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = agent.name, style = RegentType.SemiBold)
                            agent.walletAddress?.let {
                                Text(
                                    text = EvmAddress.parse(it)?.shortened ?: it,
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

                    agent.description?.takeIf { it.isNotBlank() }?.let { desc ->
                        Spacer(Modifier.height(6.dp))
                        Text(text = desc, style = RegentType.Caption)
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Spent today", style = RegentType.Caption)
                        Text(
                            text = if (hideBalances) "••••" else "${agent.spentToday.formattedDollars()} / ${limit.formattedDollars()}",
                            style = RegentType.Mono,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { ratio },
                        color = chapter.key,
                        trackColor = RegentColors.Track,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                    )

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { onOpenSpendPolicy(agent) }) {
                            Text("Spend policy", color = chapter.key)
                        }
                        Row {
                            IconButton(onClick = { onToggleAgentPause(agent) }) {
                                Icon(
                                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = if (isPaused) "Resume agent" else "Pause agent",
                                    tint = RegentColors.Prose,
                                )
                            }
                            IconButton(onClick = { onDeleteAgent(agent) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove agent",
                                    tint = RegentColors.Error,
                                )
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
    generatedCode: AgentPairingCodeRecord?,
    isBusy: Boolean,
    onConfirmCode: (String) -> Unit,
    onGenerateCode: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var codeInput by remember(initialCode) { mutableStateOf(initialCode) }
    var labelInput by remember { mutableStateOf("") }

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
                RegentSectionEyebrow(text = "Or Create a Pairing Code", accent = RegentColors.TextMuted)
                Spacer(Modifier.height(8.dp))
                if (generatedCode != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QrCodeImage(payload = "regentsmobile://pair-agent?code=${generatedCode.code}", size = 180.dp)
                        Text(text = generatedCode.code, style = RegentType.Display, color = chapter.key)
                        Text(text = "Share this code with your agent CLI or dashboard.", style = RegentType.Caption)
                    }
                } else {
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        label = { Text("Agent label (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    RegentSecondaryButton(
                        text = "Generate Pairing Code",
                        enabled = !isBusy,
                        onClick = { onGenerateCode(labelInput.trim()) },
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
    currentPolicy: SpendPolicy,
    isSaving: Boolean,
    onSave: (SpendPolicy) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var enabled by remember(currentPolicy) { mutableStateOf(currentPolicy.enabled) }
    var perTxText by remember(currentPolicy) { mutableStateOf(currentPolicy.perTxLimit.formattedDollars(includeSymbol = false)) }
    var dailyText by remember(currentPolicy) { mutableStateOf(currentPolicy.dailyLimit.formattedDollars(includeSymbol = false)) }
    var weeklyText by remember(currentPolicy) { mutableStateOf(currentPolicy.weeklyLimit.formattedDollars(includeSymbol = false)) }
    var biometricText by remember(currentPolicy) { mutableStateOf(currentPolicy.biometricThreshold.formattedDollars(includeSymbol = false)) }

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
                text = agent?.let { "Policy · ${it.name}" } ?: "Global Agent Spend Policy",
                accent = chapter.key,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Allow scoped agent spending", style = RegentType.SemiBold)
                    Text("Pause anytime to require manual approval for all requests.", style = RegentType.Caption)
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = chapter.key, checkedThumbColor = RegentColors.OnAccent),
                )
            }

            OutlinedTextField(
                value = perTxText,
                onValueChange = { perTxText = it },
                label = { Text("Per-transaction limit (USDC)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = dailyText,
                onValueChange = { dailyText = it },
                label = { Text("Daily limit (USDC)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = weeklyText,
                onValueChange = { weeklyText = it },
                label = { Text("Weekly limit (USDC)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = biometricText,
                onValueChange = { biometricText = it },
                label = { Text("Require biometric approval above (USDC)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                modifier = Modifier.fillMaxWidth(),
            )

            val perTx = BaseUSDC.parse(perTxText)
            val daily = BaseUSDC.parse(dailyText)
            val weekly = BaseUSDC.parse(weeklyText)
            val bio = BaseUSDC.parse(biometricText)

            RegentPrimaryButton(
                text = "Save Spend Policy",
                loading = isSaving,
                enabled = perTx != null && daily != null && weekly != null && bio != null,
                onClick = {
                    if (perTx != null && daily != null && weekly != null && bio != null) {
                        onSave(
                            currentPolicy.copy(
                                agentId = agent?.id,
                                enabled = enabled,
                                perTxLimitMicroUnits = perTx.microUnits,
                                dailyLimitMicroUnits = daily.microUnits,
                                weeklyLimitMicroUnits = weekly.microUnits,
                                requireBiometricAboveMicroUnits = bio.microUnits,
                            )
                        )
                    }
                },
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
                Text("Cloak Screenshot Search", style = RegentType.Title)
            }
            if (pairedDevice != null) {
                TextButton(onClick = onRefreshFolders) {
                    Text("Folders", color = chapter.key)
                }
            }
        }

        if (pairedDevice == null) {
            Box(Modifier.padding(16.dp)) {
                RegentEmptyState(
                    icon = Icons.Rounded.ImageSearch,
                    title = "No paired Cloak Desktop",
                    message = "Pair Cloak Desktop from the Chat Cloak Deck to semantically search screenshots on your Mac or PC over private LAN/Tailscale.",
                )
            }
            return
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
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
                    RegentStatusPill(
                        label = "All folders",
                        color = if (selectedFolderId == null) chapter.key else RegentColors.TextMuted,
                        onClick = { selectedFolderId = null },
                    )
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RegentSectionEyebrow("${session.results.size} result(s)", accent = chapter.key, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onClearSearch(session.id) }) {
                                Text("Clear session", color = RegentColors.TextMuted)
                            }
                        }
                    }
                    items(session.results, key = { it.id }) { res ->
                        val bytes = previewBytesByResultId[res.id]
                        val bitmap = remember(bytes) {
                            bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                        }
                        RegentCard(modifier = Modifier.fillMaxWidth()) {
                            Text(text = res.caption.ifBlank { res.folderLabel }, style = RegentType.SemiBold)
                            res.capturedAt?.let { Text(text = it, style = RegentType.Caption) }
                            Spacer(Modifier.height(8.dp))
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = res.caption,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .clip(RoundedCornerShape(10.dp)),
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
    orders: List<TechtreeWritingOrder>,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onCreateOrder: (title: String, baseModel: String, sampleCount: Int) -> Unit,
    onBack: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var titleInput by remember { mutableStateOf("Personal Writing Voice") }
    var baseModel by remember { mutableStateOf("qwen3-8b") }
    var sampleCountText by remember { mutableStateOf("25") }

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
                Text("Writing Model Training", style = RegentType.Title)
            }
            TextButton(onClick = onRefresh) {
                Text("Refresh", color = chapter.key)
            }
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
                        text = "Train a private LoRA adapter on your writing samples via regents.sh (authenticated with Privy-Id-Token).",
                        style = RegentType.Body,
                        color = RegentColors.TextMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Adapter name") },
                        singleLine = true,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("qwen3-8b", "gemma3-4b", "llama3.3-8b").forEach { model ->
                            RegentStatusPill(
                                label = model,
                                color = if (baseModel == model) chapter.key else RegentColors.TextMuted,
                                onClick = { baseModel = model },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sampleCountText,
                        onValueChange = { sampleCountText = it.filter { c -> c.isDigit() } },
                        label = { Text("Writing sample count") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(RegentDimens.InputRadius),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    RegentPrimaryButton(
                        text = "Submit Training Order",
                        loading = isBusy,
                        enabled = titleInput.isNotBlank() && (sampleCountText.toIntOrNull() ?: 0) >= 5,
                        onClick = { onCreateOrder(titleInput.trim(), baseModel, sampleCountText.toIntOrNull() ?: 25) },
                        accentColor = chapter.key,
                        contentColor = RegentColors.OnAccent,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                RegentSectionEyebrow("Your Orders (${orders.size})", accent = chapter.key)
            }

            if (orders.isEmpty()) {
                item {
                    RegentEmptyState(
                        icon = Icons.Rounded.EditNote,
                        title = "No writing model orders yet",
                        message = "Submitted Techtree writing style fine-tune orders appear here with live progress and downloadable adapter links.",
                    )
                }
            } else {
                items(orders, key = { it.id }) { order ->
                    RegentCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(order.title, style = RegentType.SemiBold)
                            RegentStatusPill(order.status.uppercase(), color = chapter.key)
                        }
                        Spacer(Modifier.height(6.dp))
                        RegentMetricRow("Base Model", order.baseModel, mono = true)
                        RegentMetricRow("Samples", "${order.sampleCount}")
                        if (order.price.isPositive) {
                            RegentMetricRow("Price", order.price.formattedDollars(), mono = true)
                        }
                    }
                }
            }
        }
    }
}
