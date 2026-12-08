package com.regentslabs.mobile.ui.components

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Three-tier ambient backdrop matching Regents iOS 3.0's zero-idle-tick `RegentBackdrop.swift`
 * and `RegentBackdrop.metal`:
 * - [PLAIN]: flat `#1C1C1C` ground for active chat conversations and dense sheets.
 * - [GLOWS]: GPU-composited corner glows (`topStart` 170dp `glowRest`, `bottomEnd` 190dp `glow -> glowRest`).
 * - [FIELD]: Exact port of `RegentBackdrop.metal` (`arcsField` + 8-stop `softRamp` + subtle grain)
 *   rendered via AGSL on API 33+ and an exact cached dp-space bitmap on API 28–32, with 0 idle ticks.
 */
enum class RegentBackdropStyle {
    PLAIN,
    GLOWS,
    FIELD,
}

private const val REGENT_FIELD_AGSL = """
uniform float2 uSizeDp;
uniform float uDensity;
uniform float uClearBottomDp;
layout(color) uniform half4 uGround;
layout(color) uniform half4 uRamp0;
layout(color) uniform half4 uRamp1;
layout(color) uniform half4 uRamp2;
layout(color) uniform half4 uRamp3;
layout(color) uniform half4 uRamp4;
layout(color) uniform half4 uRamp5;
layout(color) uniform half4 uRamp6;
layout(color) uniform half4 uRamp7;

half3 rampStop(int idx) {
    if (idx == 0) return uRamp0.rgb;
    if (idx == 1) return uRamp1.rgb;
    if (idx == 2) return uRamp2.rgb;
    if (idx == 3) return uRamp3.rgb;
    if (idx == 4) return uRamp4.rgb;
    if (idx == 5) return uRamp5.rgb;
    if (idx == 6) return uRamp6.rgb;
    return uRamp7.rgb;
}

half3 rampColor(float value, half3 ground) {
    float v = clamp(value, 0.0, 1.0);
    if (v <= 0.10) return mix(ground, rampStop(0), half(v / 0.10));
    if (v <= 0.24) return mix(rampStop(0), rampStop(1), half((v - 0.10) / 0.14));
    if (v <= 0.38) return mix(rampStop(1), rampStop(2), half((v - 0.24) / 0.14));
    if (v <= 0.48) return mix(rampStop(2), rampStop(3), half((v - 0.38) / 0.10));
    if (v <= 0.58) return mix(rampStop(3), rampStop(4), half((v - 0.48) / 0.10));
    if (v <= 0.72) return mix(rampStop(4), rampStop(5), half((v - 0.58) / 0.14));
    if (v <= 0.88) return mix(rampStop(5), rampStop(6), half((v - 0.72) / 0.16));
    return mix(rampStop(6), rampStop(7), half((v - 0.88) / 0.12));
}

half3 softRamp(float value, half3 ground) {
    return 0.25 * rampColor(value - 0.08, ground)
         + 0.50 * rampColor(value, ground)
         + 0.25 * rampColor(value + 0.08, ground);
}

float hash21(float2 p) {
    float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / max(uDensity, 0.5);
    float w = max(uSizeDp.x, 1.0);
    float h = max(uSizeDp.y, 1.0);
    float floorY = h - uClearBottomDp;

    float topDist = length(p - float2(0.5 * w, -0.6 * w)) - 0.6 * w;
    float bottomDist = length(p - float2(0.5 * w, floorY + 0.6 * w)) - 0.6 * w;
    float topEnv = pow(1.0 - smoothstep(-40.0, 0.27 * h, topDist), 1.2);
    float bottomEnv = pow(1.0 - smoothstep(-40.0, 0.24 * h, bottomDist), 1.2);
    float topWave = 0.5 + 0.5 * cos(6.2831853 * (topDist / 68.0));
    float bottomWave = 0.5 + 0.5 * cos(6.2831853 * (bottomDist / 68.0));

    float topBand = 1.0 - smoothstep(0.18 * h, 0.29 * h, p.y);
    float bottomBand = smoothstep(floorY - 0.24 * h, floorY - 0.12 * h, p.y)
                     * (1.0 - smoothstep(floorY - 56.0, floorY - 8.0, p.y))
                     * (1.0 - smoothstep(0.25 * h, 0.32 * h, uClearBottomDp));

    float art = 0.8 * max(topBand * topEnv * (0.7 + 0.3 * topWave),
                          bottomBand * bottomEnv * (0.7 + 0.3 * bottomWave));
    half3 color = mix(uGround.rgb, softRamp(art, uGround.rgb), half(0.5));

    float noise = hash21(floor(p / 0.7)) - 0.5;
    float dev = mix(1.0, 2.5, smoothstep(0.0, 0.1, art)) + 3.0 * smoothstep(0.1, 1.0, art);
    color += half(noise * (dev / 255.0) / 0.2887);
    return half4(clamp(color, 0.0, 1.0), 1.0);
}
"""

