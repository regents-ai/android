package com.regentslabs.mobile.ui.features.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.data.network.DiscoveredCloakService
import androidx.compose.ui.graphics.Color
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.YukonMineralCard
import com.regentslabs.mobile.ui.components.YukonTriangleNodes
import com.regentslabs.mobile.ui.theme.YukonTileTone
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType

/**
 * Optional, dismissible onboarding card guiding users to connect all 3 surfaces:
 * Android Phone (Regents Mobile), Cloak Desktop (Mac/Windows/Linux), and regents.sh Web.
 * Exact 1:1 parity with iOS Build 24 `RegentTrioSetupCard` (`RegentTrioSetupView.swift`).
 */
@Composable
fun RegentTrioSetupCard(
    isSignedIn: Boolean,
    hasLocalModelInstalled: Boolean,
    pairedCloak: CloakPairedDevice?,
    account: RegentsAccountSummary,
    discoveredCloakServices: List<DiscoveredCloakService>,
    dismissed: Boolean,
    compact: Boolean = false,
    onOpenTrioGuide: () -> Unit,
    onOpenScanner: () -> Unit,
    onDismissCard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chapter = LocalRegentChapter.current
    val phoneReady = isSignedIn || hasLocalModelInstalled
    val desktopPaired = pairedCloak?.confirmed == true
    val webLinked = account.pairedDevices.any { it.kind.equals("web", ignoreCase = true) }
    val shouldShow = !dismissed && (!desktopPaired || !webLinked || !isSignedIn)

    if (!shouldShow) return

    val connectedCount = (if (phoneReady) 1 else 0) + (if (desktopPaired) 1 else 0) + (if (webLinked) 1 else 0)
    val nearbyName = discoveredCloakServices.firstOrNull()?.let { it.txt?.deviceName?.takeIf(String::isNotBlank) ?: it.serviceName }
    val primaryCtaTitle = when {
        !desktopPaired && nearbyName != null -> "Pair $nearbyName"
        !desktopPaired -> "Pair Cloak Desktop"
        !isSignedIn -> "Sign In on Android"
        else -> "Connect regents.sh Web"
    }
    val primaryCtaIcon = when {
        !desktopPaired -> Icons.Rounded.Devices
        !isSignedIn -> Icons.Rounded.Person
        else -> Icons.Rounded.QrCodeScanner
    }

    // Royal Indigo Yukon mineral card with 3-vertex Trio network motif
    YukonMineralCard(
        tone = YukonTileTone.ROYAL_INDIGO,
        contentPadding = PaddingValues(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Trio Companion · $connectedCount/3",
                            style = RegentType.EyebrowSmall,
                            color = RegentColors.MineralInkSecondary,
                        )
                    }
                    Text(
                        text = "Connect Phone, Desktop & Web",
                        style = RegentType.DisplayItem,
                        color = RegentColors.MineralInkPrimary,
                    )
                    Text(
                        text = if (compact) {
                            "Pair Cloak Desktop and regents.sh to share local models, chats, and biometric approvals. Optional."
                        } else {
                            "Pair Cloak Desktop (Mac, Windows, or Linux) and regents.sh so your local models, private chats, and biometric approvals work across all three. Optional — skip anytime."
                        },
                        style = RegentType.Caption,
                        color = RegentColors.MineralInkSecondary,
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(RegentColors.MineralControlFill)
                            .semantics {
                                contentDescription = "Dismiss setup guide"
                                role = Role.Button
                            }
                            .clickable(onClick = onDismissCard),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = RegentColors.MineralInkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    YukonTriangleNodes(size = 24.dp)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TrioStepPill(title = "Android", connected = phoneReady, onMineral = true)
                TrioStepPill(title = "Cloak", connected = desktopPaired, onMineral = true)
                TrioStepPill(title = "Web", connected = webLinked, onMineral = true)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = onOpenTrioGuide)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = primaryCtaIcon,
                        contentDescription = null,
                        tint = Color(0xFF170B60),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = primaryCtaTitle,
                        style = RegentType.SemiBold.copy(fontSize = 13.sp),
                        color = Color(0xFF170B60),
                        maxLines = 1,
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(RegentColors.MineralControlFill)
                        .clickable(onClick = onOpenScanner)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Scan QR",
                        style = RegentType.SemiBold.copy(fontSize = 13.sp),
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrioStepPill(
    title: String,
    connected: Boolean,
    onMineral: Boolean = false,
) {
    val bg = when {
        onMineral && connected -> Color.White.copy(alpha = 0.22f)
        onMineral -> RegentColors.MineralControlFill
        connected -> RegentColors.Success.copy(alpha = RegentColors.TintFillAlpha)
        else -> RegentColors.Track
    }
    val iconTint = when {
        onMineral && connected -> RegentColors.FrontierSparkStatic
        onMineral -> RegentColors.MineralInkMuted
        connected -> RegentColors.Success
        else -> RegentColors.TextMuted
    }
    val textTint = when {
        onMineral && connected -> Color.White
        onMineral -> RegentColors.MineralInkSecondary
        connected -> RegentColors.Chrome
        else -> RegentColors.TextMuted
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = if (connected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = title,
            style = RegentType.MonoSmall.copy(fontSize = 11.sp),
            color = textTint,
            maxLines = 1,
        )
    }
}

/**
 * Guided, optional 3-step setup sheet connecting Android Phone + Cloak Desktop + regents.sh Web.
 * Exact 1:1 parity with iOS Build 24 `RegentTrioConnectSheet` (`RegentTrioSetupView.swift`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegentTrioConnectSheet(
    isSignedIn: Boolean,
    smartAccountAddress: String?,
    hasLocalModelInstalled: Boolean,
    pairedCloak: CloakPairedDevice?,
    pairedCloakDevices: List<CloakPairedDevice> = listOfNotNull(pairedCloak),
    account: RegentsAccountSummary,
    discoveredCloakServices: List<DiscoveredCloakService>,
    dismissedCard: Boolean,
    onStartLanDiscovery: () -> Unit,
    onSelectDiscoveredService: (DiscoveredCloakService) -> Unit = {},
    onOpenScanner: () -> Unit,
    onOpenControlDeck: () -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSetDismissedCard: (Boolean) -> Unit,
    onOpenHelp: () -> Unit,
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val phoneReady = isSignedIn || hasLocalModelInstalled
    val desktopPaired = pairedCloak?.confirmed == true
    val webLinked = account.pairedDevices.any { it.kind.equals("web", ignoreCase = true) }

    LaunchedEffect(Unit) {
        onStartLanDiscovery()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            RegentSheetToolbar(
                title = "Connect Devices",
                dismissLabel = "Done",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )

            LazyColumn(
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                // Intro summary
                item {
                    RegentCard {
                        Text(
                            text = "Use Regents Mobile standalone, or link Cloak Desktop and regents.sh whenever you want shared local models, chats, and biometric approvals.",
                            style = RegentType.Body14,
                            color = RegentColors.TextMuted,
                        )
                    }
                }

                // Step 1: Cloak Desktop
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegentSectionEyebrow("1 · Pair Cloak Desktop (Mac, Windows & Linux)", accent = chapter.key)
                        RegentCard {
                            val confirmedCloak = pairedCloak?.takeIf { it.confirmed }
                            TrioStatusHeader(
                                title = if (confirmedCloak != null) {
                                    "Paired with ${confirmedCloak.deviceName}"
                                } else {
                                    "Not paired yet"
                                },
                                detail = if (confirmedCloak != null) {
                                    "Connected via ${confirmedCloak.resolvedPlatform.shortLabel} · ${confirmedCloak.activeTransport}. Stream larger desktop models, hand off chats, and co-sign with biometrics."
                                } else {
                                    "Run larger local models on your computer from this Android phone over Wi-Fi or Tailscale, share approved folders, and back up your .cloakvault."
                                },
                                connected = confirmedCloak != null,
                            )

                            val pairedFps = pairedCloakDevices.mapNotNull { it.fingerprint?.trim()?.lowercase() }.toSet()
                            val nearbyUnpaired = discoveredCloakServices.filter { peer ->
                                val fp = peer.txt?.fingerprint?.trim()?.lowercase()
                                fp == null || fp !in pairedFps
                            }

                            if (!desktopPaired) {
                                if (discoveredCloakServices.isNotEmpty()) {
                                    Spacer(Modifier.height(10.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        discoveredCloakServices.take(4).forEach { peer ->
                                            val peerLabel = peer.txt?.deviceName?.takeIf(String::isNotBlank) ?: peer.serviceName
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(RegentColors.Success.copy(alpha = RegentColors.TintFillAlpha))
                                                    .clickable {
                                                        onDismiss()
                                                        onSelectDiscoveredService(peer)
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Wifi,
                                                    contentDescription = null,
                                                    tint = RegentColors.Success,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Found on Wi-Fi: $peerLabel",
                                                        style = RegentType.Medium.copy(fontSize = 13.sp),
                                                        color = RegentColors.Chrome,
                                                    )
                                                    Text(
                                                        text = "Tap to pair · ${peer.endpointUrl}",
                                                        style = RegentType.MonoSmall,
                                                        color = RegentColors.TextMuted,
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Rounded.ChevronRight,
                                                    contentDescription = null,
                                                    tint = RegentColors.Success,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TrioNumberedStep(1, "Open Cloak on your Mac, Windows PC, or Linux desktop (regents.sh/cloak).")
                                    TrioNumberedStep(2, "Click Pair Mobile in Cloak’s top bar (or Settings → Mobile Companion) to show the QR code.")
                                    TrioNumberedStep(3, "Tap Scan Cloak Desktop QR below, then click Allow Device on your desktop.")
                                }

                                Spacer(Modifier.height(12.dp))
                                RegentPrimaryButton(
                                    text = "Scan Cloak Desktop QR",
                                    icon = Icons.Rounded.QrCodeScanner,
                                    onClick = {
                                        onDismiss()
                                        onOpenScanner()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        onClick = {
                                            onDismiss()
                                            onOpenControlDeck()
                                        },
                                    ) {
                                        Text("Open Control Deck", style = RegentType.Medium.copy(fontSize = 13.sp), color = chapter.key)
                                    }
                                    TextButton(onClick = { onOpenUrl("https://regents.sh/cloak") }) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("Get Cloak", style = RegentType.Medium.copy(fontSize = 13.sp), color = RegentColors.Chrome)
                                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = RegentColors.TextMuted, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            } else {
                                if (nearbyUnpaired.isNotEmpty() && pairedCloakDevices.size < CloakPairedDevice.MAX_PAIRED_DEVICES) {
                                    Spacer(Modifier.height(10.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        nearbyUnpaired.take(3).forEach { peer ->
                                            val peerLabel = peer.txt?.deviceName?.takeIf(String::isNotBlank) ?: peer.serviceName
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(RegentColors.Success.copy(alpha = RegentColors.TintFillAlpha))
                                                    .clickable {
                                                        onDismiss()
                                                        onSelectDiscoveredService(peer)
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Wifi,
                                                    contentDescription = null,
                                                    tint = RegentColors.Success,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Add nearby desktop: $peerLabel",
                                                        style = RegentType.Medium.copy(fontSize = 13.sp),
                                                        color = RegentColors.Chrome,
                                                    )
                                                    Text(
                                                        text = "Tap to pair (${pairedCloakDevices.size}/${CloakPairedDevice.MAX_PAIRED_DEVICES} paired)",
                                                        style = RegentType.MonoSmall,
                                                        color = RegentColors.TextMuted,
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Rounded.ChevronRight,
                                                    contentDescription = null,
                                                    tint = RegentColors.Success,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                RegentSecondaryButton(
                                    text = "Open Control Deck",
                                    icon = Icons.Rounded.Computer,
                                    onClick = {
                                        onDismiss()
                                        onOpenControlDeck()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                // Step 2: regents.sh Web App
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegentSectionEyebrow("2 · Link regents.sh Web App", accent = chapter.key)
                        RegentCard {
                            TrioStatusHeader(
                                title = if (webLinked) "Linked to regents.sh" else "Optional web sign-in",
                                detail = if (webLinked) {
                                    "Your browser session is linked. You can approve new web sign-ins anytime with biometrics."
                                } else {
                                    "Sign into regents.sh on desktop without typing passwords — approve the QR challenge with biometrics so your keys stay on this phone."
                                },
                                connected = webLinked,
                            )

                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TrioNumberedStep(1, "Open regents.sh/account in your desktop browser and choose Sign in with Mobile QR.")
                                TrioNumberedStep(2, "Tap Scan regents.sh Sign-In QR below and slide with biometrics to approve.")
                            }

                            Spacer(Modifier.height(12.dp))
                            if (isSignedIn) {
                                RegentSecondaryButton(
                                    text = "Scan regents.sh Sign-In QR",
                                    icon = Icons.Rounded.QrCodeScanner,
                                    onClick = {
                                        onDismiss()
                                        onOpenScanner()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                RegentSecondaryButton(
                                    text = "Sign In on Android First",
                                    icon = Icons.Rounded.Person,
                                    onClick = {
                                        onDismiss()
                                        onOpenSignIn()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            Spacer(Modifier.height(4.dp))
                            TextButton(onClick = { onOpenUrl("https://regents.sh/account") }) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.Language, null, tint = chapter.key, modifier = Modifier.size(16.dp))
                                    Text("Open regents.sh/account", style = RegentType.Medium.copy(fontSize = 13.sp), color = chapter.key)
                                }
                            }
                        }
                    }
                }

                // Step 3: This Phone
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegentSectionEyebrow("3 · This Android Phone (Regents Mobile)", accent = chapter.key)
                        RegentCard {
                            val shortAddr = EvmAddress.parse(smartAccountAddress)?.shortened ?: "Base Ready"
                            TrioStatusHeader(
                                title = if (isSignedIn) "Signed in · $shortAddr" else "Using offline / guest mode",
                                detail = if (hasLocalModelInstalled) {
                                    "On-device local model weights are installed for 100% offline Airplane Mode chat."
                                } else {
                                    "You can chat offline anytime by downloading Gemma 3 local weights in Settings (8 GB+ RAM recommended)."
                                },
                                connected = phoneReady,
                            )

                            if (!isSignedIn || !hasLocalModelInstalled) {
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (!isSignedIn) {
                                        RegentPrimaryButton(
                                            text = "Sign In",
                                            onClick = {
                                                onDismiss()
                                                onOpenSignIn()
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (!hasLocalModelInstalled) {
                                        RegentSecondaryButton(
                                            text = "Download Local Model",
                                            icon = Icons.Rounded.Download,
                                            onClick = {
                                                onDismiss()
                                                onOpenSettings()
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Footer toggle & reassurance
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegentCard {
                            if (dismissedCard) {
                                TextButton(
                                    onClick = { onSetDismissedCard(false) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Show setup card on Chat again",
                                        style = RegentType.Medium.copy(fontSize = 14.sp),
                                        color = chapter.key,
                                    )
                                }
                            } else {
                                TextButton(
                                    onClick = {
                                        onSetDismissedCard(true)
                                        onDismiss()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Skip for now — hide onboarding card",
                                        style = RegentType.Medium.copy(fontSize = 14.sp),
                                        color = RegentColors.TextMuted,
                                    )
                                }
                            }
                        }
                        Text(
                            text = "None of these connections are required. You can reopen this guide anytime from Control Deck, Settings, or the ? Help menu.",
                            style = RegentType.Caption,
                            color = RegentColors.TextMuted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrioStatusHeader(
    title: String,
    detail: String,
    connected: Boolean,
) {
    val chapter = LocalRegentChapter.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (connected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (connected) RegentColors.Success else chapter.key,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = title,
                style = RegentType.SemiBold.copy(fontSize = 14.sp),
                color = RegentColors.Chrome,
            )
        }
        Text(
            text = detail,
            style = RegentType.Body14,
            color = RegentColors.TextMuted,
        )
    }
}

@Composable
private fun TrioNumberedStep(
    number: Int,
    text: String,
) {
    val chapter = LocalRegentChapter.current
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "$number.",
            style = RegentType.MonoSmall,
            color = chapter.key,
            modifier = Modifier.width(18.dp),
        )
        Text(
            text = text,
            style = RegentType.Body14,
            color = RegentColors.Prose,
            modifier = Modifier.weight(1f),
        )
    }
}
