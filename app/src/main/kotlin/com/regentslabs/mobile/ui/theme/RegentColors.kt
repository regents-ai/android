package com.regentslabs.mobile.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Appearance selector matching Regents iOS Yukon Design System:
 * - [YUKON_PAPER]: Default warm architectural stone paper (`#F3F0ED`) with pure `#FFFFFF` editorial cards.
 * - [OBSIDIAN]: Optional high-contrast obsidian dark mode (`#121214`).
 * - [SYSTEM]: Follows the Android system dark-theme toggle.
 */
enum class RegentAppearance(val label: String) {
    YUKON_PAPER("Yukon Paper"),
    OBSIDIAN("Obsidian"),
    SYSTEM("System"),
}

/**
 * Signature Yukon matte mineral color-block card tones (`top -> bottom` subtle vertical matte gradient).
 * White (`#FFFFFF`) primary ink and `white @ 74%` secondary copy inside every mineral tile.
 */
@Immutable
enum class YukonTileTone(
    val top: Color,
    val bottom: Color,
) {
    /** Wallet Hero (Base Smart Account) — Forest Pine (`ECDSA.fail`) */
    FOREST_PINE(top = Color(0xFF276243), bottom = Color(0xFF1B5135)),

    /** On-Device Private AI / Inkling — Abyssal Teal (`ecdsa.fail Lean`) */
    ABYSSAL_TEAL(top = Color(0xFF0A5F55), bottom = Color(0xFF044C44)),

    /** Cloak Desktop Mesh / Companion — Cerulean Ocean (`consensus.fast`) */
    CERULEAN_OCEAN(top = Color(0xFF26738D), bottom = Color(0xFF1C5F78)),

    /** Private Cloud / Venice / Boundless — Slate Cobalt (`shrincspl-us`) */
    SLATE_COBALT(top = Color(0xFF19527A), bottom = Color(0xFF0E4166)),

    /** Control Deck / Telemetry / Screenshots — Midnight Steel (`labinius.fast`) */
    MIDNIGHT_STEEL(top = Color(0xFF2B4062), bottom = Color(0xFF203252)),

    /** Regents Account / Trio Identity — Royal Indigo (`commit.golf`) */
    ROYAL_INDIGO(top = Color(0xFF231571), bottom = Color(0xFF170B60)),

    /** Agents / SIWA Swarms — Burnt Terracotta (`CurveSmash`) */
    BURNT_TERRACOTTA(top = Color(0xFF7F4334), bottom = Color(0xFF693325)),

    /** Pending Requests / Approvals — Warm Ochre (`Proximity Prize`) */
    WARM_OCHRE(top = Color(0xFF91541E), bottom = Color(0xFF7A4312)),

    /** Shielded / RAILGUN / Privacy Mode — Deep Amethyst (`ShorECDLP`) */
    DEEP_AMETHYST(top = Color(0xFF52257F), bottom = Color(0xFF41196B)),

    /** User Chat Bubble / Lock Curtain / Code Blocks — Obsidian Carbon (`HashSmash`) */
    OBSIDIAN_CARBON(top = Color(0xFF1A1A1E), bottom = Color(0xFF0E0D11)),

    /** Critical Signing / Alerts — Crimson Burgundy (`SNARK.fast`) */
    CRIMSON_BURGUNDY(top = Color(0xFF9F2A4A), bottom = Color(0xFF841D3A)),

    /** Idle Earn / Darkbloom — Olive Moss (`precompile.fast`) */
    OLIVE_MOSS(top = Color(0xFF446028), bottom = Color(0xFF354E1C)),
}

