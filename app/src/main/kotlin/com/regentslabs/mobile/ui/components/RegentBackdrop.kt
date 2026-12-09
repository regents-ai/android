package com.regentslabs.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors

/**
 * Clean architectural canvas for Regents Yukon Design System.
 * Zero neon corner blobs, zero concentric ripple shaders, zero idle animation ticks —
 * renders calm warm stone paper (`#F3F0ED`) in Yukon Paper mode or obsidian (`#121214`) in Obsidian mode.
 */
enum class RegentBackdropStyle {
    PLAIN,
    GLOWS,
    FIELD,
}

@Composable
fun RegentBackdrop(
    chapter: RegentChapter = LocalRegentChapter.current,
    style: RegentBackdropStyle = RegentBackdropStyle.PLAIN,
    clearBottom: Dp = 84.dp,
    modifier: Modifier = Modifier,
) {
    // Keep parameter signature backward-compatible while rendering pure architectural Yukon paper/obsidian ground.
    @Suppress("UNUSED_EXPRESSION")
    chapter; style; clearBottom
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RegentColors.Bg),
    )
}
