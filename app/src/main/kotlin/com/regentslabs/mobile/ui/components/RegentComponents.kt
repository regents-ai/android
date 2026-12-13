package com.regentslabs.mobile.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import com.regentslabs.mobile.ui.theme.LocalRegentPalette
import com.regentslabs.mobile.ui.theme.YukonTileTone
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.regentslabs.mobile.data.hardware.NotificationAccessState
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.min

/**
 * The official Regents 5×3 geometric pixel crown mark (exact 1:1 port of iOS `RegentEmblem`).
 * Row 0: cols 0, 2, 4. Rows 1 & 2: cols 0..4. Each cell inset by `unit * 0.025`.
 */
@Composable
fun RegentEmblem(
    modifier: Modifier = Modifier.size(width = 40.dp, height = 24.dp),
    color: Color = LocalRegentChapter.current.key,
) {
    Canvas(modifier = modifier) {
        val unit = min(size.width / 5f, size.height / 3f)
        val originX = (size.width - unit * 5f) * 0.5f
        val originY = (size.height - unit * 3f) * 0.5f
        val inset = unit * 0.025f
        val cellSize = (unit - inset * 2f).coerceAtLeast(0.5f)

        for (row in 0 until 3) {
            for (col in 0 until 5) {
                if (row > 0 || col % 2 == 0) {
                    drawRect(
                        color = color,
                        topLeft = Offset(
                            x = originX + col * unit + inset,
                            y = originY + row * unit + inset,
                        ),
                        size = Size(cellSize, cellSize),
                    )
                }
            }
        }
    }
}

enum class RegentDividerTone {
    RULE,
    BORDER,
}

/**
 * Crisp 1dp architectural hairline rule (`#141312 @ 9%` on Yukon Paper, `#FFFFFF @ 10%` in Obsidian).
 * Neutral architectural hairlines — never neon chapter-colored rules.
 */
@Composable
fun RegentDivider(
    modifier: Modifier = Modifier,
    tone: RegentDividerTone = RegentDividerTone.RULE,
) {
    @Suppress("UNUSED_EXPRESSION")
    tone
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(RegentColors.Border),
    )
}

/**
 * Unboxed vertical list with chapter-colored hairline separators between rows,
 * matching iOS `RegentHairlines`.
 */
@Composable
fun <T> RegentHairlineList(
    items: List<T>,
    modifier: Modifier = Modifier,
    tone: RegentDividerTone = RegentDividerTone.RULE,
    itemContent: @Composable (index: Int, item: T) -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        items.forEachIndexed { idx, item ->
            if (idx > 0) RegentDivider(tone = tone)
            itemContent(idx, item)
        }
    }
}

/**
 * Shared text/number formatting helpers preventing truncation, whitespace shift, and plural bugs.
 * Keeps `Locale.US` for crypto-native USD/USDC consistency across regions.
 */
fun formatCount(count: Int): String = NumberFormat.getIntegerInstance(Locale.US).format(count)

fun pluralize(count: Int, singular: String, plural: String = "${singular}s"): String =
    "${formatCount(count)} ${if (count == 1) singular else plural}"

fun normalizeDisplayName(raw: String): String =
    raw.trim().replace(Regex("\\s+"), " ")

/**
 * Middle-truncates filenames while keeping the trailing version token & file extension intact
 * (e.g., `Q3 Board Deck — FINAL (revised) v12 [approved by legal].pdf` -> `Q3 Board…al].pdf`).
 */
fun middleTruncateFileName(fileName: String, maxChars: Int = 24): String {
    val clean = normalizeDisplayName(fileName)
    if (clean.length <= maxChars || maxChars < 8) return clean
    val dotIdx = clean.lastIndexOf('.')
    val hasExt = dotIdx > 0 && dotIdx < clean.lastIndex && (clean.length - dotIdx) <= 8
    val ext = if (hasExt) clean.substring(dotIdx) else ""
    val stem = if (hasExt) clean.substring(0, dotIdx) else clean
    val budget = (maxChars - 1 - ext.length).coerceAtLeast(4)
    val headLen = ((budget + 1) / 2).coerceAtLeast(2)
    val tailLen = (budget - headLen).coerceAtLeast(2)
    if (stem.length <= headLen + tailLen) return clean
    return "${stem.take(headLen).trimEnd()}…${stem.takeLast(tailLen).trimStart()}$ext"
}

