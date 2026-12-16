package com.regentslabs.mobile.ui.features.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.AztecFiatCurrency
import com.regentslabs.mobile.core.model.AztecHandoffAction
import com.regentslabs.mobile.core.model.AztecHandoffStatus
import com.regentslabs.mobile.core.model.AztecLocalProofVerifier
import com.regentslabs.mobile.core.model.AztecNetworkKind
import com.regentslabs.mobile.core.model.AztecTargetAsset
import com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession
import com.regentslabs.mobile.core.model.AztecZkTlsScheme
import com.regentslabs.mobile.core.model.CloakAztecWalletSummary
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.ZkMoneyHandleCodec
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.components.YukonRadarRing
import com.regentslabs.mobile.ui.components.pluralize
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import com.regentslabs.mobile.ui.theme.YukonTileTone

/**
 * 10x Jetpack Compose sheet for the Aztec / zk.money + Revolut zkTLS private funding & shielded
 * balance handoff flow (Priority #7, Frozen Canonical Wire Contract v1).
 *
 * Architecture:
 * - Single virtualized [LazyColumn] (zero pagination footers, zero nested vertical scrolls).
 * - Explicit Preview Boundary disclosure (Aztec Sandbox & Testnet Alpha only; Mainnet locked).
 * - Local [AztecLocalProofVerifier] + [com.regentslabs.mobile.core.security.BankingPiiGuard] check
 *   so zero bank credentials, cookies, IBANs, or HTML statements ever leave Android.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AztecZkMoneySheet(
    pairedCloak: CloakPairedDevice?,
    aztecSummary: CloakAztecWalletSummary?,
    supportsLiveAztecZkTls: Boolean,
    connectionsPolicy: AllowedConnectionsPolicy,
    hideBalances: Boolean,
    handoffs: List<AztecZkTlsHandoffSession>,
    activeHandoff: AztecZkTlsHandoffSession?,
    isLoading: Boolean,
    errorMessage: String?,
    proofBusy: Boolean,
    verifiedProof: AztecLocalProofVerifier.VerificationResult.Verified?,
    proofErrors: List<String>,
    onRefresh: () -> Unit,
    onPrepareIntent: (
        action: AztecHandoffAction,
        network: AztecNetworkKind,
        fiatCurrency: AztecFiatCurrency,
        fiatAmountMinor: Int,
        targetAsset: AztecTargetAsset,
        zkTlsScheme: AztecZkTlsScheme,
        revolutRevtag: String?,
        memoTag: String?,
        forceSandboxWalkthrough: Boolean,
    ) -> Unit,
    onSelectHandoff: (AztecZkTlsHandoffSession) -> Unit,
    onClearActiveHandoff: () -> Unit,
    onMarkRevolutInitiated: (AztecZkTlsHandoffSession) -> Unit,
    onVerifyLocalProof: (
        session: AztecZkTlsHandoffSession,
        rawProofPayloadText: String?,
        nullifierHashInput: String?,
        useSandboxPreviewProof: Boolean,
    ) -> Unit,
    onSubmitProofForApproval: (AztecZkTlsHandoffSession) -> Unit,
    onOpenRevolutPayUrl: (String) -> Unit,
    onCopyValue: (label: String, value: String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val reduceMotion = LocalReduceMotion.current
    val desktopName = pairedCloak?.deviceName ?: "Cloak Desktop"
    val isLocalOnly = connectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY

    // Step 1 form state
    var selectedAction by rememberSaveable { mutableStateOf(AztecHandoffAction.FUND) }
    var selectedNetwork by rememberSaveable { mutableStateOf(AztecNetworkKind.SANDBOX) }
    var selectedCurrency by rememberSaveable { mutableStateOf(AztecFiatCurrency.USD) }
    var selectedAsset by rememberSaveable { mutableStateOf(AztecTargetAsset.OXDAI) }
    var selectedScheme by rememberSaveable { mutableStateOf(AztecZkTlsScheme.TLSNOTARY_V1) }
    var amountInput by rememberSaveable { mutableStateOf("100.00") }
    var zkMoneyHandleInput by rememberSaveable { mutableStateOf("") }
    var revtagInput by rememberSaveable { mutableStateOf("") }

    // Step 3 manual proof paste state
    var rawProofInput by rememberSaveable(activeHandoff?.sessionId) { mutableStateOf("") }
    var nullifierInput by rememberSaveable(activeHandoff?.sessionId) { mutableStateOf("") }

    LaunchedEffect(supportsLiveAztecZkTls, isLocalOnly, pairedCloak?.deviceId) {
        if (supportsLiveAztecZkTls && !isLocalOnly && handoffs.isEmpty() && !isLoading) {
            onRefresh()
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
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            RegentSheetToolbar(
                title = "Aztec · zk.money",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp),
            ) {
                // Hero Shielded Balance Card
                item(key = "hero") {
                    YukonMineralCard(
                        tone = YukonTileTone.MIDNIGHT_STEEL,
                        contentPadding = PaddingValues(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Aztec Private Rail · Preview",
                                style = RegentType.Eyebrow,
                                color = RegentColors.MineralInkSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            YukonRadarRing(size = 24.dp)
                        }
                        Spacer(Modifier.height(8.dp))
                        val balanceLabel = when {
                            hideBalances -> "••••"
                            !aztecSummary?.shieldedBalanceText.isNullOrBlank() -> aztecSummary.shieldedBalanceText.orEmpty()
                            else -> "0.00 ${aztecSummary?.assetSymbol ?: "OXDAI"}"
                        }
                        Text(
                            text = balanceLabel,
                            style = RegentType.Title,
                            color = RegentColors.MineralInkPrimary,
                        )
                        Spacer(Modifier.height(6.dp))
                        val subtitle = if (aztecSummary != null) {
                            "${aztecSummary.resolvedNetwork.label} · ${pluralize(aztecSummary.sanitizedNoteCount, "shielded note")} · Tor: ${aztecSummary.torPosture}"
                        } else if (supportsLiveAztecZkTls) {
                            "Paired with $desktopName · Tap Refresh to sync Aztec PXE status"
                        } else {
                            "Sandbox & Testnet Alpha preview · Pair Cloak Desktop with Aztec pack for live proving"
                        }
                        Text(
                            text = subtitle,
                            style = RegentType.MonoSmall,
                            color = RegentColors.MineralInkSecondary,
                        )
                        aztecSummary?.aztecAddressShort?.takeIf { it.isNotBlank() }?.let { shortAddr ->
                            Spacer(Modifier.height(6.dp))
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = "Aztec address: $shortAddr",
                                    style = RegentType.MonoSmall,
                                    color = RegentColors.MineralInkSecondary,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            RegentStatusPill(
                                label = "Mainnet Locked",
                                color = RegentColors.Warning,
                                leadingIcon = Icons.Rounded.Lock,
                            )
                            RegentStatusPill(
                                label = if (supportsLiveAztecZkTls) "Desktop Live" else "Sandbox Walkthrough",
                                color = if (supportsLiveAztecZkTls) RegentColors.Success else chapter.key,
                                leadingIcon = if (supportsLiveAztecZkTls) Icons.Rounded.Computer else Icons.Rounded.Shield,
                            )
                            if (aztecSummary?.pxeReady == true) {
                                RegentStatusPill(
                                    label = "PXE Ready",
                                    color = RegentColors.Success,
                                    leadingIcon = Icons.Rounded.VerifiedUser,
                                )
                            }
                        }
                    }
                }

                // Honest Preview & Privacy Boundary Disclosure
                item(key = "disclosure") {
                    RegentCard(borderColor = chapter.key.copy(alpha = 0.3f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RegentSectionEyebrow(
                                text = "Privacy & Preview Boundary",
                                accent = chapter.key,
                                modifier = Modifier.weight(1f),
                            )
                            if (supportsLiveAztecZkTls && !isLocalOnly) {
                                IconButton(
                                    onClick = onRefresh,
                                    enabled = !isLoading,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Refresh Aztec handoffs",
                                        tint = chapter.key,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Verified locally on Android: banking PII scan (blocks IBANs, card numbers, cookies, and raw HTML) plus exact SHA-256 proof commitment and StrongBox P-256 signing. Executed on paired Cloak Desktop: Aztec PXE note proving and Testnet Tor routing. Mainnet funds are locked until audited.",
                            style = RegentType.Caption,
                            color = RegentColors.TextMuted,
                        )
                    }
                }

                if (isLocalOnly) {
                    item(key = "local_only_notice") {
                        RegentCard(
                            borderColor = RegentColors.Warning.copy(alpha = 0.55f),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        ) {
                            RegentStatusPill(
                                label = "Remote handoffs paused in Local-Only mode",
                                color = RegentColors.Warning,
                                leadingIcon = Icons.Rounded.Lock,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "${CloakCompanionClient.AZTEC_LOCAL_ONLY_BLOCKED_MESSAGE} You can still run an offline Local Sandbox walkthrough below.",
                                style = RegentType.Caption,
                                color = RegentColors.TextMuted,
                            )
                        }
                    }
                }

                if (errorMessage != null) {
                    item(key = "error_banner") {
                        RegentCard(
                            borderColor = RegentColors.Error.copy(alpha = 0.5f),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        ) {
                            Text(
                                text = errorMessage,
                                style = RegentType.Body14,
                                color = RegentColors.Error,
                            )
                        }
                    }
                }

                if (isLoading) {
                    item(key = "loading_row") {
                        RegentCard(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (!reduceMotion) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = chapter.key,
                                    )
                                }
                                Text(
                                    text = "Syncing Aztec zkTLS handoff sessions with $desktopName…",
                                    style = RegentType.Body14,
                                    color = RegentColors.TextMuted,
                                )
                            }
                        }
                    }
                }

                if (activeHandoff == null) {
                    // STEP 1: Prepare Shielded Intent
                    item(key = "step1_prepare") {
                        PrepareAztecIntentCard(
                            desktopName = desktopName,
                            supportsLiveDesktop = supportsLiveAztecZkTls && !isLocalOnly,
                            selectedAction = selectedAction,
                            selectedNetwork = selectedNetwork,
                            selectedCurrency = selectedCurrency,
                            selectedAsset = selectedAsset,
                            selectedScheme = selectedScheme,
                            amountInput = amountInput,
                            zkMoneyHandleInput = zkMoneyHandleInput,
                            revtagInput = revtagInput,
                            onActionChange = { selectedAction = it },
                            onNetworkChange = { selectedNetwork = it },
                            onCurrencyChange = { selectedCurrency = it },
                            onAssetChange = { selectedAsset = it },
                            onSchemeChange = { selectedScheme = it },
                            onAmountChange = { amountInput = it },
                            onZkMoneyHandleChange = { zkMoneyHandleInput = it },
                            onRevtagChange = { revtagInput = it },
                            onPrepare = { minorUnits, forceSandbox ->
                                val normalizedHandle = zkMoneyHandleInput.trim().takeIf { it.isNotEmpty() }?.let { raw ->
                                    ZkMoneyHandleCodec.displayHandle(raw, selectedNetwork) ?: raw
                                }
                                onPrepareIntent(
                                    selectedAction,
                                    selectedNetwork,
                                    selectedCurrency,
                                    minorUnits,
                                    selectedAsset,
                                    selectedScheme,
                                    revtagInput.trim().takeIf { it.isNotEmpty() },
                                    normalizedHandle,
                                    forceSandbox,
                                )
                            },
                        )
                    }
                } else {
                    // ACTIVE SESSION STEPPER (Steps 2, 3 & 4)
                    item(key = "active_session_stepper") {
                        ActiveAztecSessionCard(
                            session = activeHandoff,
                            desktopName = desktopName,
                            isLocalOnly = isLocalOnly,
                            proofBusy = proofBusy,
                            verifiedProof = verifiedProof?.takeIf { it.submission.sessionId == activeHandoff.sessionId },
                            proofErrors = proofErrors,
                            rawProofInput = rawProofInput,
                            nullifierInput = nullifierInput,
                            onRawProofChange = { rawProofInput = it },
                            onNullifierChange = { nullifierInput = it },
                            onMarkRevolutInitiated = { onMarkRevolutInitiated(activeHandoff) },
                            onVerifyLocalProof = { useSandbox ->
                                onVerifyLocalProof(activeHandoff, rawProofInput, nullifierInput, useSandbox)
                            },
                            onSubmitProofForApproval = { onSubmitProofForApproval(activeHandoff) },
                            onOpenRevolutPayUrl = onOpenRevolutPayUrl,
                            onCopyValue = onCopyValue,
                            onStartNew = onClearActiveHandoff,
                        )
                    }
                }

                // Virtualized Recent Handoff Sessions List
                if (handoffs.isNotEmpty()) {
                    item(key = "recent_header") {
                        RegentSectionEyebrow(
                            text = "Recent handoff sessions (${handoffs.size})",
                            accent = chapter.key,
                        )
                    }
                    items(handoffs, key = { it.sessionId }) { session ->
                        val isActive = session.sessionId == activeHandoff?.sessionId
                        val statusColor = when (session.resolvedStatus) {
                            AztecHandoffStatus.SETTLED_SHIELDED -> RegentColors.Success
                            AztecHandoffStatus.PROOF_VERIFIED_LOCALLY,
                            AztecHandoffStatus.AWAITING_DESKTOP_APPROVAL,
                            AztecHandoffStatus.PROVING_AZTEC_NOTE,
                            -> chapter.key
                            AztecHandoffStatus.REJECTED,
                            AztecHandoffStatus.EXPIRED,
                            -> RegentColors.Error
                            else -> RegentColors.Warning
                        }
                        RegentCard(
                            containerColor = if (isActive) chapter.keyTintFill else RegentColors.Surface,
                            borderColor = if (isActive) chapter.key.copy(alpha = 0.5f) else RegentColors.Border,
                            onClick = { onSelectHandoff(session) },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${session.expectedAmountDisplay} → ${session.targetAsset}",
                                        style = RegentType.SemiBold,
                                    )
                                    Text(
                                        text = buildString {
                                            append(session.resolvedNetwork.label)
                                            if (session.isLocalSimulation) append(" · Sandbox Preview")
                                            session.memoTag?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                                        },
                                        style = RegentType.Caption,
                                        color = RegentColors.TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                RegentStatusPill(
                                    label = session.resolvedStatus.label,
                                    color = statusColor,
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
private fun PrepareAztecIntentCard(
    desktopName: String,
    supportsLiveDesktop: Boolean,
    selectedAction: AztecHandoffAction,
    selectedNetwork: AztecNetworkKind,
    selectedCurrency: AztecFiatCurrency,
    selectedAsset: AztecTargetAsset,
    selectedScheme: AztecZkTlsScheme,
    amountInput: String,
    zkMoneyHandleInput: String,
    revtagInput: String,
    onActionChange: (AztecHandoffAction) -> Unit,
    onNetworkChange: (AztecNetworkKind) -> Unit,
    onCurrencyChange: (AztecFiatCurrency) -> Unit,
    onAssetChange: (AztecTargetAsset) -> Unit,
    onSchemeChange: (AztecZkTlsScheme) -> Unit,
    onAmountChange: (String) -> Unit,
    onZkMoneyHandleChange: (String) -> Unit,
    onRevtagChange: (String) -> Unit,
    onPrepare: (minorUnits: Int, forceSandbox: Boolean) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val parsedMinor = remember(amountInput) { parseMinorUnits(amountInput) }
    val amountValid = parsedMinor != null &&
        parsedMinor in ZkMoneyHandleCodec.MIN_FIAT_AMOUNT_MINOR..ZkMoneyHandleCodec.MAX_FIAT_AMOUNT_MINOR
    val exceedsEarlyGuidance = parsedMinor != null && parsedMinor > ZkMoneyHandleCodec.EARLY_LAUNCH_CAP_MINOR
    val handleValidationError = remember(zkMoneyHandleInput, selectedNetwork) {
        val trimmed = zkMoneyHandleInput.trim()
        if (trimmed.isEmpty()) null
        else if (ZkMoneyHandleCodec.normalize(trimmed) == null) "Enter a valid yourname.zk.money handle (letters, digits, hyphens; <= 31 chars)."
        else null
    }
    val canSubmit = amountValid && handleValidationError == null

    RegentCard {
        RegentSectionEyebrow(text = "Step 1 · Prepare Revolut → Aztec Intent", accent = chapter.key)
        Spacer(Modifier.height(8.dp))

        Text("Action & Preview Network", style = RegentType.Caption, color = RegentColors.TextMuted)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(AztecHandoffAction.FUND, AztecHandoffAction.CLAIM).forEach { action ->
                val active = selectedAction == action
                RegentStatusPill(
                    label = action.label,
                    color = if (active) chapter.key else RegentColors.TextMuted,
                    leadingIcon = if (active) Icons.Rounded.Check else null,
                    selected = active,
                    onClick = { onActionChange(action) },
                )
            }
            listOf(AztecNetworkKind.SANDBOX, AztecNetworkKind.TESTNET).forEach { net ->
                val active = selectedNetwork == net
                RegentStatusPill(
                    label = net.label,
                    color = if (active) RegentColors.Success else RegentColors.TextMuted,
                    leadingIcon = if (active) Icons.Rounded.Check else Icons.Rounded.Shield,
                    selected = active,
                    onClick = { onNetworkChange(net) },
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Revolut Fiat Currency & Target Shielded Asset", style = RegentType.Caption, color = RegentColors.TextMuted)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AztecFiatCurrency.entries.forEach { cur ->
                val active = selectedCurrency == cur
                RegentStatusPill(
                    label = "${cur.symbol} ${cur.wire}",
                    color = if (active) chapter.key else RegentColors.TextMuted,
                    selected = active,
                    onClick = { onCurrencyChange(cur) },
                )
            }
            AztecTargetAsset.entries.forEach { asset ->
                val active = selectedAsset == asset
                RegentStatusPill(
                    label = asset.displayLabel,
                    color = if (active) RegentColors.Success else RegentColors.TextMuted,
                    selected = active,
                    onClick = { onAssetChange(asset) },
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Amount (${selectedCurrency.wire}, cap 5,000.00)", style = RegentType.Caption, color = RegentColors.TextMuted)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("25.00", "100.00", "250.00", "1000.00").forEach { preset ->
                val active = amountInput.trim() == preset
                RegentStatusPill(
                    label = "${selectedCurrency.symbol}$preset",
                    color = if (active) chapter.key else RegentColors.TextMuted,
                    selected = active,
                    onClick = { onAmountChange(preset) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        AztecCompactField(
            value = amountInput,
            onValueChange = { raw ->
                val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }.take(10)
                onAmountChange(filtered)
            },
            placeholder = "100.00",
            keyboardType = KeyboardType.Decimal,
        )
        if (!amountValid && amountInput.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Enter an amount between 1.00 and 5,000.00 ${selectedCurrency.wire}.",
                style = RegentType.Caption,
                color = RegentColors.Error,
            )
        } else if (exceedsEarlyGuidance) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Early-launch guidance recommends keeping shielded amounts under 2,500.00 (BN254 advisory; hard limit 5,000.00).",
                style = RegentType.Caption,
                color = RegentColors.Warning,
            )
        }

        Spacer(Modifier.height(12.dp))
        Text("zk.money Handle (optional)", style = RegentType.Caption, color = RegentColors.TextMuted)
        Spacer(Modifier.height(6.dp))
        AztecCompactField(
            value = zkMoneyHandleInput,
            onValueChange = { onZkMoneyHandleChange(it.take(48)) },
            placeholder = if (selectedNetwork == AztecNetworkKind.SANDBOX) "alice.oxidestaging.eth" else "alice.zk.money",
        )
        handleValidationError?.let { err ->
            Spacer(Modifier.height(4.dp))
            Text(text = err, style = RegentType.Caption, color = RegentColors.Error)
        }

        Spacer(Modifier.height(10.dp))
        Text("Revolut @Revtag (optional — never enter an IBAN or card)", style = RegentType.Caption, color = RegentColors.TextMuted)
        Spacer(Modifier.height(6.dp))
        AztecCompactField(
            value = revtagInput,
            onValueChange = { onRevtagChange(it.take(26)) },
            placeholder = "@revolut-peer",
        )

        Spacer(Modifier.height(12.dp))
        Text("zkTLS Verification Scheme", style = RegentType.Caption, color = RegentColors.TextMuted)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AztecZkTlsScheme.entries.forEach { scheme ->
                val active = selectedScheme == scheme
                RegentStatusPill(
                    label = scheme.label,
                    color = if (active) chapter.key else RegentColors.TextMuted,
                    selected = active,
                    onClick = { onSchemeChange(scheme) },
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        if (supportsLiveDesktop) {
            RegentPrimaryButton(
                text = "Prepare Intent on $desktopName",
                icon = Icons.Rounded.Computer,
                enabled = canSubmit,
                onClick = { parsedMinor?.let { onPrepare(it, false) } },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            RegentSecondaryButton(
                text = "Run Local Sandbox Walkthrough (Preview)",
                icon = Icons.Rounded.Shield,
                enabled = canSubmit,
                onClick = { parsedMinor?.let { onPrepare(it, true) } },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            RegentPrimaryButton(
                text = "Prepare Local Sandbox Preview Intent",
                icon = Icons.Rounded.Shield,
                enabled = canSubmit,
                onClick = { parsedMinor?.let { onPrepare(it, true) } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ActiveAztecSessionCard(
    session: AztecZkTlsHandoffSession,
    desktopName: String,
    isLocalOnly: Boolean,
    proofBusy: Boolean,
    verifiedProof: AztecLocalProofVerifier.VerificationResult.Verified?,
    proofErrors: List<String>,
    rawProofInput: String,
    nullifierInput: String,
    onRawProofChange: (String) -> Unit,
    onNullifierChange: (String) -> Unit,
    onMarkRevolutInitiated: () -> Unit,
    onVerifyLocalProof: (useSandbox: Boolean) -> Unit,
    onSubmitProofForApproval: () -> Unit,
    onOpenRevolutPayUrl: (String) -> Unit,
    onCopyValue: (label: String, value: String) -> Unit,
    onStartNew: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val isSettled = session.resolvedStatus == AztecHandoffStatus.SETTLED_SHIELDED
    val isProofReady = verifiedProof != null || session.localProofVerified

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Active Session Summary
        RegentCard(
            borderColor = if (isSettled) RegentColors.Success.copy(alpha = 0.55f) else chapter.key.copy(alpha = 0.45f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RegentSectionEyebrow(
                    text = if (session.isLocalSimulation) "Sandbox Walkthrough Session" else "Live Desktop Handoff",
                    accent = if (isSettled) RegentColors.Success else chapter.key,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onStartNew) {
                    Text("New Intent", color = chapter.key)
                }
            }
            Text(
                text = "${session.expectedAmountDisplay} → ${session.targetAsset}",
                style = RegentType.Title,
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RegentStatusPill(
                    label = session.resolvedStatus.label,
                    color = if (isSettled) RegentColors.Success else chapter.key,
                    leadingIcon = if (isSettled) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
                )
                RegentStatusPill(
                    label = session.resolvedNetwork.label,
                    color = if (session.isPreviewSafe) RegentColors.Success else RegentColors.Error,
                    leadingIcon = Icons.Rounded.Shield,
                )
                if (session.torRouted || session.resolvedNetwork.requiresTor) {
                    RegentStatusPill(
                        label = if (session.torRouted) "Tor Routed" else "Tor Required",
                        color = if (session.torRouted) RegentColors.Success else RegentColors.Warning,
                        leadingIcon = Icons.Rounded.Lock,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            RegentMetricRow("Rail", "Revolut · ${session.resolvedScheme?.label ?: session.zkTlsScheme}")
            RegentMetricRow("Notary", session.notaryLabel)
            session.revolutRevtag?.takeIf { it.isNotBlank() }?.let { tag ->
                RegentMetricRow("Revolut Peer", tag, mono = true)
            }
            session.memoTag?.takeIf { it.isNotBlank() }?.let { memo ->
                RegentMetricRow("zk.money Handle", memo, mono = true)
            }
            session.aztecRecipientShort?.takeIf { it.isNotBlank() }?.let { addr ->
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    RegentMetricRow("Aztec Recipient", addr, mono = true)
                }
            }
            if (session.intentHash.isNotBlank()) {
                AztecCopyableDigestRow(
                    label = "Intent Hash",
                    fullValue = session.intentHash,
                    onCopy = {
                        clipboard.setText(AnnotatedString(session.intentHash))
                        onCopyValue("Intent Hash", session.intentHash)
                    },
                )
            }
            session.noteCommitment?.takeIf { it.isNotBlank() }?.let { note ->
                AztecCopyableDigestRow(
                    label = "Shielded Note Commitment",
                    fullValue = note,
                    onCopy = {
                        clipboard.setText(AnnotatedString(note))
                        onCopyValue("Note Commitment", note)
                    },
                )
            }
        }

        if (!isSettled) {
            // STEP 2: Revolut Payment Handoff
            RegentCard {
                RegentSectionEyebrow(text = "Step 2 · Complete Revolut Payment", accent = chapter.key)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Send ${session.expectedAmountDisplay} in the Revolut app to ${session.revolutRevtag ?: "your peer counterparty"}. Never enter your Revolut password, PIN, or IBAN inside Regents.",
                    style = RegentType.Caption,
                    color = RegentColors.TextMuted,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val safePayUrl = session.revolutPayUrl?.takeIf {
                        it.startsWith("https://revolut.me/", ignoreCase = true) ||
                            it.startsWith("https://pay.revolut.com/", ignoreCase = true)
                    }
                    if (session.isPreviewSafe && safePayUrl != null && !isLocalOnly && !session.isLocalSimulation) {
                        RegentSecondaryButton(
                            text = "Open Revolut",
                            icon = Icons.Rounded.NorthEast,
                            onClick = {
                                onMarkRevolutInitiated()
                                onOpenRevolutPayUrl(safePayUrl)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    RegentSecondaryButton(
                        text = if (session.resolvedStatus == AztecHandoffStatus.INTENT_READY) {
                            "Mark Payment Sent"
                        } else {
                            "Payment Initiated"
                        },
                        icon = Icons.Rounded.AccountBalance,
                        enabled = session.resolvedStatus == AztecHandoffStatus.INTENT_READY,
                        onClick = onMarkRevolutInitiated,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // STEP 3: Local zkTLS Proof Verification
            RegentCard(
                borderColor = when {
                    proofErrors.isNotEmpty() -> RegentColors.Error.copy(alpha = 0.55f)
                    isProofReady -> RegentColors.Success.copy(alpha = 0.5f)
                    else -> RegentColors.Border
                },
            ) {
                RegentSectionEyebrow(
                    text = "Step 3 · Verify Local zkTLS Proof",
                    accent = if (isProofReady) RegentColors.Success else chapter.key,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Android scans your zkTLS proof payload locally to block any IBAN, card number, session cookie, or raw HTML before hashing proofCommitment = sha256(proofPayload).",
                    style = RegentType.Caption,
                    color = RegentColors.TextMuted,
                )
                Spacer(Modifier.height(10.dp))

                if (session.isLocalSimulation) {
                    RegentPrimaryButton(
                        text = if (proofBusy) "Verifying Sandbox Proof…" else "Generate & Verify Sandbox zkTLS Proof",
                        icon = Icons.Rounded.VerifiedUser,
                        enabled = !proofBusy,
                        onClick = { onVerifyLocalProof(true) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Or paste a custom proof JSON below to test local banking-PII blocking:",
                        style = RegentType.Caption,
                        color = RegentColors.TextMuted,
                    )
                    Spacer(Modifier.height(6.dp))
                }

                AztecCompactField(
                    value = rawProofInput,
                    onValueChange = onRawProofChange,
                    placeholder = "Paste redacted zkTLS proof JSON (never raw HTML or cookies)",
                    singleLine = false,
                )
                Spacer(Modifier.height(8.dp))
                AztecCompactField(
                    value = nullifierInput,
                    onValueChange = onNullifierChange,
                    placeholder = "Nullifier hash (sha256:<64-lowercase-hex>)",
                )
                Spacer(Modifier.height(8.dp))
                RegentSecondaryButton(
                    text = if (proofBusy) "Verifying…" else "Verify Pasted Proof Locally",
                    icon = Icons.Rounded.VerifiedUser,
                    enabled = !proofBusy && rawProofInput.isNotBlank() && nullifierInput.isNotBlank(),
                    onClick = { onVerifyLocalProof(false) },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (proofErrors.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(RegentColors.Error.copy(alpha = 0.12f))
                            .padding(10.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        proofErrors.forEach { reason ->
                            Text(text = "• $reason", style = RegentType.Caption, color = RegentColors.Error)
                        }
                    }
                }

                verifiedProof?.let { verified ->
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(RegentColors.Success.copy(alpha = 0.12f))
                            .padding(10.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        verified.checksPassed.forEach { check ->
                            Text(text = "✓ $check", style = RegentType.Caption, color = RegentColors.Success)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    AztecCopyableDigestRow(
                        label = "Proof Commitment",
                        fullValue = verified.submission.proofCommitment,
                        onCopy = {
                            clipboard.setText(AnnotatedString(verified.submission.proofCommitment))
                            onCopyValue("Proof Commitment", verified.submission.proofCommitment)
                        },
                    )
                    AztecCopyableDigestRow(
                        label = "ApprovalBindingV3 Artifact SHA-256",
                        fullValue = verified.artifactOrArgsSha256,
                        onCopy = {
                            clipboard.setText(AnnotatedString(verified.artifactOrArgsSha256))
                            onCopyValue("Artifact SHA-256", verified.artifactOrArgsSha256)
                        },
                    )
                }
            }

            // STEP 4: Submit Redacted Proof & Co-Sign via ApprovalBindingV3
            RegentCard(
                borderColor = if (verifiedProof != null) chapter.key.copy(alpha = 0.5f) else RegentColors.Border,
            ) {
                RegentSectionEyebrow(text = "Step 4 · Co-Sign with ApprovalBindingV3", accent = chapter.key)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (session.isLocalSimulation) {
                        "Opens the biometric ApprovalBindingV3 sheet with StrongBox / Android Keystore ECDSA P-256 signing (preview walkthrough — zero real funds moved)."
                    } else {
                        "Submits only the redacted proof commitment over HMAC-signed LAN/Tailscale to $desktopName, then prompts hardware biometrics to co-sign the Aztec shielded note."
                    },
                    style = RegentType.Caption,
                    color = RegentColors.TextMuted,
                )
                Spacer(Modifier.height(12.dp))
                RegentPrimaryButton(
                    text = if (proofBusy) {
                        "Submitting to $desktopName…"
                    } else if (session.isLocalSimulation) {
                        "Review & Co-Sign Sandbox Approval"
                    } else {
                        "Submit Proof & Co-Sign on $desktopName"
                    },
                    icon = Icons.Rounded.Fingerprint,
                    enabled = !proofBusy && verifiedProof != null && (session.isLocalSimulation || !isLocalOnly),
                    onClick = onSubmitProofForApproval,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun AztecCompactField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    val chapter = LocalRegentChapter.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (singleLine) 48.dp else 76.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(RegentColors.Bg)
            .border(1.dp, RegentColors.Border, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = RegentType.Body14,
                color = RegentColors.TextSubtle,
                maxLines = if (singleLine) 1 else 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 4,
            textStyle = RegentType.Body14.copy(
                color = RegentColors.Prose,
                textDirection = TextDirection.Content,
            ),
            cursorBrush = SolidColor(chapter.key),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AztecCopyableDigestRow(
    label: String,
    fullValue: String,
    onCopy: () -> Unit,
) {
    val shortValue = remember(fullValue) {
        if (fullValue.length <= 24) fullValue else "${fullValue.take(15)}…${fullValue.takeLast(6)}"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onCopy),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = RegentType.Caption, color = RegentColors.TextMuted)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = shortValue,
                    style = RegentType.MonoSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onCopy, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "Copy $label",
                tint = RegentColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

internal fun parseMinorUnits(raw: String): Int? {
    val clean = raw.trim().replace(',', '.')
    if (clean.isEmpty()) return null
    val parts = clean.split('.')
    if (parts.size > 2) return null
    val whole = parts[0].ifEmpty { "0" }.toLongOrNull() ?: return null
    if (whole < 0L || whole > 100_000L) return null
    val fracStr = parts.getOrNull(1).orEmpty()
    if (fracStr.length > 2 || fracStr.any { !it.isDigit() }) return null
    val cents = fracStr.padEnd(2, '0').toLongOrNull() ?: return null
    val minor = whole * 100L + cents
    return minor.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt()
}