@Composable
fun RegentBackdrop(
    chapter: RegentChapter = LocalRegentChapter.current,
    style: RegentBackdropStyle = RegentBackdropStyle.GLOWS,
    clearBottom: Dp = 84.dp,
    modifier: Modifier = Modifier,
) {
    if (style == RegentBackdropStyle.PLAIN) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(RegentColors.Bg),
        )
        return
    }

    val reduceMotion = LocalReduceMotion.current

    if (style == RegentBackdropStyle.FIELD) {
        RegentFieldBackdrop(
            chapter = chapter,
            clearBottom = clearBottom,
            modifier = modifier,
        )
        return
    }

    // GLOWS — exact port of iOS `RegentCornerGlows` (`topLeading` 20..170dp glowRest, `bottomTrailing` 30..190dp glow -> glowRest)
    val glowColor by animateColorAsState(
        targetValue = chapter.glow,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 280),
        label = "chapterGlow",
    )
    val glowRestColor by animateColorAsState(
        targetValue = chapter.glowRest,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 280),
        label = "chapterGlowRest",
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(RegentColors.Bg),
    ) {
        val topEndPx = 170.dp.toPx()
        val topStartStop = (20.dp.toPx() / topEndPx).coerceIn(0f, 0.95f)
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to glowRestColor,
                    topStartStop to glowRestColor,
                    1f to Color.Transparent,
                ),
                center = Offset.Zero,
                radius = topEndPx,
            ),
        )

        val bottomEndPx = 190.dp.toPx()
        val bottomStartStop = (30.dp.toPx() / bottomEndPx).coerceIn(0f, 0.9f)
        val bottomMidStop = ((bottomStartStop + 1f) * 0.5f)
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to glowColor,
                    bottomStartStop to glowColor,
                    bottomMidStop to glowRestColor,
                    1f to Color.Transparent,
                ),
                center = Offset(size.width, size.height),
                radius = bottomEndPx,
            ),
        )
    }
}

@Composable
private fun RegentFieldBackdrop(
    chapter: RegentChapter,
    clearBottom: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val agslShader = remember { runCatching { RuntimeShader(REGENT_FIELD_AGSL) }.getOrNull() }
        if (agslShader != null) {
            Canvas(
                modifier = modifier
                    .fillMaxSize()
                    .background(RegentColors.Bg),
            ) {
                val d = density.density.coerceAtLeast(0.5f)
                agslShader.setFloatUniform("uSizeDp", size.width / d, size.height / d)
                agslShader.setFloatUniform("uDensity", d)
                agslShader.setFloatUniform("uClearBottomDp", clearBottom.value)
                agslShader.setColorUniform("uGround", RegentColors.Bg.toArgbCompat())
                val ramp = chapter.fieldRamp
                for (i in 0 until 8) {
                    agslShader.setColorUniform("uRamp$i", ramp[i.coerceAtMost(ramp.lastIndex)].toArgbCompat())
                }
                drawRect(brush = ShaderBrush(agslShader))
            }
            return
        }
    }

    // API 28–32 (including Android 12): render exact `arcsField` + 8-stop `softRamp` once in dp-space and cache.
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(RegentColors.Bg),
    ) {
        val wDp = maxWidth.value.coerceAtLeast(320f)
        val hDp = maxHeight.value.coerceAtLeast(480f)
        val clearDp = clearBottom.value.coerceAtLeast(0f)
        val wBucket = (wDp / 24f).roundToInt()
        val hBucket = (hDp / 24f).roundToInt()
        val clearBucket = (clearDp / 16f).roundToInt()

        val fieldBitmap = remember(chapter, wBucket, hBucket, clearBucket) {
            renderFieldBitmap(
                chapter = chapter,
                widthDp = wDp,
                heightDp = hDp,
                clearBottomDp = clearDp,
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawImage(
                image = fieldBitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(fieldBitmap.width, fieldBitmap.height),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.High,
            )
        }
    }
}