/**
 * Virtualized card-slice wrapper for `LazyColumn` `itemsIndexed(...)` rows:
 * renders the crisp Yukon rounded white card frame (top corners on first row, bottom corners on
 * last row, single seamless 1dp hairline between adjacent rows) without nesting a non-lazy `Column`.
 */
@Composable
fun RegentCardSlice(
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
    containerColor: Color = RegentColors.Surface,
    borderColor: Color = RegentColors.CardBorder,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(
        topStart = if (isFirst) RegentDimens.CardRadius else 0.dp,
        topEnd = if (isFirst) RegentDimens.CardRadius else 0.dp,
        bottomStart = if (isLast) RegentDimens.CardRadius else 0.dp,
        bottomEnd = if (isLast) RegentDimens.CardRadius else 0.dp,
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .then(
                if (isFirst && isLast) {
                    Modifier.border(1.dp, borderColor, shape)
                } else {
                    Modifier
                }
            )
            .padding(contentPadding),
    ) {
        if (!isFirst) {
            RegentDivider(tone = RegentDividerTone.BORDER)
        }
        content()
    }
}

/**
 * Unboxed key-value fact row matching iOS `RegentFactRow` (12dp vertical padding, muted 14sp label, white value).
 * Stacks vertically at large accessibility font scales (`>= 1.4x`) so financial amounts never truncate.
 */
@Composable
fun RegentFactRow(
    label: String,
    modifier: Modifier = Modifier,
    valueContent: @Composable () -> Unit,
) {
    val largeFont = LocalDensity.current.fontScale >= 1.4f
    if (largeFont) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = RegentType.Body14,
                color = RegentColors.TextMuted,
            )
            valueContent()
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = RegentType.Body14,
                color = RegentColors.TextMuted,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            valueContent()
        }
    }
}

@Composable
fun RegentFactRow(
    label: String,
    value: String,
    mono: Boolean = false,
    modifier: Modifier = Modifier,
) {
    RegentFactRow(label = label, modifier = modifier) {
        Text(
            text = value,
            style = if (mono) RegentType.Mono else RegentType.Medium.copy(fontSize = 15.sp),
            color = RegentColors.Chrome,
            softWrap = true,
            textAlign = if (LocalDensity.current.fontScale >= 1.4f) TextAlign.Start else TextAlign.End,
        )
    }
}

/**
 * Inline copyable mono label with 1.5s mint checkmark feedback (exact port of iOS `RegentCopyButton.labeled`).
 */