@Immutable
data class RegentPalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val onAccent: Color,
    val chrome: Color,
    val onChrome: Color,
    val chromePressed: Color,
    val prose: Color,
    val textMuted: Color,
    val textSubtle: Color,
    val border: Color,
    val cardBorder: Color,
    val track: Color,
    val pillDone: Color,
    val scrim: Color,
    val sheetDim: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val frontierSpark: Color,
) {
    companion object {
        /** Default warm architectural stone paper light mode (Yukon Design System). */
        val YukonPaper = RegentPalette(
            isDark = false,
            bg = Color(0xFFF3F0ED),
            surface = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFAF8F6),
            onAccent = Color(0xFFFFFFFF),
            chrome = Color(0xFF111113),
            onChrome = Color(0xFFFFFFFF),
            chromePressed = Color(0xFF2B2B30),
            prose = Color(0xFF1C1B1E),
            textMuted = Color(0xFF5E5B57),
            textSubtle = Color(0xFF8A857F),
            border = Color(0x17141312),      // #141312 @ 9%
            cardBorder = Color(0x14141312),  // #141312 @ 8%
            track = Color(0xFFE7E2DC),       // warm stone recess
            pillDone = Color(0xFFD5CFC8),
            scrim = Color(0xF2FFFFFF),       // crisp frosted paper pill
            sheetDim = Color(0x52141312),
            success = Color(0xFF0E6F5C),     // Deep Pine Teal (WCAG AA+)
            warning = Color(0xFF9A5B13),     // Deep Ochre (WCAG AA+)
            error = Color(0xFFA62648),       // Deep Crimson (WCAG AA+)
            frontierSpark = Color(0xFFF27D52),
        )

        /** Optional Obsidian dark mode (Yukon Design System). */
        val Obsidian = RegentPalette(
            isDark = true,
            bg = Color(0xFF121214),
            surface = Color(0xFF1A1A1F),
            surfaceElevated = Color(0xFF222228),
            onAccent = Color(0xFF121214),
            chrome = Color(0xFFF7F5F2),
            onChrome = Color(0xFF121214),
            chromePressed = Color(0xFFD6D2CC),
            prose = Color(0xFFF2F0EC),
            textMuted = Color(0xFFA4A09B),
            textSubtle = Color(0xFF75716C),
            border = Color(0x1AFFFFFF),      // #FFFFFF @ 10%
            cardBorder = Color(0x14FFFFFF),
            track = Color(0xFF26262C),
            pillDone = Color(0xFF34343C),
            scrim = Color(0xE61A1A1F),
            sheetDim = Color(0x80000000),
            success = Color(0xFF5CD6B8),
            warning = Color(0xFFEBB364),
            error = Color(0xFFEE6E8E),
            frontierSpark = Color(0xFFF27D52),
        )
    }
}

val LocalRegentPalette = staticCompositionLocalOf { RegentPalette.YukonPaper }

/**
 * Dynamic Regents Yukon Design System color tokens.
 * Automatically adapts across [RegentAppearance.YUKON_PAPER] (default) and [RegentAppearance.OBSIDIAN].
 */
object RegentColors {
    val YukonPaper = RegentPalette.YukonPaper
    val Obsidian = RegentPalette.Obsidian

    /** Signature Yukon tangerine frontier spark dot (`#F27D52`). */
    val FrontierSparkStatic = Color(0xFFF27D52)
    val MineralInkPrimary = Color(0xFFFFFFFF)
    val MineralInkSecondary = Color(0xBDFFFFFF) // white @ 74%
    val MineralInkMuted = Color(0x94FFFFFF)     // white @ 58%
    val MineralHighlightBorder = Color(0x1FFFFFFF) // white @ 12%
    val MineralControlFill = Color(0x24FFFFFF)     // white @ 14%

    val Bg: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.bg
    val Surface: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.surface
    val SurfaceElevated: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.surfaceElevated
    val OnAccent: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.onAccent

    val Chrome: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.chrome
    val OnChrome: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.onChrome
    val ChromePressed: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.chromePressed

    val Prose: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.prose
    val TextMuted: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.textMuted
    val TextSubtle: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.textSubtle
    val Border: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.border
    val CardBorder: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.cardBorder
    val Track: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.track
    val PillDone: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.pillDone
    val Scrim: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.scrim
    val SheetDim: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.sheetDim

    val Success: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.success
    val Warning: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.warning
    val Error: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.error
    val FrontierSpark: Color
        @Composable @ReadOnlyComposable get() = LocalRegentPalette.current.frontierSpark

    const val TintFillAlpha = 0.11f
}

/**
 * Regents Yukon spacing & corner radius scale (14dp continuous card geometry).
 */
object RegentDimens {
    val Space4 = 4.dp
    val Space6 = 6.dp
    val Space8 = 8.dp
    val Space10 = 10.dp
    val Space12 = 12.dp
    val Space14 = 14.dp
    val Space16 = 16.dp
    val Space18 = 18.dp
    val Space20 = 20.dp
    val Space24 = 24.dp
    val Space28 = 28.dp

    val CardRadius = 14.dp
    val SheetTopRadius = 24.dp
    val InputRadius = 14.dp
    val ButtonMinHeight = 48.dp
    val SlideTrackHeight = 56.dp
    val SlideThumbSize = 48.dp
}
