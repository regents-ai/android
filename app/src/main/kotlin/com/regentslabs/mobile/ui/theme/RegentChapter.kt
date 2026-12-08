package com.regentslabs.mobile.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Regents Mobile 3.0 Chapter Key Color palettes.
 * Each primary tab owns a distinct chapter accent while long-form prose stays neutral near-white.
 */
@Immutable
enum class RegentChapter(
    val displayName: String,
    val key: Color,
    val glow: Color,
    val glowRest: Color,
    val fieldRamp: List<Color>,
) {
    /** Chat & Requests chapter */
    LILAC(
        displayName = "Lilac",
        key = Color(0xFF968EF1),
        glow = Color(0xFF422E8E),
        glowRest = Color(0xFF2E2454),
        fieldRamp = listOf(
            Color(0xFF2B234B),
            Color(0xFF5138C7),
            Color(0xFF6A82DF),
            Color(0xFF6BA584),
            Color(0xFF568320),
            Color(0xFF6F9B41),
            Color(0xFFBDEFE8),
            Color(0xFFE3C976),
        ),
    ),

    /** Wallet chapter */
    LIME(
        displayName = "Lime",
        key = Color(0xFFC9F56C),
        glow = Color(0xFF526527),
        glowRest = Color(0xFF303621),
        fieldRamp = listOf(
            Color(0xFF2C4423),
            Color(0xFF4E792A),
            Color(0xFF856A3D),
            Color(0xFFC34D5F),
            Color(0xFFA85597),
            Color(0xFF7E69F0),
            Color(0xFFA1BCF8),
            Color(0xFFB5E4FB),
        ),
    ),

    /** Agents chapter */
    CORAL(
        displayName = "Coral",
        key = Color(0xFFEB7D81),
        glow = Color(0xFF8F3842),
        glowRest = Color(0xFF382124),
        fieldRamp = listOf(
            Color(0xFF4F262A),
            Color(0xFFA03936),
            Color(0xFFB76038),
            Color(0xFF849B3D),
            Color(0xFF3AD457),
            Color(0xFF2EAF9B),
            Color(0xFF4891EE),
            Color(0xFFA9FFFA),
        ),
    );

    val keyMuted: Color
        get() = key.copy(alpha = 0.70f)

    val keyTintFill: Color
        get() = key.copy(alpha = RegentColors.TintFillAlpha)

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
