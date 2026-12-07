package com.regentslabs.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Dark-only Regents Mobile 3.0 color palette (exact hex parity with Regents iOS 3.0).
 */
object RegentColors {
    val Bg = Color(0xFF1C1C1C)
    val Surface = Color(0xFF232323)
    val SurfaceElevated = Color(0xFF2B2B2B)
    val OnAccent = Color(0xFF1C1C1C)

    val Chrome = Color(0xFFFFFFFF)
    val OnChrome = Color(0xFF1C1C1C)
    val ChromePressed = Color(0xFFBEBEBE)

    val Prose = Color(0xEBFFFFFF)      // #FFFFFF @ 92%
    val TextMuted = Color(0x9EFFFFFF)  // #FFFFFF @ 62%
    val TextSubtle = Color(0x6BFFFFFF) // #FFFFFF @ 42%
    val Border = Color(0x12FFFFFF)     // #FFFFFF @ 7%
    val Track = Color(0x26FFFFFF)      // #FFFFFF @ 15%
    val PillDone = Color(0x45FFFFFF)   // #FFFFFF @ 27%
    val Scrim = Color(0xA61C1C1C)      // #1C1C1C @ 65%
    val SheetDim = Color(0x73000000)   // #000000 @ 45%

    // Semantic status colors
    val Success = Color(0xFFABFAF2)    // Mint
    val Warning = Color(0xFFE9C572)    // Amber
    val Error = Color(0xFFE05B8E)      // Rose

    const val TintFillAlpha = 0.12f
}

/**
 * Regents Mobile 3.0 spacing & corner radius scale (rounded corners only — never cut corners).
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

    val CardRadius = 12.dp
    val SheetTopRadius = 24.dp
    val InputRadius = 16.dp
    val ButtonMinHeight = 48.dp
    val SlideTrackHeight = 56.dp
    val SlideThumbSize = 48.dp
}