@Composable
fun RegentCopyLabel(
    valueToCopy: String,
    displayLabel: String,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var copyTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(copyTick) {
        if (copyTick > 0) {
            delay(1500L)
            copied = false
        }
    }

    val fg = if (copied) RegentColors.Success else RegentColors.Chrome
    Row(
        modifier = modifier
            .clip(CircleShape)
            .clickable {
                clipboard.setText(AnnotatedString(valueToCopy))
                copied = true
                copyTick += 1
            }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = if (copied) "Copied" else displayLabel,
            style = RegentType.Mono,
            color = fg,
            maxLines = 1,
        )
        Icon(
            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            contentDescription = "Copy $displayLabel",
            tint = fg,
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * Translucent circular action disc matching iOS `.regentDisc(diameter)` (white @ 15% Track fill, crisp white icon).
 */
@Composable
fun RegentActionDisc(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    diameter: Dp = 48.dp,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val reduceMotion = LocalReduceMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduceMotion) 0.94f else 1f,
        label = "discScale",
    )

    Box(
        modifier = modifier
            .scale(scale)
            .size(diameter)
            .clip(CircleShape)
            .background(RegentColors.Track)
            .let { mod ->
                if (onClick != null) {
                    mod.clickable(
                        enabled = enabled,
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick,
                    )
                } else mod
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) RegentColors.Chrome else RegentColors.TextSubtle,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Deprecated neon halo removed in Regents Yukon Design System (kept as zero-footprint stub for binary compatibility).
 */
@Composable
fun RegentBalanceGlow(
    modifier: Modifier = Modifier,
    color: Color = LocalRegentChapter.current.glow,
) {
    @Suppress("UNUSED_EXPRESSION")
    modifier; color
}

/**
 * Segmented capsule picker (Yukon architectural style: high-contrast Chrome active fill + OnChrome text, Track inactive fill).
 */
@Composable
fun <T> RegentPillPicker(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    icon: ((T) -> ImageVector?)? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val bg = if (isSelected) RegentColors.Chrome else RegentColors.Track
            val fg = if (isSelected) RegentColors.OnChrome else RegentColors.TextMuted
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(CircleShape)
                    .background(bg)
                    .clickable(enabled = enabled) { onSelect(option) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val glyph = icon?.invoke(option)
                if (glyph != null) {
                    Icon(
                        imageVector = glyph,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = label(option),
                    style = RegentType.Medium.copy(fontSize = 13.sp),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun RegentCard(
    modifier: Modifier = Modifier,
    containerColor: Color = RegentColors.Surface,
    borderColor: Color = RegentColors.CardBorder,
    contentPadding: PaddingValues = PaddingValues(RegentDimens.Space16),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = LocalRegentPalette.current.isDark
    val shape = RoundedCornerShape(RegentDimens.CardRadius)
    val shadowElevation = if (!isDark && containerColor == RegentColors.Surface) 2.dp else 0.dp
    val base = modifier
        .let {
            if (shadowElevation > 0.dp) {
                it.shadow(
                    elevation = shadowElevation,
                    shape = shape,
                    ambientColor = Color(0x14141312),
                    spotColor = Color(0x14141312),
                    clip = false,
                )
            } else it
        }
        .clip(shape)
        .background(containerColor)
        .border(1.dp, borderColor, shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Column(
        modifier = base.padding(contentPadding),
        content = content,
    )
}

/**
 * Solid white pill CTA matching iOS `RegentPrimaryButtonStyle` (`#FFFFFF` fill, `#1C1C1C` Geist-SemiBold 16sp text).
 */
@Composable
fun RegentPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    accentColor: Color = RegentColors.Chrome,
    contentColor: Color = RegentColors.OnChrome,
) {
    val reduceMotion = LocalReduceMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduceMotion) 0.97f else 1f,
        label = "primaryButtonScale",
    )

    val resolvedContainer = if (pressed && enabled && accentColor == RegentColors.Chrome) {
        RegentColors.ChromePressed
    } else {
        accentColor
    }

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        interactionSource = interactionSource,
        colors = ButtonDefaults.buttonColors(
            containerColor = resolvedContainer,
            contentColor = contentColor,
            disabledContainerColor = RegentColors.PillDone,
            disabledContentColor = RegentColors.OnChrome,
        ),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
        modifier = modifier
            .scale(scale)
            .heightIn(min = RegentDimens.ButtonMinHeight),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = contentColor,
            )
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = RegentType.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Translucent Track pill button matching iOS `RegentSecondaryButtonStyle` (`white @ 15%`, no border, `#FFFFFF` SemiBold 16sp).
 */
@Composable
fun RegentSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    borderColor: Color = Color.Transparent,
    textColor: Color = RegentColors.Chrome,
) {
    val reduceMotion = LocalReduceMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduceMotion) 0.97f else 1f,
        label = "secondaryButtonScale",
    )

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        interactionSource = interactionSource,
        border = if (borderColor != Color.Transparent) BorderStroke(1.dp, borderColor) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = RegentColors.Track,
            contentColor = textColor,
            disabledContainerColor = RegentColors.Track.copy(alpha = RegentColors.Track.alpha * 0.45f),
            disabledContentColor = textColor.copy(alpha = 0.45f),
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        modifier = modifier
            .scale(scale)
            .heightIn(min = RegentDimens.ButtonMinHeight),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = textColor,
            )
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = RegentType.SemiBold,
            color = if (enabled) textColor else textColor.copy(alpha = 0.45f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun RegentStatusPill(
    label: String,
    color: Color = LocalRegentChapter.current.key,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    selected: Boolean? = null,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    stateDescription: String? = null,
) {
    val effectiveColor = if (onClick != null && !enabled) color.copy(alpha = 0.45f) else color
    val pillBackground = if (onClick != null && !enabled) {
        color.copy(alpha = RegentColors.TintFillAlpha * 0.5f)
    } else {
        color.copy(alpha = RegentColors.TintFillAlpha)
    }

    if (onClick != null) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(CircleShape)
                .semantics(mergeDescendants = true) {
                    if (selected != null) {
                        this.selected = selected
                    }
                    if (!stateDescription.isNullOrBlank()) {
                        this.stateDescription = stateDescription
                    }
                }
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ),
        ) {
            RegentStatusPillBody(
                label = label,
                effectiveColor = effectiveColor,
                pillBackground = pillBackground,
                leadingIcon = leadingIcon,
            )
        }
    } else {
        val staticModifier = if (!stateDescription.isNullOrBlank()) {
            modifier.semantics(mergeDescendants = true) {
                this.stateDescription = stateDescription
            }
        } else {
            modifier
        }
        RegentStatusPillBody(
            label = label,
            effectiveColor = effectiveColor,
            pillBackground = pillBackground,
            leadingIcon = leadingIcon,
            modifier = staticModifier,
        )
    }
}

