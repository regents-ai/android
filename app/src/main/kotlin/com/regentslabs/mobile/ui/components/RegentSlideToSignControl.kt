package com.regentslabs.mobile.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Tactile Slide-to-Sign control matching Regents iOS 3.0 physics:
 * - 56dp pill track, 48dp circular thumb
 * - 1:1 horizontal finger tracking with 0.14x rubber-banding past track limits
 * - 4 rising haptic detents at 0.24 / 0.48 / 0.72 / 0.92 progress
 * - Commits at >= 0.84 progress (or flick gesture >= 0.62)
 * - Automatic direct-tap primary button fallback when Reduce Motion or TalkBack is active
 */
@Composable
fun RegentSlideToSignControl(
    label: String,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    isCompleted: Boolean = false,
) {
    val chapter = LocalRegentChapter.current
    val reduceMotion = LocalReduceMotion.current
    val context = LocalContext.current
    val talkBackEnabled = remember(context) {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        am?.isTouchExplorationEnabled == true
    }

    // Accessible fallback for Reduce Motion or TalkBack users.
    if (reduceMotion || talkBackEnabled) {
        RegentPrimaryButton(
            text = when {
                isCompleted -> "Confirmed"
                isLoading -> "Confirming…"
                else -> label
            },
            onClick = onCommit,
            enabled = enabled && !isLoading && !isCompleted,
            loading = isLoading,
            accentColor = chapter.key,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val thumbPx = with(density) { RegentDimens.SlideThumbSize.toPx() }
    val insetPx = with(density) { 4.dp.toPx() }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val maxOffsetPx = (trackWidthPx - thumbPx - insetPx * 2f).coerceAtLeast(1f)

    val thumbOffset = remember { Animatable(0f) }
    var lastDetentBucket by remember { mutableIntStateOf(-1) }
    var peakVelocityX by remember { mutableFloatStateOf(0f) }
    var committed by remember(isCompleted) { mutableStateOf(isCompleted) }

    val progress = (thumbOffset.value / maxOffsetPx).coerceIn(0f, 1f)
    val detents = remember { floatArrayOf(0.24f, 0.48f, 0.72f, 0.92f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(RegentDimens.SlideTrackHeight)
            .onSizeChanged { size -> trackWidthPx = size.width.toFloat() }
            .clip(CircleShape)
            .background(if (committed) RegentColors.PillDone else RegentColors.Track)
            .border(1.dp, if (committed) chapter.key.copy(alpha = 0.6f) else RegentColors.Border, CircleShape)
            .semantics {
                contentDescription = label
                role = Role.Button
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Fill progress trail
        Box(
            modifier = Modifier
                .fillMaxWidth(
                    fraction = if (committed || isLoading) 1f else (progress * 0.92f + 0.14f).coerceIn(0f, 1f),
                )
                .height(RegentDimens.SlideTrackHeight)
                .clip(CircleShape)
                .background(chapter.key.copy(alpha = if (committed) 0.28f else 0.16f * progress)),
        )

        // Centered prompt label fading out smoothly as the thumb travels
        Text(
            text = when {
                isCompleted || committed -> "Signed"
                isLoading -> "Submitting…"
                else -> label
            },
            style = RegentType.SemiBold,
            color = RegentColors.Chrome.copy(alpha = if (committed || isLoading) 0.95f else (1f - progress * 0.85f).coerceIn(0.15f, 1f)),
            modifier = Modifier.align(Alignment.Center),
        )

        // Draggable 48dp circular thumb
        Box(
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .offset {
                    val targetX = if (committed || isLoading) maxOffsetPx else thumbOffset.value
                    IntOffset(targetX.roundToInt(), 0)
                }
                .size(RegentDimens.SlideThumbSize)
                .clip(CircleShape)
                .background(if (enabled) chapter.key else RegentColors.TextSubtle)
                .pointerInput(enabled, isLoading, committed, maxOffsetPx) {
                    if (!enabled || isLoading || committed) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = {
                            lastDetentBucket = -1
                            peakVelocityX = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            peakVelocityX = dragAmount
                            val rawNext = thumbOffset.value + dragAmount
                            // Rubber-band 0.14x past track edges
                            val bounded = when {
                                rawNext < 0f -> rawNext * 0.14f
                                rawNext > maxOffsetPx -> maxOffsetPx + (rawNext - maxOffsetPx) * 0.14f
                                else -> rawNext
                            }
                            scope.launch { thumbOffset.snapTo(bounded) }

                            val p = (bounded / maxOffsetPx).coerceIn(0f, 1f)
                            val bucket = detents.indexOfLast { p >= it }
                            if (bucket > lastDetentBucket) {
                                lastDetentBucket = bucket
                                haptic.performHapticFeedback(
                                    if (bucket >= 3) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
                                )
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                thumbOffset.animateTo(
                                    0f,
                                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                                )
                            }
                        },
                        onDragEnd = {
                            val currentProgress = (thumbOffset.value / maxOffsetPx).coerceIn(0f, 1f)
                            val shouldCommit = currentProgress >= 0.84f || (currentProgress >= 0.62f && peakVelocityX > 14f)
                            if (shouldCommit) {
                                committed = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                scope.launch {
                                    thumbOffset.animateTo(
                                        maxOffsetPx,
                                        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                                onCommit()
                            } else {
                                scope.launch {
                                    thumbOffset.animateTo(
                                        0f,
                                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                                    )
                                }
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            when {
                isLoading -> CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = RegentColors.OnAccent,
                )
                isCompleted || committed -> Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Confirmed",
                    tint = RegentColors.OnAccent,
                )
                else -> Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Slide to confirm",
                    tint = RegentColors.OnAccent,
                )
            }
        }
    }
}
