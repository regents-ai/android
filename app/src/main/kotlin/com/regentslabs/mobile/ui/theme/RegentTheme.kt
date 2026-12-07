package com.regentslabs.mobile.ui.theme

import android.provider.Settings
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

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
    reduceMotionOverride: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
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

    val colorScheme = remember(chapter) {
        darkColorScheme(
            primary = chapter.key,
            onPrimary = RegentColors.OnAccent,
            primaryContainer = chapter.glowRest,
            onPrimaryContainer = RegentColors.Chrome,
            secondary = RegentColors.Chrome,
            onSecondary = RegentColors.OnChrome,
            tertiary = RegentColors.Success,
            onTertiary = RegentColors.OnAccent,
            background = RegentColors.Bg,
            onBackground = RegentColors.Prose,
            surface = RegentColors.Surface,
            onSurface = RegentColors.Prose,
            surfaceVariant = RegentColors.SurfaceElevated,
            onSurfaceVariant = RegentColors.TextMuted,
            outline = RegentColors.Border,
            outlineVariant = RegentColors.Track,
            error = RegentColors.Error,
            onError = RegentColors.OnAccent,
        )
    }

    CompositionLocalProvider(
        LocalRegentChapter provides chapter,
        LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RegentType.Material3Typography,
            shapes = RegentShapes,
            content = content,
        )
    }
}
