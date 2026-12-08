package com.regentslabs.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.R

/**
 * Bundled Regents Mobile 3.0 fonts (Archivo + Geist) with exact 1.05x Archivo cap-height scale,
 * matching Regents iOS 3.0 (`DesignSystem.swift`).
 */
object RegentFonts {
    const val ARCHIVO_CAP_SCALE = 1.05f

    val ArchivoExpandedBlack = FontFamily(Font(R.font.archivo_expanded_black, FontWeight.Black))
    val ArchivoExpandedMedium = FontFamily(Font(R.font.archivo_expanded_medium, FontWeight.Medium))
    val ArchivoNarrowBlack = FontFamily(Font(R.font.archivo_narrow_black, FontWeight.Black))

    val Geist = FontFamily(
        Font(R.font.geist_regular, FontWeight.Normal),
        Font(R.font.geist_medium, FontWeight.Medium),
        Font(R.font.geist_semibold, FontWeight.SemiBold),
    )

    val GeistMono = FontFamily(Font(R.font.geist_mono_regular, FontWeight.Normal))
}

object RegentType {
    private fun archivoSp(base: Float) = (base * RegentFonts.ARCHIVO_CAP_SCALE).sp

    val Display = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(24f),
        lineHeight = archivoSp(29f),
        letterSpacing = (-0.01).em,
        color = RegentColors.Chrome,
    )

    val Title = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(19f),
        lineHeight = archivoSp(24f),
        color = RegentColors.Chrome,
    )

    /** Matches iOS `.regentDisplay(17)` used for agent names, request senders, and thread titles. */
    val DisplayItem = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(17f),
        lineHeight = archivoSp(21f),
        color = RegentColors.Chrome,
    )

    /** Matches iOS `.regentDisplay(16)` used for wallet activity row titles. */
    val DisplaySub = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(16f),
        lineHeight = archivoSp(20f),
        color = RegentColors.Chrome,
    )

    /** Matches iOS `.regentDisplay(15)` used inside the Chat centered model selector pill. */
    val ModelPill = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(15f),
        lineHeight = archivoSp(18f),
        color = RegentColors.Chrome,
    )

    /** Matches iOS `UINavigationBar.appearance()` centered title (`Archivo-ExpandedMedium`, 14 * 1.05). */
    val NavTitle = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedMedium,
        fontWeight = FontWeight.Medium,
        fontSize = archivoSp(14f),
        lineHeight = archivoSp(18f),
        letterSpacing = 0.02.em,
        color = RegentColors.Chrome,
    )

    /** Matches iOS `.regentEyebrowStyle(14)` — never uppercased (`textCase(nil)`). */
    val Eyebrow = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedMedium,
        fontWeight = FontWeight.Medium,
        fontSize = archivoSp(14f),
        lineHeight = archivoSp(18f),
        letterSpacing = 0.05.em,
        color = RegentColors.TextMuted,
    )

    val EyebrowSmall = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedMedium,
        fontWeight = FontWeight.Medium,
        fontSize = archivoSp(13f),
        lineHeight = archivoSp(16f),
        letterSpacing = 0.05.em,
        color = RegentColors.TextMuted,
    )

    val SectionHeader = TextStyle(
        fontFamily = RegentFonts.ArchivoExpandedMedium,
        fontWeight = FontWeight.Medium,
        fontSize = archivoSp(14f),
        lineHeight = archivoSp(18f),
        letterSpacing = 0.05.em,
        color = RegentColors.Chrome,
    )

    /** Matches iOS Wallet hero numeral (`Archivo-NarrowBlack`, 72 * 1.05, tabular). */
    val NumeralWalletHero = TextStyle(
        fontFamily = RegentFonts.ArchivoNarrowBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(68f),
        lineHeight = archivoSp(72f),
        fontFeatureSettings = "tnum",
        color = RegentColors.Chrome,
    )

    /** Matches iOS Wallet hero unit (`USDC`, 20 * 1.05). */
    val NumeralUnit = TextStyle(
        fontFamily = RegentFonts.ArchivoNarrowBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(20f),
        lineHeight = archivoSp(24f),
        fontFeatureSettings = "tnum",
        color = RegentColors.Chrome,
    )

    /** Matches iOS Venice credit balance (`Archivo-NarrowBlack`, 36 * 1.05). */
    val NumeralSection = TextStyle(
        fontFamily = RegentFonts.ArchivoNarrowBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(36f),
        lineHeight = archivoSp(40f),
        fontFeatureSettings = "tnum",
        color = RegentColors.Chrome,
    )

    val NumeralHero = TextStyle(
        fontFamily = RegentFonts.ArchivoNarrowBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(42f),
        lineHeight = archivoSp(46f),
        fontFeatureSettings = "tnum",
        color = RegentColors.Chrome,
    )

    val NumeralLarge = TextStyle(
        fontFamily = RegentFonts.ArchivoNarrowBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(28f),
        lineHeight = archivoSp(32f),
        fontFeatureSettings = "tnum",
        color = RegentColors.Chrome,
    )

    /** Matches iOS waiting payment request numeral (`22 * 1.05`). */
    val NumeralRowLarge = TextStyle(
        fontFamily = RegentFonts.ArchivoNarrowBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(22f),
        lineHeight = archivoSp(26f),
        fontFeatureSettings = "tnum",
        color = RegentColors.Chrome,
    )

    /** Matches iOS agent/activity/resolved request row numeral (`17 * 1.05`). */
    val NumeralRow = TextStyle(
        fontFamily = RegentFonts.ArchivoNarrowBlack,
        fontWeight = FontWeight.Black,
        fontSize = archivoSp(17f),
        lineHeight = archivoSp(21f),
        fontFeatureSettings = "tnum",
        color = RegentColors.Chrome,
    )

    val Body = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = RegentColors.Prose,
    )

    val Body14 = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = RegentColors.Prose,
    )

    val Medium = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        color = RegentColors.Prose,
    )

    val SemiBold = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        color = RegentColors.Chrome,
    )

    val Caption = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = RegentColors.TextMuted,
    )

    val Mono = TextStyle(
        fontFamily = RegentFonts.GeistMono,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        fontFeatureSettings = "tnum",
        color = RegentColors.Prose,
    )

    val MonoSmall = TextStyle(
        fontFamily = RegentFonts.GeistMono,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontFeatureSettings = "tnum",
        color = RegentColors.TextMuted,
    )

    val Material3Typography = Typography(
        displayLarge = NumeralHero,
        headlineLarge = Display,
        headlineMedium = Title,
        titleMedium = SemiBold,
        titleSmall = SectionHeader,
        bodyLarge = Body,
        bodyMedium = Body14,
        bodySmall = Caption,
        labelLarge = Medium.copy(fontSize = 14.sp),
        labelMedium = Eyebrow,
        labelSmall = Caption.copy(fontSize = 11.sp),
    )
}
