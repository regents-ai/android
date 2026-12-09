package com.regentslabs.mobile.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val RegentShapes = Shapes(
    extraSmall = RoundedCornerShape(RegentDimens.Space8),
    small = RoundedCornerShape(RegentDimens.CardRadius),
    medium = RoundedCornerShape(RegentDimens.CardRadius),
    large = RoundedCornerShape(RegentDimens.InputRadius),
    extraLarge = RoundedCornerShape(RegentDimens.SheetTopRadius),
)

@Composable
fun RegentTheme(
    chapter: RegentChapter = RegentChapter.LILAC,
    appearance: RegentAppearance = RegentAppearance.YUKON_PAPER,
    reduceMotionOverride: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearance) {
        RegentAppearance.YUKON_PAPER -> false
        RegentAppearance.OBSIDIAN -> true
        RegentAppearance.SYSTEM -> systemDark
    }
    val palette = if (isDark) RegentPalette.Obsidian else RegentPalette.YukonPaper

    val systemReduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val reduceMotion = systemReduceMotion || reduceMotionOverride

    SideEffect {
        val window = (context as? Activity)?.window
        if (window != null && !view.isInEditMode) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    val chapterKey = if (isDark) chapter.darkKey else chapter.lightKey
    val colorScheme = remember(chapter, isDark) {
        if (isDark) {
            darkColorScheme(
                primary = chapterKey,
                onPrimary = palette.onAccent,
                primaryContainer = palette.track,
                onPrimaryContainer = palette.chrome,
                secondary = palette.chrome,
                onSecondary = palette.onChrome,
                tertiary = palette.success,
                onTertiary = palette.onAccent,
                background = palette.bg,
                onBackground = palette.prose,
                surface = palette.surface,
                onSurface = palette.prose,
                surfaceVariant = palette.surfaceElevated,
                onSurfaceVariant = palette.textMuted,
                outline = palette.border,
                outlineVariant = palette.track,
                error = palette.error,
                onError = palette.onAccent,
            )
        } else {
            lightColorScheme(
                primary = chapterKey,
                onPrimary = palette.onAccent,
                primaryContainer = palette.track,
                onPrimaryContainer = palette.chrome,
                secondary = palette.chrome,
                onSecondary = palette.onChrome,
                tertiary = palette.success,
                onTertiary = palette.onAccent,
                background = palette.bg,
                onBackground = palette.prose,
                surface = palette.surface,
                onSurface = palette.prose,
                surfaceVariant = palette.surfaceElevated,
                onSurfaceVariant = palette.textMuted,
                outline = palette.border,
                outlineVariant = palette.track,
                error = palette.error,
                onError = palette.onAccent,
            )
        }
    }

    CompositionLocalProvider(
        LocalRegentPalette provides palette,
        LocalRegentChapter provides chapter,
        LocalReduceMotion provides reduceMotion,
        LocalContentColor provides palette.prose,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RegentType.Material3Typography,
            shapes = RegentShapes,
            content = content,
        )
    }
}
