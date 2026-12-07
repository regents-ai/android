package com.regentslabs.mobile.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import kotlinx.coroutines.delay

/**
 * Three-tier ambient backdrop matching iOS 3.0's zero-idle-tick `RegentBackdrop`:
 * - [PLAIN]: flat `#1C1C1C` ground for dense detail screens and modals.
 * - [GLOWS]: static corner radial glows (`topStart` rest glow + `bottomEnd` key glow) with zero idle ticks.
 * - [FIELD]: static AGSL harmonic field (`uTime = 0`) on API 33+ with Canvas fallback and chapter flare.
 */
enum class RegentBackdropStyle {
    PLAIN,
    GLOWS,
    FIELD,
}

private const val STATIC_FIELD_AGSL = """
uniform float2 uResolution;
uniform float uFlare;
layout(color) uniform half4 uBaseBg;
layout(color) uniform half4 uGlow;
layout(color) uniform half4 uGlowRest;
layout(color) uniform half4 uKey;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uResolution, float2(1.0, 1.0));
    float2 centered = (uv - float2(0.5, 0.14)) * float2(1.0, uResolution.y / max(uResolution.x, 1.0));
    float dist = length(centered);

    // Static concentric harmonic field (uTime = 0 -> zero idle GPU/CPU wakeups)
    float wave = sin(dist * 24.0) * 0.5 + 0.5;
    float halo = exp(-dist * 2.55);
    float edgeGlow = smoothstep(0.62, 0.0, uv.y) * 0.22;

    half3 col = uBaseBg.rgb;
    col = mix(col, uGlowRest.rgb, clamp(halo * 0.58 + edgeGlow, 0.0, 0.65));
    col = mix(col, uGlow.rgb, clamp(halo * wave * 0.22, 0.0, 0.26));

    // Chapter transition top-edge flare (0.85 peak -> 0 rest)
    float topBand = smoothstep(0.28, 0.0, uv.y);
    col = mix(col, uKey.rgb, clamp(topBand * uFlare * 0.26, 0.0, 0.35));

    return half4(col, 1.0);
}
"""

/**
 * Chapter-keyed zero-idle-tick ambient backdrop.
 * Only animates briefly on chapter switches (420ms color morph + 610ms top-edge flare), then sits
 * completely idle at 0 FPS overhead. Respects Reduce Motion.
 */
@Composable
fun RegentBackdrop(
    chapter: RegentChapter = LocalRegentChapter.current,
    style: RegentBackdropStyle = RegentBackdropStyle.GLOWS,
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

    val glowColor by animateColorAsState(
        targetValue = chapter.glow,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 420),
        label = "chapterGlow",
    )
    val glowRestColor by animateColorAsState(
        targetValue = chapter.glowRest,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 420),
        label = "chapterGlowRest",
    )
    val keyColor by animateColorAsState(
        targetValue = chapter.key,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 360),
        label = "chapterKey",
    )

    val flareAlpha = remember { Animatable(0f) }
    LaunchedEffect(chapter, reduceMotion) {
        if (reduceMotion) {
            flareAlpha.snapTo(0f)
        } else {
            flareAlpha.snapTo(0.85f)
            delay(160L)
            flareAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RegentColors.Bg),
    ) {
        if (style == RegentBackdropStyle.FIELD) {
            val agslShader = remember {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching { RuntimeShader(STATIC_FIELD_AGSL) }.getOrNull()
                } else null
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    agslShader.setFloatUniform("uResolution", size.width, size.height)
                    agslShader.setFloatUniform("uFlare", flareAlpha.value)
                    agslShader.setColorUniform("uBaseBg", RegentColors.Bg.toArgbCompat())
                    agslShader.setColorUniform("uGlow", glowColor.toArgbCompat())
                    agslShader.setColorUniform("uGlowRest", glowRestColor.toArgbCompat())
                    agslShader.setColorUniform("uKey", keyColor.toArgbCompat())
                    drawRect(brush = ShaderBrush(agslShader))
                }
                return@Box
            }
        }

        // Static corner glows (GLOWS mode or pre-API 33 FIELD fallback) — zero idle frame ticks
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topRadius = maxOf(size.width, size.height) * 0.72f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowRestColor.copy(alpha = 0.56f),
                        glowRestColor.copy(alpha = 0.18f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.16f, size.height * 0.08f),
                    radius = topRadius,
                )
            )
            val bottomRadius = maxOf(size.width, size.height) * 0.62f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowColor.copy(alpha = 0.34f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.92f),
                    radius = bottomRadius,
                )
            )
            if (flareAlpha.value > 0.01f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            keyColor.copy(alpha = flareAlpha.value * 0.22f),
                            Color.Transparent,
                        ),
                        startY = 0f,
                        endY = size.height * 0.26f,
                    )
                )
            }
        }
    }
}

private fun Color.toArgbCompat(): Int {
    val a = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
    val r = (red * 255f + 0.5f).toInt().coerceIn(0, 255)
    val g = (green * 255f + 0.5f).toInt().coerceIn(0, 255)
    val b = (blue * 255f + 0.5f).toInt().coerceIn(0, 255)
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}
