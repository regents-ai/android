package com.regentslabs.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.ui.theme.LocalRegentPalette
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.YukonTileTone

/**
 * Signature Yukon matte mineral color-block card (`14dp` continuous corners, subtle vertical matte
 * gradient `tone.top -> tone.bottom`, crisp `1dp` inner highlight `white @ 12%`, soft drop shadow
 * on `#F3F0ED` stone paper, and pure `#FFFFFF` primary ink inside).
 */
@Composable
fun YukonMineralCard(
    tone: YukonTileTone,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = LocalRegentPalette.current.isDark
    val shape = RoundedCornerShape(RegentDimens.CardRadius)
    val shadowElevation = if (isDark) 2.dp else 8.dp
    val shadowColor = if (isDark) Color.Black.copy(alpha = 0.45f) else tone.bottom.copy(alpha = 0.24f)

    val base = modifier
        .shadow(
            elevation = shadowElevation,
            shape = shape,
            ambientColor = shadowColor,
            spotColor = shadowColor,
            clip = false,
        )
        .clip(shape)
        .background(Brush.verticalGradient(listOf(tone.top, tone.bottom)))
        .border(1.dp, RegentColors.MineralHighlightBorder, shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    CompositionLocalProvider(LocalContentColor provides RegentColors.MineralInkPrimary) {
        Column(
            modifier = base.padding(contentPadding),
            content = content,
        )
    }
}

/**
 * Yukon crisp stepped frontier curve (`1.2dp` white vector line + translucent white area wash +
 * signature `#F27D52` tangerine frontier dot at the right terminus). Zero idle frame ticks.
 */
@Composable
fun YukonSteppedFrontierCurve(
    points: List<Float> = listOf(0.84f, 0.84f, 0.62f, 0.62f, 0.42f, 0.36f, 0.22f, 0.16f),
    modifier: Modifier = Modifier,
    sparkColor: Color = RegentColors.FrontierSparkStatic,
) {
    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        val pad = 5.dp.toPx()
        val w = (size.width - pad * 2f).coerceAtLeast(1f)
        val h = (size.height - pad * 2f).coerceAtLeast(1f)
        val strokeW = 1.3.dp.toPx()

        val coords = points.mapIndexed { idx, v ->
            val x = pad + (idx.toFloat() / (points.lastIndex.coerceAtLeast(1))) * w
            val y = pad + (1f - v.coerceIn(0.05f, 0.95f)) * h
            Offset(x, y)
        }

        // Baseline architectural rule
        drawLine(
            color = Color.White.copy(alpha = 0.20f),
            start = Offset(pad, size.height - pad),
            end = Offset(size.width - pad, size.height - pad),
            strokeWidth = 0.8.dp.toPx(),
        )

        // Stepped line & subtle area fill
        val linePath = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 1 until coords.size) {
                lineTo(coords[i].x, coords[i - 1].y)
                lineTo(coords[i].x, coords[i].y)
            }
        }
        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(coords.last().x, size.height - pad)
            lineTo(coords.first().x, size.height - pad)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.01f)),
                startY = pad,
                endY = size.height - pad,
            ),
        )
        drawPath(
            path = linePath,
            color = Color.White.copy(alpha = 0.86f),
            style = Stroke(width = strokeW, cap = StrokeCap.Square, join = StrokeJoin.Miter),
        )

        // Signature Yukon tangerine frontier spark dot
        val last = coords.last()
        drawCircle(color = sparkColor.copy(alpha = 0.30f), radius = 6.dp.toPx(), center = last)
        drawCircle(color = sparkColor, radius = 3.2.dp.toPx(), center = last)
    }
}

/**
 * Yukon 3×3 Matrix Grid motif (active crisp white dots + `#F27D52` tangerine frontier pip).
 */
@Composable
fun YukonMatrixGrid(
    activeCount: Int = 5,
    size: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val step = this.size.minDimension / 3f
        val r = (step * 0.22f).coerceAtLeast(1.8.dp.toPx())
        val clampedActive = activeCount.coerceIn(1, 9)
        var index = 0
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                val cx = step * col + step * 0.5f
                val cy = step * row + step * 0.5f
                val color = when {
                    index == clampedActive - 1 -> RegentColors.FrontierSparkStatic
                    index < clampedActive -> Color.White.copy(alpha = 0.90f)
                    else -> Color.White.copy(alpha = 0.24f)
                }
                drawCircle(color = color, radius = r, center = Offset(cx, cy))
                index++
            }
        }
    }
}

/**
 * Yukon Radar Ring motif (thin `1.2dp` ring + sweep arc + `#F27D52` center pip).
 */
@Composable
fun YukonRadarRing(
    size: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.25.dp.toPx()
        val radius = (this.size.minDimension * 0.5f) - stroke
        val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
        drawCircle(
            color = Color.White.copy(alpha = 0.36f),
            radius = radius,
            center = center,
            style = Stroke(width = stroke),
        )
        drawArc(
            color = Color.White.copy(alpha = 0.92f),
            startAngle = -65f,
            sweepAngle = 115f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = stroke * 1.15f, cap = StrokeCap.Round),
        )
        drawCircle(
            color = RegentColors.FrontierSparkStatic,
            radius = 2.8.dp.toPx(),
            center = center,
        )
    }
}

/**
 * Yukon Triangle Nodes motif (3-vertex network triangle + `#F27D52` apex dot).
 */
@Composable
fun YukonTriangleNodes(
    size: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val pad = 4.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val top = Offset(w * 0.5f, pad)
        val bl = Offset(pad, h - pad)
        val br = Offset(w - pad, h - pad)
        val stroke = 1.25.dp.toPx()

        val tri = Path().apply {
            moveTo(top.x, top.y)
            lineTo(br.x, br.y)
            lineTo(bl.x, bl.y)
            close()
        }
        drawPath(tri, color = Color.White.copy(alpha = 0.72f), style = Stroke(width = stroke))
        drawCircle(color = Color.White, radius = 2.4.dp.toPx(), center = bl)
        drawCircle(color = Color.White, radius = 2.4.dp.toPx(), center = br)
        drawCircle(color = RegentColors.FrontierSparkStatic, radius = 3.0.dp.toPx(), center = top)
    }
}

/**
 * Yukon Signal Bars motif (3 crisp telemetry bars + `#F27D52` active bar).
 */
@Composable
fun YukonSignalBars(
    activeBars: Int = 3,
    size: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val barW = 4.2.dp.toPx()
        val gap = 4.dp.toPx()
        val totalW = barW * 3 + gap * 2
        val startX = (this.size.width - totalW) * 0.5f
        val heights = floatArrayOf(0.46f, 0.72f, 0.96f)
        val bottomY = this.size.height - 3.dp.toPx()
        val maxH = this.size.height - 6.dp.toPx()
        val corner = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())

        heights.forEachIndexed { i, frac ->
            val bh = maxH * frac
            val x = startX + i * (barW + gap)
            val color = when {
                i == (activeBars.coerceIn(1, 3) - 1) -> RegentColors.FrontierSparkStatic
                i < activeBars -> Color.White.copy(alpha = 0.90f)
                else -> Color.White.copy(alpha = 0.28f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, bottomY - bh),
                size = Size(barW, bh),
                cornerRadius = corner,
            )
        }
    }
}
