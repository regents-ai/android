package com.regentslabs.mobile.ui.features.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import com.regentslabs.mobile.ui.theme.YukonTileTone
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.regentslabs.mobile.core.markdown.InlineSpan
import com.regentslabs.mobile.core.markdown.LatexMathFormatter
import com.regentslabs.mobile.core.markdown.MarkdownBlock
import com.regentslabs.mobile.core.markdown.RegentMarkdownParser
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentFonts
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.delay

/**
 * Rich assistant answer renderer matching Regents iOS 3.0 typography rules:
 * - Long-form prose, code bodies, table cells, and math stay crisp neutral near-white (`RegentColors.Prose`).
 * - Headings, quote rules, links, and code badges carry the active chapter accent cleanly.
 */
@Composable
fun AnswerTextView(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    val chapter = LocalRegentChapter.current
    val blocks = remember(markdown) { RegentMarkdownParser.parse(markdown) }

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> RegentType.Title
                            2 -> RegentType.SectionHeader.copy(fontSize = 16.sp)
                            else -> RegentType.SemiBold
                        }
                        Text(
                            text = buildInlineAnnotated(block.spans, chapter.key),
                            style = style.copy(textDirection = TextDirection.Content),
                            color = if (block.level <= 2) chapter.key else RegentColors.Chrome,
                        )
                    }

                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = buildInlineAnnotated(block.spans, chapter.key),
                            style = RegentType.Body.copy(textDirection = TextDirection.Content),
                            color = RegentColors.Prose,
                        )
                    }

                    is MarkdownBlock.BulletList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            block.items.forEach { item ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Text(
                                        text = "•",
                                        style = RegentType.Body,
                                        color = chapter.key,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                    Text(
                                        text = buildInlineAnnotated(item, chapter.key),
                                        style = RegentType.Body.copy(textDirection = TextDirection.Content),
                                        color = RegentColors.Prose,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    is MarkdownBlock.OrderedList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            block.items.forEach { (num, item) ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Text(
                                        text = "$num.",
                                        style = RegentType.Mono,
                                        color = chapter.key,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                    Text(
                                        text = buildInlineAnnotated(item, chapter.key),
                                        style = RegentType.Body.copy(textDirection = TextDirection.Content),
                                        color = RegentColors.Prose,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    is MarkdownBlock.BlockQuote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(RegentColors.SurfaceElevated)
                                .padding(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(22.dp)
                                    .background(chapter.key),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = buildInlineAnnotated(block.spans, chapter.key),
                                style = RegentType.Body.copy(textDirection = TextDirection.Content),
                                color = RegentColors.TextMuted,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    is MarkdownBlock.CodeBlock -> {
                        CodeBlockCard(language = block.language, code = block.code)
                    }

                    is MarkdownBlock.PipeTable -> {
                        PipeTableCard(headers = block.headers, rows = block.rows)
                    }

                    is MarkdownBlock.DisplayMath -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(RegentColors.Bg)
                                .border(1.dp, RegentColors.Border, RoundedCornerShape(10.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Text(
                                text = formatPrettyMath(block.expression),
                                style = RegentType.Mono.copy(fontSize = 14.sp, textDirection = TextDirection.Ltr),
                                color = RegentColors.Prose,
                            )
                        }
                    }

                    MarkdownBlock.HorizontalRule -> {
                        HorizontalDivider(color = RegentColors.Border, thickness = 1.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(language: String?, code: String) {
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600L)
            copied = false
        }
    }

    // Obsidian Carbon Yukon mineral code block (`HashSmash` aesthetic)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RegentDimens.CardRadius))
            .background(
                Brush.verticalGradient(
                    listOf(YukonTileTone.OBSIDIAN_CARBON.top, YukonTileTone.OBSIDIAN_CARBON.bottom),
                ),
            )
            .border(1.dp, RegentColors.MineralHighlightBorder, RoundedCornerShape(RegentDimens.CardRadius)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.05f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = (language ?: "code").lowercase(),
                style = RegentType.MonoSmall,
                color = RegentColors.FrontierSparkStatic,
            )
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = "Copy code",
                    tint = if (copied) Color(0xFF5CD6B8) else RegentColors.MineralInkSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
        ) {
            Text(
                text = code,
                style = RegentType.Mono.copy(textDirection = TextDirection.Ltr),
                color = RegentColors.MineralInkPrimary,
            )
        }
    }
}

@Composable
private fun PipeTableCard(headers: List<String>, rows: List<List<String>>) {
    val chapter = LocalRegentChapter.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RegentDimens.CardRadius))
            .background(RegentColors.Bg)
            .border(1.dp, RegentColors.Border, RoundedCornerShape(RegentDimens.CardRadius))
            .horizontalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                headers.forEach { header ->
                    Text(
                        text = header,
                        style = RegentType.SemiBold.copy(fontSize = 13.sp, textDirection = TextDirection.Content),
                        color = chapter.key,
                        modifier = Modifier.width(120.dp),
                    )
                }
            }
            HorizontalDivider(color = RegentColors.Border)
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    headers.indices.forEach { idx ->
                        Text(
                            text = row.getOrElse(idx) { "" },
                            style = RegentType.Body.copy(fontSize = 13.sp, textDirection = TextDirection.Content),
                            color = RegentColors.Prose,
                            modifier = Modifier.width(120.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun buildInlineAnnotated(
    spans: List<InlineSpan>,
    accentColor: androidx.compose.ui.graphics.Color,
): AnnotatedString {
    val chromeColor = RegentColors.Chrome
    val codeBg = RegentColors.Track
    val proseColor = RegentColors.Prose
    return buildAnnotatedString {
        for (span in spans) {
            when (span) {
                is InlineSpan.Text -> append(span.value)
                is InlineSpan.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = chromeColor)) {
                    append(span.value)
                }
                is InlineSpan.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(span.value)
                }
                is InlineSpan.Code -> withStyle(
                    SpanStyle(
                        fontFamily = RegentFonts.GeistMono,
                        background = codeBg,
                        color = proseColor,
                        fontSize = 13.sp,
                    ),
                ) {
                    append(" ${span.value} ")
                }
                is InlineSpan.Math -> withStyle(
                    SpanStyle(
                        fontFamily = RegentFonts.GeistMono,
                        color = proseColor,
                    ),
                ) {
                    append(formatPrettyMath(span.expression))
                }
                is InlineSpan.Link -> withLink(
                    LinkAnnotation.Url(
                        url = span.url,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = accentColor,
                                textDecoration = TextDecoration.Underline,
                            ),
                        ),
                    ),
                ) {
                    append(span.label)
                }
            }
        }
    }
}

private fun formatPrettyMath(latex: String): String = LatexMathFormatter.format(latex)
