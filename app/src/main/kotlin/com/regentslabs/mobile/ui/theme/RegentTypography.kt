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
 * Regents Yukon Swiss Typography — pure Geist (Regular, Medium, SemiBold) + GeistMono (Regular).
 * Eliminates stretched Archivo display faces in favor of architectural Swiss clarity and tabular numerals.
 */
object RegentFonts {
    val Geist = FontFamily(
        Font(R.font.geist_regular, FontWeight.Normal),
        Font(R.font.geist_medium, FontWeight.Medium),
        Font(R.font.geist_semibold, FontWeight.SemiBold),
    )

    val GeistMono = FontFamily(Font(R.font.geist_mono_regular, FontWeight.Normal))
}

object RegentType {
    val Display = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.025).em,
    )

    val Title = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.025).em,
    )

    val DisplayItem = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.02).em,
    )

    val DisplaySub = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.015).em,
    )

    val ModelPill = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.015).em,
    )

    val NavTitle = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.02).em,
    )

    /** Sentence-case Swiss mono micro-eyebrow (`Base Smart Account`, `Record over time`). */
    val Eyebrow = TextStyle(
        fontFamily = RegentFonts.GeistMono,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.01.em,
    )

    val EyebrowSmall = TextStyle(
        fontFamily = RegentFonts.GeistMono,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.01.em,
    )

    val SectionHeader = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.01).em,
    )

    /** Hero tabular balance numeral (Forest Pine Wallet hero). */
    val NumeralWalletHero = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 52.sp,
        lineHeight = 56.sp,
        letterSpacing = (-0.03).em,
        fontFeatureSettings = "tnum",
    )

    val NumeralUnit = TextStyle(
        fontFamily = RegentFonts.GeistMono,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum",
    )

    val NumeralSection = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.03).em,
        fontFeatureSettings = "tnum",
    )

    val NumeralHero = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 38.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.03).em,
        fontFeatureSettings = "tnum",
    )

    val NumeralLarge = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.025).em,
        fontFeatureSettings = "tnum",
    )

    val NumeralRowLarge = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.025).em,
        fontFeatureSettings = "tnum",
    )

    val NumeralRow = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 19.sp,
        letterSpacing = (-0.02).em,
        fontFeatureSettings = "tnum",
    )

    val Body = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    )

    val Body14 = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )

    val Medium = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    )

    val SemiBold = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.01).em,
    )

    val Caption = TextStyle(
        fontFamily = RegentFonts.Geist,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )

    val Mono = TextStyle(
        fontFamily = RegentFonts.GeistMono,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        fontFeatureSettings = "tnum",
    )

    val MonoSmall = TextStyle(
        fontFamily = RegentFonts.GeistMono,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontFeatureSettings = "tnum",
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