private fun renderFieldBitmap(
    chapter: RegentChapter,
    widthDp: Float,
    heightDp: Float,
    clearBottomDp: Float,
): ImageBitmap {
    val bmpW = 160
    val bmpH = ((heightDp / widthDp) * bmpW).roundToInt().coerceIn(160, 360)
    val pixels = IntArray(bmpW * bmpH)

    val groundR = RegentColors.Bg.red
    val groundG = RegentColors.Bg.green
    val groundB = RegentColors.Bg.blue
    val ramp = chapter.fieldRamp
    val rampR = FloatArray(8) { ramp[it].red }
    val rampG = FloatArray(8) { ramp[it].green }
    val rampB = FloatArray(8) { ramp[it].blue }

    val floorY = heightDp - clearBottomDp
    val clearMask = 1f - smoothstep(0.25f * heightDp, 0.32f * heightDp, clearBottomDp)
    val topCenterY = -0.6f * widthDp
    val bottomCenterY = floorY + 0.6f * widthDp
    val centerX = 0.5f * widthDp
    val arcRadius = 0.6f * widthDp
    val tau = 6.2831853f

    fun sampleRamp(value: Float, out: FloatArray) {
        val v = value.coerceIn(0f, 1f)
        val stops = floatArrayOf(0f, 0.10f, 0.24f, 0.38f, 0.48f, 0.58f, 0.72f, 0.88f, 1f)
        var lr = groundR
        var lg = groundG
        var lb = groundB
        for (i in 1 until 9) {
            val ur = rampR[i - 1]
            val ug = rampG[i - 1]
            val ub = rampB[i - 1]
            if (v <= stops[i]) {
                val t = (v - stops[i - 1]) / (stops[i] - stops[i - 1])
                out[0] = lr + (ur - lr) * t
                out[1] = lg + (ug - lg) * t
                out[2] = lb + (ub - lb) * t
                return
            }
            lr = ur; lg = ug; lb = ub
        }
        out[0] = lr; out[1] = lg; out[2] = lb
    }

    val c0 = FloatArray(3)
    val c1 = FloatArray(3)
    val c2 = FloatArray(3)

    for (y in 0 until bmpH) {
        val py = (y + 0.5f) / bmpH * heightDp
        val topBand = 1f - smoothstep(0.18f * heightDp, 0.29f * heightDp, py)
        val bottomBand = smoothstep(floorY - 0.24f * heightDp, floorY - 0.12f * heightDp, py) *
            (1f - smoothstep(floorY - 56f, floorY - 8f, py)) * clearMask
        val rowOffset = y * bmpW

        if (topBand <= 0.0005f && bottomBand <= 0.0005f) {
            val baseInt = RegentColors.Bg.toArgbCompat()
            for (x in 0 until bmpW) pixels[rowOffset + x] = baseInt
            continue
        }

        for (x in 0 until bmpW) {
            val px = (x + 0.5f) / bmpW * widthDp
            val dx = px - centerX

            var topStrength = 0f
            if (topBand > 0.0005f) {
                val topDist = hypot(dx, py - topCenterY) - arcRadius
                val topEnv = (1f - smoothstep(-40f, 0.27f * heightDp, topDist)).coerceAtLeast(0f).pow(1.2f)
                val topWave = 0.5f + 0.5f * cos(tau * (topDist / 68f))
                topStrength = topBand * topEnv * (0.7f + 0.3f * topWave)
            }

            var bottomStrength = 0f
            if (bottomBand > 0.0005f) {
                val bottomDist = hypot(dx, py - bottomCenterY) - arcRadius
                val bottomEnv = (1f - smoothstep(-40f, 0.24f * heightDp, bottomDist)).coerceAtLeast(0f).pow(1.2f)
                val bottomWave = 0.5f + 0.5f * cos(tau * (bottomDist / 68f))
                bottomStrength = bottomBand * bottomEnv * (0.7f + 0.3f * bottomWave)
            }

            val art = 0.8f * max(topStrength, bottomStrength)
            if (art <= 0.0005f) {
                pixels[rowOffset + x] = RegentColors.Bg.toArgbCompat()
            } else {
                sampleRamp(art - 0.08f, c0)
                sampleRamp(art, c1)
                sampleRamp(art + 0.08f, c2)
                val sr = 0.25f * c0[0] + 0.5f * c1[0] + 0.25f * c2[0]
                val sg = 0.25f * c0[1] + 0.5f * c1[1] + 0.25f * c2[1]
                val sb = 0.25f * c0[2] + 0.5f * c1[2] + 0.25f * c2[2]

                val r = ((groundR + (sr - groundR) * 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                val g = ((groundG + (sg - groundG) * 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                val b = ((groundB + (sb - groundB) * 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                pixels[rowOffset + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    return Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
    }.asImageBitmap()
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val denom = edge1 - edge0
    if (denom == 0f) return if (x < edge0) 0f else 1f
    val t = ((x - edge0) / denom).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun Color.toArgbCompat(): Int {
    val a = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
    val r = (red * 255f + 0.5f).toInt().coerceIn(0, 255)
    val g = (green * 255f + 0.5f).toInt().coerceIn(0, 255)
    val b = (blue * 255f + 0.5f).toInt().coerceIn(0, 255)
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}
