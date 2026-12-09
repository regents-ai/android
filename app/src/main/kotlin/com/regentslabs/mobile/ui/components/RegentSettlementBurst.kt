package com.regentslabs.mobile.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val SettlementEaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * 750ms cubic ease-out expanding ring + 16 alternating radial sparks celebrating USDC settlement.
 * Automatically suppressed under Reduce Motion.
 */
@Composable
fun RegentSettlementBurst(
    triggerKey: Any?,
    modifier: Modifier = Modifier,
    size: Dp = 140.dp,
) {
    val reduceMotion = LocalReduceMotion.current
    val chapter = LocalRegentChapter.current
    if (reduceMotion || triggerKey == null) return

    val progress = remember(triggerKey) { Animatable(0f) }
    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 750, easing = SettlementEaseOut),
        )
    }

    val p = progress.value
    if (p <= 0f || p >= 1f) return

    val ringColor = chapter.key
    val sparkColor = RegentColors.FrontierSpark

    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val maxRadius = this.size.minDimension * 0.46f
        val fade = (1f - p).coerceIn(0f, 1f)

        // Expanding primary ring
        drawCircle(
            color = ringColor.copy(alpha = fade * 0.85f),
            radius = maxRadius * (0.25f + p * 0.75f),
            center = center,
            style = Stroke(width = (3.5.dp.toPx() * (1f - p * 0.6f)).coerceAtLeast(1f)),
        )

        // 16 alternating radial sparks
        val sparkCount = 16
        for (i in 0 until sparkCount) {
            val angle = (2.0 * PI * i) / sparkCount
            val isLong = i % 2 == 0
            val startR = maxRadius * (0.28f + p * 0.46f)
            val endR = startR + maxRadius * (if (isLong) 0.24f else 0.14f) * fade
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            val color = if (isLong) sparkColor else ringColor

            drawLine(
                color = color.copy(alpha = fade * 0.95f),
                start = Offset(center.x + cosA * startR, center.y + sinA * startR),
                end = Offset(center.x + cosA * endR, center.y + sinA * endR),
                strokeWidth = if (isLong) 2.5.dp.toPx() else 1.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