@Composable
private fun RegentStatusPillBody(
    label: String,
    effectiveColor: Color,
    pillBackground: Color,
    leadingIcon: ImageVector?,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(CircleShape)
            .background(pillBackground)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = effectiveColor,
                modifier = Modifier.size(13.dp),
            )
        }
        Text(
            text = label,
            style = RegentType.Caption.copy(color = effectiveColor),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Editorial section eyebrow matching iOS `.regentEyebrowStyle(14)` — preserves natural casing (never ALL-CAPS).
 */
@Composable
fun RegentSectionEyebrow(
    text: String,
    modifier: Modifier = Modifier,
    accent: Color = LocalRegentChapter.current.key,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text,
            style = RegentType.Eyebrow,
            color = accent,
        )
        trailing?.invoke()
    }
}

@Composable
fun RegentMetricRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = RegentColors.Chrome,
    mono: Boolean = false,
) {
    val largeFont = LocalDensity.current.fontScale >= 1.4f
    if (largeFont) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = label, style = RegentType.Body14, color = RegentColors.TextMuted)
            Text(
                text = value,
                style = if (mono) RegentType.Mono else RegentType.Medium.copy(fontSize = 15.sp),
                color = valueColor,
            )
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = RegentType.Body14,
                color = RegentColors.TextMuted,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = if (mono) RegentType.Mono else RegentType.Medium.copy(fontSize = 15.sp),
                color = valueColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
    }
}

/**
 * Crisp Yukon editorial statement empty state card on `#F3F0ED` stone paper.
 */
@Composable
fun RegentEmptyState(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_EXPRESSION")
    icon
    val chapter = LocalRegentChapter.current
    RegentCard(
        contentPadding = PaddingValues(RegentDimens.Space24),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RegentEmblem(
                modifier = Modifier.size(width = 34.dp, height = 20.dp),
                color = chapter.key,
            )
            Text(
                text = title,
                style = RegentType.Display,
                color = RegentColors.Chrome,
                textAlign = TextAlign.Center,
            )
            Text(
                text = message,
                style = RegentType.Body,
                color = RegentColors.TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 300.dp),
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                RegentPrimaryButton(
                    text = actionLabel,
                    onClick = onAction,
                )
            }
        }
    }
}

/**
 * Generates and displays a crisp high-contrast QR code bitmap using ZXing Core.
 */
