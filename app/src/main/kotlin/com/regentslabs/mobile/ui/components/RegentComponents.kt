package com.regentslabs.mobile.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.regentslabs.mobile.ui.theme.LocalReduceMotion
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun RegentCard(
    modifier: Modifier = Modifier,
    containerColor: Color = RegentColors.Surface,
    borderColor: Color = RegentColors.Border,
    contentPadding: PaddingValues = PaddingValues(RegentDimens.Space16),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(RegentDimens.CardRadius)
    val base = modifier
        .clip(shape)
        .background(containerColor)
        .border(1.dp, borderColor, shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Column(
        modifier = base.padding(contentPadding),
        content = content,
    )
}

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
        targetValue = if (pressed && !reduceMotion) 0.97f else 1f,
        label = "primaryButtonScale",
    )

    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        shape = CircleShape,
        interactionSource = interactionSource,
        colors = ButtonDefaults.buttonColors(
            containerColor = accentColor,
            contentColor = contentColor,
            disabledContainerColor = RegentColors.Track,
            disabledContentColor = RegentColors.TextSubtle,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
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
        Text(text = text, style = RegentType.SemiBold, color = if (enabled) contentColor else RegentColors.TextSubtle)
    }
}

@Composable
fun RegentSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    borderColor: Color = RegentColors.Border,
    textColor: Color = RegentColors.Chrome,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = RegentColors.Surface,
            contentColor = textColor,
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = RegentDimens.ButtonMinHeight),
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = RegentType.Medium, color = textColor)
    }
}

@Composable
fun RegentStatusPill(
    label: String,
    color: Color = LocalRegentChapter.current.key,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val mod = modifier
        .clip(CircleShape)
        .background(color.copy(alpha = RegentColors.TintFillAlpha))
        .border(1.dp, color.copy(alpha = 0.28f), CircleShape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 10.dp, vertical = 5.dp)

    Text(
        text = label,
        style = RegentType.Caption.copy(color = color),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = mod,
    )
}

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
            text = text.uppercase(),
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
    valueColor: Color = RegentColors.Prose,
    mono: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = RegentType.Caption, color = RegentColors.TextMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = if (mono) RegentType.Mono else RegentType.Medium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun RegentEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val chapter = LocalRegentChapter.current
    RegentCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(chapter.keyTintFill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = chapter.key, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(text = title, style = RegentType.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = RegentType.Body,
                color = RegentColors.TextMuted,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(16.dp))
                RegentPrimaryButton(
                    text = actionLabel,
                    onClick = onAction,
                    accentColor = chapter.key,
                    contentColor = RegentColors.OnAccent,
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
    val imageBitmap by produceState<ImageBitmap?>(initialValue = null, payload) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val px = 512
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
            }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(RegentDimens.InputRadius),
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
 * Full-screen privacy & biometric unlock curtain displayed when returning to Regents
 * past the 30-second background grace window under Biometric Lock or Strict Privacy Mode.
 * Blocks all pointer events (taps, drags, scrolls) from passing through to underlying UI.
 */
@Composable
fun RegentPrivacyCurtain(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chapter = LocalRegentChapter.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RegentColors.Bg)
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
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(chapter.keyTintFill)
                    .border(1.dp, chapter.key.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "Locked",
                    tint = chapter.key,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(text = "Regents Locked", style = RegentType.Display, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Authenticate with biometrics or your device screen lock to reveal balances and private chats.",
                style = RegentType.Body,
                color = RegentColors.TextMuted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            RegentPrimaryButton(
                text = "Unlock Regents",
                onClick = onUnlock,
                accentColor = chapter.key,
                contentColor = RegentColors.OnAccent,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
