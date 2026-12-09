package com.regentslabs.mobile.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Regents Yukon chapter ink & mineral hero mapping.
 * High-contrast deep mineral inks on `#F3F0ED` Yukon Stone Paper, paired with crisp lifted mineral
 * tints in optional Obsidian dark mode — zero neon pastel floods.
 */
@Immutable
enum class RegentChapter(
    val displayName: String,
    val lightKey: Color,
    val darkKey: Color,
    val heroTone: YukonTileTone,
) {
    /** Chat & Requests chapter — Deep Slate Cobalt / Abyssal Teal */
    LILAC(
        displayName = "Slate",
        lightKey = Color(0xFF19527A),
        darkKey = Color(0xFF7CB7E2),
        heroTone = YukonTileTone.ABYSSAL_TEAL,
    ),

    /** Wallet chapter — Deep Forest Pine */
    LIME(
        displayName = "Pine",
        lightKey = Color(0xFF1F5B3C),
        darkKey = Color(0xFF6DD1A0),
        heroTone = YukonTileTone.FOREST_PINE,
    ),

    /** Agents chapter — Burnt Terracotta */
    CORAL(
        displayName = "Terracotta",
        lightKey = Color(0xFF8B3E2F),
        darkKey = Color(0xFFE7957E),
        heroTone = YukonTileTone.BURNT_TERRACOTTA,
    );

    val key: Color
        @Composable @ReadOnlyComposable
        get() = if (LocalRegentPalette.current.isDark) darkKey else lightKey

    val keyMuted: Color
        @Composable @ReadOnlyComposable
        get() = key.copy(alpha = 0.72f)

    val keyTintFill: Color
        @Composable @ReadOnlyComposable
        get() = key.copy(alpha = RegentColors.TintFillAlpha)

    /** Backward-compatible subtle mineral tint token (never a neon corner blob). */
    val glow: Color
        get() = heroTone.top

    val glowRest: Color
        get() = heroTone.bottom

    companion object {
        fun forTabIndex(index: Int): RegentChapter = when (index) {
            0 -> LILAC // Chat
            1 -> LIME  // Wallet
            2 -> CORAL // Agents
            3 -> LILAC // Requests
            else -> LILAC
        }
    }
}

val LocalRegentChapter = staticCompositionLocalOf { RegentChapter.LILAC }
val LocalReduceMotion = staticCompositionLocalOf { false }