@Composable
fun QrCodeImage(
    payload: String,
    size: Dp = 220.dp,
    modifier: Modifier = Modifier,
) {
    var encodeFailed by remember(payload) { mutableStateOf(false) }
    val imageBitmap by produceState<ImageBitmap?>(initialValue = null, payload) {
        encodeFailed = false
        value = withContext(Dispatchers.Default) {
            runCatching {
                val px = if (payload.length > 800) 768 else 512
                val hints = mapOf(EncodeHintType.MARGIN to 1)
                val matrix = MultiFormatWriter().encode(payload, BarcodeFormat.QR_CODE, px, px, hints)
                val pixels = IntArray(px * px)
                for (y in 0 until px) {
                    val offset = y * px
                    for (x in 0 until px) {
                        pixels[offset + x] = if (matrix.get(x, y)) 0xFF1C1C1C.toInt() else 0xFFFFFFFF.toInt()
                    }
                }
                Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).apply {
                    setPixels(pixels, 0, px, 0, 0, px, px)
                }.asImageBitmap()
            }.onFailure { encodeFailed = true }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(RegentDimens.CardRadius),
        color = Color.White,
        modifier = modifier.size(size),
    ) {
        val ready = imageBitmap
        if (ready != null) {
            Image(
                bitmap = ready,
                contentDescription = "QR code",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
            )
        } else if (encodeFailed) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Backup payload is too large for a single QR code. Use Copy / Export instead.",
                    style = RegentType.Caption,
                    color = Color(0xFF1C1C1C),
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = RegentColors.Bg,
                )
            }
        }
    }
}

/**
 * Full-screen Obsidian Carbon privacy & biometric unlock curtain displayed when returning to Regents
 * past the 30-second background grace window under Biometric Lock or Strict Privacy Mode.
 * Blocks all pointer events (taps, drags, scrolls) from passing through to underlying UI.
 */
@Composable
fun RegentPrivacyCurtain(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(YukonTileTone.OBSIDIAN_CARBON.top, YukonTileTone.OBSIDIAN_CARBON.bottom),
                ),
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        event.changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            RegentEmblem(
                modifier = Modifier.size(width = 44.dp, height = 26.dp),
                color = Color.White,
            )
            Text(
                text = "Regents Locked",
                style = RegentType.Display,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Authenticate with biometrics or your device screen lock to reveal balances and private chats.",
                style = RegentType.Body,
                color = RegentColors.MineralInkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 300.dp),
            )
            Spacer(Modifier.height(4.dp))
            RegentPrimaryButton(
                text = "Unlock Regents",
                onClick = onUnlock,
                accentColor = Color.White,
                contentColor = Color(0xFF111113),
            )
        }
    }
}

/**
 * Non-intrusive inline opt-in / double-denial recovery notice for Android notification access.
 * Uses icon + color + text (WCAG 1.4.1), 48dp touch target, RTL-aware text direction, and
 * stacks vertically on narrow screens or large accessibility font scales.
 */
@Composable
fun RegentNotificationRecoveryNotice(
    accessState: NotificationAccessState,
    permissionMessage: String,
    blockedMessage: String,
    onEnable: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    enableActionLabel: String = "Enable alerts",
    settingsActionLabel: String = "Open Settings",
) {
    if (accessState == NotificationAccessState.ENABLED) return
    val chapter = LocalRegentChapter.current
    val isBlocked = accessState == NotificationAccessState.BLOCKED_IN_SETTINGS
    val message = if (isBlocked) blockedMessage else permissionMessage
    val actionLabel = if (isBlocked) settingsActionLabel else enableActionLabel
    val onAction = if (isBlocked) onOpenSettings else onEnable
    val density = LocalDensity.current
    val containerWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val stackVertically = containerWidthDp < 360.dp || density.fontScale >= 1.3f

    RegentCard(
        modifier = modifier.fillMaxWidth(),
        borderColor = RegentColors.Warning.copy(alpha = 0.4f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        if (stackVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsOff,
                        contentDescription = null,
                        tint = RegentColors.Warning,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(16.dp),
                    )
                    Text(
                        text = message,
                        style = RegentType.Caption.copy(textDirection = TextDirection.Content),
                        color = RegentColors.Prose,
                        modifier = Modifier.weight(1f),
                    )
                }
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = actionLabel,
                        style = RegentType.SemiBold.copy(fontSize = 13.sp, textDirection = TextDirection.Content),
                        color = chapter.key,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsOff,
                    contentDescription = null,
                    tint = RegentColors.Warning,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = message,
                    style = RegentType.Caption.copy(textDirection = TextDirection.Content),
                    color = RegentColors.Prose,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = actionLabel,
                        style = RegentType.SemiBold.copy(fontSize = 13.sp, textDirection = TextDirection.Content),
                        color = chapter.key,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
