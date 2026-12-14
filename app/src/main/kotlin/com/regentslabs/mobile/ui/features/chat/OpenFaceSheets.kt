package com.regentslabs.mobile.ui.features.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakOpenFaceProvenance
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.OpenFaceDiscoverModel
import com.regentslabs.mobile.core.model.OpenFaceDiscoverQuantOption
import com.regentslabs.mobile.core.model.OpenFaceDiscoverResponse
import com.regentslabs.mobile.core.network.CloakCompanionClient
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentMetricRow
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import java.util.Locale

/**
 * Full provenance, cryptographic verification, and paired-desktop hardware-fit detail sheet
 * for any installed Cloak Mesh model (Android Cycle 3 Phase 2C).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloakMeshModelDetailSheet(
    model: CloakMeshModel,
    pairedCloak: CloakPairedDevice?,
    isSelected: Boolean,
    onSelectModel: (String) -> Unit,
    onCopyValue: (label: String, value: String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val desktopName = pairedCloak?.deviceName ?: "Cloak Desktop"
    val desktopShort = pairedCloak?.resolvedPlatform?.shortLabel ?: "Desktop"
    val badgeSpec = remember(model) { resolveCloakMeshPrimaryBadge(model) }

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
                title = "Desktop Model Details",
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
                item {
                    RegentCard {
                        RegentSectionEyebrow(text = "Paired desktop · $desktopName", accent = chapter.key)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = model.name.ifBlank { model.id },
                            style = RegentType.Title.copy(textDirection = TextDirection.Content),
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isSelected) {
                                RegentStatusPill(
                                    label = "Selected",
                                    color = chapter.key,
                                    leadingIcon = Icons.Rounded.Check,
                                )
                            }
                            if (model.loaded) {
                                RegentStatusPill(
                                    label = "Loaded on $desktopShort",
                                    color = RegentColors.Success,
                                    leadingIcon = Icons.Rounded.Memory,
                                )
                            }
                            if (model.pinned) {
                                RegentStatusPill(label = "Pinned", color = chapter.key)
                            }
                            if (badgeSpec != null) {
                                val (badgeColor, badgeIcon) = when (badgeSpec.tone) {
                                    CloakMeshBadgeTone.WARNING -> RegentColors.Warning to Icons.Rounded.WarningAmber
                                    CloakMeshBadgeTone.VERIFIED -> RegentColors.Success to Icons.Rounded.VerifiedUser
                                    CloakMeshBadgeTone.LOADED -> RegentColors.Success to Icons.Rounded.Memory
                                    CloakMeshBadgeTone.MIRROR -> RegentColors.TextMuted to Icons.Rounded.Public
                                    CloakMeshBadgeTone.NEUTRAL -> RegentColors.TextMuted to Icons.Rounded.Info
                                }
                                RegentStatusPill(
                                    label = badgeSpec.label,
                                    color = badgeColor,
                                    leadingIcon = badgeIcon,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        RegentMetricRow("Model ID", model.id, mono = true)
                        if (model.family.isNotBlank()) RegentMetricRow("Family", model.family)
                        if (model.quant.isNotBlank()) RegentMetricRow("Quantization", model.quant, mono = true)
                        if (model.sizeBytes > 0L) {
                            RegentMetricRow("Weight size", formatBytesGb(model.sizeBytes), mono = true)
                        }
                        model.sanitizedContextWindow?.let { ctx ->
                            RegentMetricRow("Context window", "${ctx / 1024}K tokens", mono = true)
                        }
                        model.sanitizedTokPerSec?.let { tps ->
                            RegentMetricRow("Desktop speed", "${"%.1f".format(Locale.US, tps)} tok/s", mono = true)
                        }
                        if (model.capabilities.isNotEmpty()) {
                            RegentMetricRow("Capabilities", model.capabilities.joinToString(" · "))
                        }
                        model.sourceKind?.trim()?.takeIf { it.isNotEmpty() }?.let { src ->
                            RegentMetricRow("Source", src, mono = true)
                        }
                    }
                }

                model.hardwareFit?.let { fit ->
                    item {
                        val fitColor = when (fit.normalizedStatus) {
                            "optimal", "fits" -> RegentColors.Success
                            "tight" -> RegentColors.Warning
                            "too_large" -> RegentColors.Error
                            else -> RegentColors.TextMuted
                        }
                        RegentCard(borderColor = fitColor.copy(alpha = 0.35f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RegentSectionEyebrow(
                                    text = "Desktop Hardware Fit",
                                    accent = fitColor,
                                    modifier = Modifier.weight(1f),
                                )
                                fit.compactFitLabel(desktopShort)?.let { lbl ->
                                    RegentStatusPill(
                                        label = lbl,
                                        color = fitColor,
                                        leadingIcon = Icons.Rounded.Computer,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Assessed strictly against $desktopName RAM/VRAM — never your phone's memory.",
                                style = RegentType.Caption,
                                color = RegentColors.TextMuted,
                            )
                            Spacer(Modifier.height(8.dp))
                            fit.desktopHardwareLabel?.trim()?.takeIf { it.isNotEmpty() }?.let { hw ->
                                RegentMetricRow("Desktop hardware", hw)
                            }
                            fit.recommendedQuant?.trim()?.takeIf { it.isNotEmpty() }?.let { rq ->
                                RegentMetricRow("Recommended quant", rq, mono = true)
                            }
                            fit.sanitizedEstimatedMemoryBytes?.takeIf { it > 0L }?.let { est ->
                                RegentMetricRow("Estimated RAM/VRAM", formatBytesGb(est), mono = true)
                            }
                            fit.selectiveQuantInclude?.trim()?.takeIf { it.isNotEmpty() }?.let { glob ->
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    RegentMetricRow("Selective include", glob, mono = true)
                                }
                            }
                        }
                    }
                }

                model.openface?.let { prov ->
                    item {
                        OpenFaceProvenanceCard(
                            provenance = prov,
                            verifiedChecks = model.verifiedChecks,
                            onCopyValue = onCopyValue,
                        )
                    }
                }

                item {
                    RegentPrimaryButton(
                        text = if (isSelected) "Active on $desktopName" else "Use on $desktopName",
                        icon = if (isSelected) Icons.Rounded.Check else Icons.Rounded.Computer,
                        enabled = !isSelected,
                        onClick = {
                            onSelectModel(model.id)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun OpenFaceProvenanceCard(
    provenance: CloakOpenFaceProvenance,
    verifiedChecks: List<String>,
    onCopyValue: (label: String, value: String) -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val caution = provenance.hasSecurityCaution
    val borderColor = if (caution) RegentColors.Warning.copy(alpha = 0.55f) else RegentColors.Border

    RegentCard(borderColor = borderColor) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RegentSectionEyebrow(
                text = "OpenFace Provenance",
                accent = if (caution) RegentColors.Warning else chapter.key,
                modifier = Modifier.weight(1f),
            )
            RegentStatusPill(
                label = openFaceTrustLabel(provenance),
                color = if (caution) RegentColors.Warning else if (isOpenFaceVerified(provenance)) RegentColors.Success else RegentColors.TextMuted,
                leadingIcon = if (caution) Icons.Rounded.WarningAmber else Icons.Rounded.VerifiedUser,
            )
        }
        if (caution) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Caution: ${provenance.securityCautionLabel ?: "Review trust state on desktop before running sensitive prompts."}",
                style = RegentType.Caption,
                color = RegentColors.Warning,
            )
        }
        Spacer(Modifier.height(8.dp))
        if (provenance.mirrorHost.isNotBlank()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                RegentMetricRow("Mirror host", provenance.mirrorHost, mono = true)
            }
        }
        if (provenance.revision.isNotBlank()) {
            CopyableHashRow(
                label = "Commit revision",
                fullValue = provenance.revision,
                displayValue = provenance.revision.take(12),
                onCopy = { onCopyValue("Commit revision", provenance.revision) },
            )
        }
        provenance.artifactId?.trim()?.takeIf { it.isNotEmpty() }?.let { art ->
            CopyableHashRow(
                label = "Artifact digest",
                fullValue = art,
                displayValue = if (art.length > 22) "${art.take(14)}…${art.takeLast(6)}" else art,
                onCopy = { onCopyValue("Artifact digest", art) },
            )
        }
        provenance.infohashV2?.trim()?.takeIf { it.isNotEmpty() }?.let { ih ->
            CopyableHashRow(
                label = "Infohash v2",
                fullValue = ih,
                displayValue = if (ih.length > 18) "${ih.take(10)}…${ih.takeLast(6)}" else ih,
                onCopy = { onCopyValue("Infohash v2", ih) },
            )
        }
        if (provenance.sanitizedVerifiedWitnessCount > 0) {
            RegentMetricRow(
                label = "Verified witnesses",
                value = provenance.sanitizedVerifiedWitnessCount.toString(),
                valueColor = RegentColors.Success,
                mono = true,
            )
        }
        provenance.transport.trim().takeIf { it.isNotEmpty() }?.let { tr ->
            RegentMetricRow("Transport", tr, mono = true)
        }
        if (verifiedChecks.isNotEmpty()) {
            RegentMetricRow("Checks", verifiedChecks.joinToString(", "))
        }
    }
}

@Composable
private fun CopyableHashRow(
    label: String,
    fullValue: String,
    displayValue: String,
    onCopy: () -> Unit,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = RegentType.Caption, color = RegentColors.TextMuted)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = displayValue,
                    style = RegentType.MonoSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(
            onClick = {
                clipboard.setText(AnnotatedString(fullValue))
                onCopy()
            },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "Copy $label",
                tint = RegentColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Desktop-proxied OpenFace discovery & review-first staging sheet (Android Cycle 3 Phase 2C,
 * 1:1 parity with iOS `OpenFaceDesktopBrowseSheet.swift`).
 *
 * Security & privacy invariants:
 * - Never contacts openface.co directly from Android; all requests proxy through the paired Cloak Desktop.
 * - Fail-closed when Android is in `LOCAL_ONLY` mode.
 * - Staging ONLY creates a review card on Cloak Desktop — never starts a phone download or auto-install.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenFaceDesktopBrowseSheet(
    pairedCloak: CloakPairedDevice?,
    connectionsPolicy: AllowedConnectionsPolicy,
    discoverResponse: OpenFaceDiscoverResponse?,
    isLoading: Boolean,
    errorMessage: String?,
    isUnsupported: Boolean,
    needsRebrowse: Boolean,
    stagingModelIds: Set<String>,
    stagedMessages: Map<String, String>,
    onSearch: (query: String, verifiedOnly: Boolean) -> Unit,
    onStageModel: (model: OpenFaceDiscoverModel, quantOption: OpenFaceDiscoverQuantOption?) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val reduceMotion = LocalReduceMotion.current
    val desktopName = pairedCloak?.deviceName ?: "Cloak Desktop"
    val desktopShort = pairedCloak?.resolvedPlatform?.shortLabel ?: "Desktop"
    val isLocalOnly = connectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY

    var query by remember { mutableStateOf("") }
    var verifiedOnly by remember { mutableStateOf(true) }
    val selectedQuantByModel = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(isLocalOnly, pairedCloak?.deviceId) {
        if (!isLocalOnly &&
            pairedCloak?.confirmed == true &&
            discoverResponse == null &&
            !isLoading &&
            !isUnsupported &&
            errorMessage == null
        ) {
            onSearch(query, verifiedOnly)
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
                title = "OpenFace on Desktop",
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
                item {
                    RegentCard {
                        RegentSectionEyebrow(text = "Desktop-proxied catalog", accent = chapter.key)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Browse verified OpenFace weights via $desktopName and stage a review card on desktop. Nothing downloads to your phone.",
                            style = RegentType.Caption,
                            color = RegentColors.TextMuted,
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            discoverResponse?.mirrorHost?.takeIf { it.isNotBlank() }?.let { host ->
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    RegentStatusPill(
                                        label = host,
                                        color = RegentColors.TextMuted,
                                        leadingIcon = Icons.Rounded.Public,
                                    )
                                }
                            }
                            discoverResponse?.desktopHardwareLabel?.takeIf { it.isNotBlank() }?.let { hw ->
                                RegentStatusPill(
                                    label = hw,
                                    color = chapter.key,
                                    leadingIcon = Icons.Rounded.Computer,
                                )
                            }
                            if (discoverResponse?.desktopTorActive == true) {
                                RegentStatusPill(
                                    label = "Desktop Tor active",
                                    color = RegentColors.Success,
                                    leadingIcon = Icons.Rounded.Lock,
                                )
                            }
                        }
                    }
                }

                if (isLocalOnly) {
                    item {
                        RegentCard(
                            borderColor = RegentColors.Warning.copy(alpha = 0.5f),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        ) {
                            RegentStatusPill(
                                label = "Blocked in Local-Only mode",
                                color = RegentColors.Warning,
                                leadingIcon = Icons.Rounded.Lock,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = CloakCompanionClient.OPENFACE_LOCAL_ONLY_BLOCKED_MESSAGE,
                                style = RegentType.Body14,
                                color = RegentColors.TextMuted,
                            )
                        }
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(RegentColors.Surface)
                                    .border(1.dp, RegentColors.Border, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = RegentColors.TextMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    if (query.isEmpty()) {
                                        Text(
                                            text = "Search OpenFace models (e.g. qwen, gemma, deepseek)",
                                            style = RegentType.Body14,
                                            color = RegentColors.TextSubtle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    BasicTextField(
                                        value = query,
                                        onValueChange = { query = it.take(120) },
                                        singleLine = true,
                                        textStyle = RegentType.Body14.copy(color = RegentColors.Prose),
                                        cursorBrush = SolidColor(chapter.key),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(
                                            onSearch = { onSearch(query, verifiedOnly) }
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (query.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            query = ""
                                            onSearch("", verifiedOnly)
                                        },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear search query",
                                            tint = RegentColors.TextMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RegentStatusPill(
                                    label = if (verifiedOnly) "Verified witnesses only" else "All OpenFace listings",
                                    color = if (verifiedOnly) RegentColors.Success else RegentColors.Warning,
                                    leadingIcon = if (verifiedOnly) Icons.Rounded.VerifiedUser else Icons.Rounded.Public,
                                    selected = verifiedOnly,
                                    stateDescription = if (verifiedOnly) "Verified only enabled" else "Showing unverified listings too",
                                    onClick = {
                                        val next = !verifiedOnly
                                        verifiedOnly = next
                                        onSearch(query, next)
                                    },
                                )
                                IconButton(
                                    onClick = { onSearch(query, verifiedOnly) },
                                    enabled = !isLoading,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Refresh OpenFace catalog",
                                        tint = chapter.key,
                                    )
                                }
                            }
                        }
                    }

                    if (needsRebrowse) {
                        item {
                            RegentCard(
                                borderColor = RegentColors.Warning.copy(alpha = 0.55f),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            ) {
                                RegentStatusPill(
                                    label = "Listing changed on OpenFace",
                                    color = RegentColors.Warning,
                                    leadingIcon = Icons.Rounded.WarningAmber,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "The upstream revision or manifest digest changed since you loaded this list. Refresh to review the latest digest before staging.",
                                    style = RegentType.Caption,
                                    color = RegentColors.TextMuted,
                                )
                                Spacer(Modifier.height(10.dp))
                                RegentSecondaryButton(
                                    text = "Refresh Listing",
                                    icon = Icons.Rounded.Refresh,
                                    onClick = { onSearch(query, verifiedOnly) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    if (isUnsupported) {
                        item {
                            RegentCard(
                                borderColor = RegentColors.Warning.copy(alpha = 0.45f),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            ) {
                                RegentStatusPill(
                                    label = "Desktop update required",
                                    color = RegentColors.Warning,
                                    leadingIcon = Icons.Rounded.Info,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = errorMessage ?: "Update Cloak Desktop to browse and stage OpenFace models from Android.",
                                    style = RegentType.Body14,
                                    color = RegentColors.TextMuted,
                                )
                            }
                        }
                    } else if (errorMessage != null) {
                        item {
                            RegentCard(
                                borderColor = RegentColors.Error.copy(alpha = 0.45f),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            ) {
                                Text(
                                    text = errorMessage,
                                    style = RegentType.Body14,
                                    color = RegentColors.Error,
                                )
                                Spacer(Modifier.height(10.dp))
                                RegentSecondaryButton(
                                    text = "Try Again",
                                    icon = Icons.Rounded.Refresh,
                                    onClick = { onSearch(query, verifiedOnly) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    if (isLoading && discoverResponse == null) {
                        item {
                            RegentCard(
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (!reduceMotion) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = chapter.key,
                                        )
                                    }
                                    Text(
                                        text = "Querying OpenFace catalog via $desktopName…",
                                        style = RegentType.Body14,
                                        color = RegentColors.TextMuted,
                                    )
                                }
                            }
                        }
                    } else if (discoverResponse != null && discoverResponse.models.isEmpty() && !isLoading) {
                        item {
                            RegentCard {
                                Text(
                                    text = "No matching OpenFace models found.",
                                    style = RegentType.SemiBold,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = if (verifiedOnly) {
                                        "Try broadening your search query or viewing all listings."
                                    } else {
                                        "Try a different model family or refresh from $desktopName."
                                    },
                                    style = RegentType.Caption,
                                    color = RegentColors.TextMuted,
                                )
                            }
                        }
                    } else if (discoverResponse != null) {
                        items(discoverResponse.models, key = { "${it.id}:${it.revision}" }) { model ->
                            val selectedQuantKey = selectedQuantByModel[model.id]
                                ?: model.availableQuants.firstOrNull {
                                    it.quant.equals(model.recommendedQuant, ignoreCase = true)
                                }?.optionKey
                                ?: model.availableQuants.firstOrNull()?.optionKey
                            val chosenQuant = model.availableQuants.firstOrNull { it.optionKey == selectedQuantKey }
                            val isStaging = model.id in stagingModelIds
                            val stagedMsg = stagedMessages[model.id]

                            OpenFaceDiscoverModelCard(
                                model = model,
                                chosenQuant = chosenQuant,
                                desktopName = desktopName,
                                desktopShort = desktopShort,
                                isStaging = isStaging,
                                stagedMessage = stagedMsg,
                                onSelectQuant = { opt -> selectedQuantByModel[model.id] = opt.optionKey },
                                onStage = { onStageModel(model, chosenQuant) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenFaceDiscoverModelCard(
    model: OpenFaceDiscoverModel,
    chosenQuant: OpenFaceDiscoverQuantOption?,
    desktopName: String,
    desktopShort: String,
    isStaging: Boolean,
    stagedMessage: String?,
    onSelectQuant: (OpenFaceDiscoverQuantOption) -> Unit,
    onStage: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val prov = model.openface
    val caution = prov.hasSecurityCaution

    RegentCard(
        borderColor = when {
            caution -> RegentColors.Warning.copy(alpha = 0.5f)
            stagedMessage != null || model.installedOnDesktop -> RegentColors.Success.copy(alpha = 0.45f)
            else -> RegentColors.Border
        },
    ) {
        Text(
            text = model.name.ifBlank { model.id },
            style = RegentType.SemiBold.copy(textDirection = TextDirection.Content),
        )
        Spacer(Modifier.height(4.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = "${model.repoId} · rev ${model.shortRevision}",
                style = RegentType.MonoSmall,
                color = RegentColors.TextSubtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RegentStatusPill(
                label = openFaceTrustLabel(prov),
                color = when {
                    caution -> RegentColors.Warning
                    isOpenFaceVerified(prov) -> RegentColors.Success
                    else -> RegentColors.TextMuted
                },
                leadingIcon = if (caution) Icons.Rounded.WarningAmber else Icons.Rounded.VerifiedUser,
            )
            if (model.installedOnDesktop) {
                RegentStatusPill(
                    label = "Installed on $desktopShort",
                    color = RegentColors.Success,
                    leadingIcon = Icons.Rounded.Check,
                )
            }
            val chosenFit = chosenQuant?.hardwareFit
            chosenFit?.compactFitLabel(desktopShort)?.let { fitLabel ->
                val fitTone = when (chosenFit.normalizedStatus) {
                    "optimal", "fits" -> RegentColors.Success
                    "tight" -> RegentColors.Warning
                    "too_large" -> RegentColors.Error
                    else -> RegentColors.TextMuted
                }
                RegentStatusPill(
                    label = fitLabel,
                    color = fitTone,
                    leadingIcon = Icons.Rounded.Computer,
                )
            }
        }

        if (model.availableQuants.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                model.availableQuants.forEach { option ->
                    val isPicked = option.optionKey == chosenQuant?.optionKey
                    val sizeText = if (option.sanitizedSizeBytes > 0L) " · ${formatBytesGb(option.sanitizedSizeBytes)}" else ""
                    RegentStatusPill(
                        label = "${option.quant}$sizeText",
                        color = if (isPicked) chapter.key else RegentColors.TextMuted,
                        leadingIcon = if (isPicked) Icons.Rounded.Check else null,
                        selected = isPicked,
                        stateDescription = if (isPicked) "Selected quantization" else null,
                        onClick = { onSelectQuant(option) },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        if (stagedMessage != null) {
            Text(
                text = stagedMessage,
                style = RegentType.Caption,
                color = RegentColors.Success,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else if (model.installedOnDesktop) {
            Text(
                text = "Already installed on $desktopName. Select it in Models to chat.",
                style = RegentType.Caption,
                color = RegentColors.TextMuted,
            )
        } else {
            RegentPrimaryButton(
                text = if (isStaging) {
                    "Staging on $desktopName…"
                } else {
                    "Stage on $desktopName for review"
                },
                icon = Icons.Rounded.Download,
                enabled = !isStaging,
                onClick = onStage,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun isOpenFaceVerified(provenance: CloakOpenFaceProvenance): Boolean =
    provenance.normalizedTrustState in setOf("verified_witness", "publisher_signed", "regents_curated")

private fun openFaceTrustLabel(provenance: CloakOpenFaceProvenance): String = when {
    provenance.hasSecurityCaution -> provenance.securityCautionLabel ?: "Caution"
    provenance.normalizedTrustState == "verified_witness" -> {
        val w = provenance.sanitizedVerifiedWitnessCount
        if (w > 0) "OpenFace · $w witness${if (w == 1) "" else "es"}" else "OpenFace Verified"
    }
    provenance.normalizedTrustState == "publisher_signed" -> "Publisher signed"
    provenance.normalizedTrustState == "regents_curated" -> "Curated"
    provenance.normalizedTrustState == "valid_unapproved_signer" -> "Unapproved signer · HTTPS"
    provenance.normalizedTrustState == "custom_mirror" -> "Custom mirror · HTTPS"
    provenance.normalizedTrustState == "unsigned" -> "Unsigned"
    else -> "Unverified"
}

private fun formatBytesGb(bytes: Long): String =
    "${"%.2f".format(Locale.US, bytes.coerceAtLeast(0L) / 1e9)} GB"
