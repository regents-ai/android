package com.regentslabs.mobile.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Hold-to-confirm destructive action pill matching iOS 3.0 `RegentHoldToConfirmButton`:
 * - Press and hold for `holdDurationMs` (default 1400ms) while GPU `scaleX` fill sweeps across
 * - Haptic tick on press start + confirmation LongPress haptic when filled
 * - Releasing early smoothly cancels back to 0
 * - Automatic direct-tap fallback when Reduce Motion or TalkBack is enabled
 */
@Composable
fun RegentHoldToConfirmButton(
    label: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    holdDurationMs: Int = 1400,
    tint: Color = RegentColors.Error,
    enabled: Boolean = true,
) {
    val reduceMotion = LocalReduceMotion.current
    val context = LocalContext.current
    val talkBackEnabledState = remember(context) {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        mutableStateOf(am?.isTouchExplorationEnabled == true)
    }
    androidx.compose.runtime.DisposableEffect(context) {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled ->
            talkBackEnabledState.value = enabled
        }
        am?.addTouchExplorationStateChangeListener(listener)
        onDispose { am?.removeTouchExplorationStateChangeListener(listener) }
    }
    val talkBackEnabled = talkBackEnabledState.value
    val currentOnConfirm by rememberUpdatedState(onConfirm)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    if (reduceMotion || talkBackEnabled) {
        RegentSecondaryButton(
            text = label,
            enabled = enabled,
            onClick = { currentOnConfirm() },
            borderColor = tint.copy(alpha = 0.45f),
            textColor = tint,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }

    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val fillProgress = remember { Animatable(0f) }
    var isHolding by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RegentDimens.ButtonMinHeight)
            .clip(CircleShape)
            .background(RegentColors.Surface)
            .border(1.dp, tint.copy(alpha = if (isHolding) 0.8f else 0.4f), CircleShape)
            .semantics {
                contentDescription = "$label (press and hold)"
                role = Role.Button
                // M6: Expose accessible click action for Switch Access & Voice Access users.
                onClick(label = label) {
                    if (enabled) {
                        currentOnConfirm()
                        true
                    } else {
                        false
                    }
                }
            }
            .pointerInput(enabled, holdDurationMs) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        isHolding = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val job = scope.launch {
                            try {
                                fillProgress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(durationMillis = holdDurationMs, easing = LinearEasing),
                                )
                                if (fillProgress.value >= 0.99f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    currentOnConfirm()
                                }
                            } catch (_: CancellationException) {
                                // Cancelled because finger lifted early
                            }
                        }
                        tryAwaitRelease()
                        isHolding = false
                        if (job.isActive) {
                            job.cancel()
                        }
                        scope.launch {
                            fillProgress.animateTo(0f, tween(durationMillis = 180, easing = FastOutSlowInEasing))
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        // GPU-composited hold fill sweep (RTL-aware)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(if (isRtl) 1f else 0f, 0.5f)
                    scaleX = fillProgress.value
                }
                .background(tint.copy(alpha = 0.24f)),
        )

        Text(
            text = if (isHolding) "Keep holding…" else label,
            style = RegentType.Medium,
            color = if (enabled) tint else RegentColors.TextSubtle,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

/**
 * Horizontal quick-amount pill bar (`$5`, `$10`, `$25`, `$50`, optional `Max`) matching iOS `RegentQuickAmountBar`.
 */
@Composable
fun RegentQuickAmountBar(
    presets: List<String> = listOf("5.00", "10.00", "25.00", "50.00"),
    selectedAmount: String,
    maxBalance: BaseUSDC? = null,
    accent: Color = LocalRegentChapter.current.key,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        presets.forEach { preset ->
            val cleanSelected = selectedAmount.trim().removePrefix("$")
            val isSelected = cleanSelected == preset || cleanSelected == preset.removeSuffix(".00")
            val display = if (preset.endsWith(".00")) "$${preset.removeSuffix(".00")}" else "$$preset"
            QuickAmountPill(
                label = display,
                selected = isSelected,
                accent = accent,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(preset)
                },
            )
        }
        if (maxBalance != null && maxBalance.isPositive) {
            val maxStr = maxBalance.formattedDollars(includeSymbol = false)
            QuickAmountPill(
                label = "Max",
                selected = selectedAmount.trim() == maxStr,
                accent = RegentColors.Success,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(maxStr)
                },
            )
        }
    }
}

@Composable
private fun QuickAmountPill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) accent.copy(alpha = 0.22f) else RegentColors.Bg)
            .border(
                width = 1.dp,
                color = if (selected) accent.copy(alpha = 0.65f) else RegentColors.Border,
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = RegentType.Caption,
            color = if (selected) accent else RegentColors.Prose,
            maxLines = 1,
        )
    }
}

/**
 * Compact 3-bar GPU `scaleY` animated pulse + live `tok/s` readout matching iOS `LiveTokenPulseView`.
 * Runs ONLY while actively streaming; immediately unmounts its transition when streaming completes,
 * and collapses to a static dot when Reduce Motion is enabled.
 */
@Composable
fun LiveTokenPulseView(
    tokensPerSecond: Double?,
    label: String = "Streaming",
    accent: Color = LocalRegentChapter.current.key,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (reduceMotion) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
        } else {
            val transition = rememberInfiniteTransition(label = "liveTokenPulse")
            val bar1 by transition.animateFloat(
                initialValue = 0.35f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "bar1",
            )
            val bar2 by transition.animateFloat(
                initialValue = 0.95f,
                targetValue = 0.3f,
                animationSpec = infiniteRepeatable(tween(360, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "bar2",
            )
            val bar3 by transition.animateFloat(
                initialValue = 0.45f,
                targetValue = 0.9f,
                animationSpec = infiniteRepeatable(tween(480, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "bar3",
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(14.dp),
            ) {
                listOf(bar1, bar2, bar3).forEach { scale ->
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(14.dp)
                            .graphicsLayer { scaleY = scale }
                            .clip(CircleShape)
                            .background(accent),
                    )
                }
            }
        }

        val speedText = tokensPerSecond
            ?.takeIf { it.isFinite() && it > 0.2 }
            ?.let { String.format(Locale.US, "%.1f tok/s", it) }

        Text(
            text = if (speedText != null) "$label · $speedText" else label,
            style = RegentType.Caption,
            color = accent,
            maxLines = 1,
        )
    }
}
