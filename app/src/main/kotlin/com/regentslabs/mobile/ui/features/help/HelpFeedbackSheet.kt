package com.regentslabs.mobile.ui.features.help

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.scale
import com.regentslabs.mobile.BuildConfig
import com.regentslabs.mobile.core.model.RegentHelpTopic
import com.regentslabs.mobile.core.network.FeedbackKind
import com.regentslabs.mobile.core.network.FeedbackSubmissionReceipt
import com.regentslabs.mobile.core.network.FeedbackSubmissionRequest
import com.regentslabs.mobile.core.network.FeedbackSubmitException
import com.regentslabs.mobile.core.network.FeedbackSubmitter
import com.regentslabs.mobile.core.network.PreparedFeedbackImage
import com.regentslabs.mobile.core.security.SecretTripwire
import com.regentslabs.mobile.ui.components.RegentBackdrop
import com.regentslabs.mobile.ui.components.RegentBackdropStyle
import com.regentslabs.mobile.ui.components.RegentCard
import com.regentslabs.mobile.ui.components.RegentDivider
import com.regentslabs.mobile.ui.components.RegentDividerTone
import com.regentslabs.mobile.ui.components.RegentHairlineList
import com.regentslabs.mobile.ui.components.RegentPillPicker
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.components.RegentStatusPill
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Compact circular `?` help icon button displayed near the top-left of every screen.
 * Keeps a subtle 26dp visual badge inside an accessible 40dp touch target tinted with the
 * active chapter accent so it is always reachable without crowding navigation titles.
 */
@Composable
fun RegentHelpButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chapter = LocalRegentChapter.current
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .semantics {
                contentDescription = "Help and feedback"
                role = Role.Button
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(RegentColors.Track)
                .border(1.dp, chapter.key.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "?",
                style = RegentType.SemiBold.copy(fontSize = 13.sp, lineHeight = 14.sp),
                color = chapter.key,
            )
        }
    }
}

/**
 * Consistent modal sheet top toolbar matching iOS Build 24:
 * Leading `Close`, compact `?` outside Help itself, centered title and optional trailing action.
 * Automatically resolves the active Compose Dialog [Window] so screenshots capture the
 * sheet itself rather than the dimmed screen behind it.
 */
@Composable
fun RegentSheetToolbar(
    title: String,
    onDismiss: () -> Unit,
    onOpenHelp: (() -> Unit)?,
    dismissLabel: String = "Close",
    dismissEnabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val localView = LocalView.current
    Layout(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        content = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss, enabled = dismissEnabled) {
                    Text(
                        text = dismissLabel,
                        style = RegentType.Medium,
                        color = RegentColors.Chrome,
                    )
                }
                if (onOpenHelp != null) {
                    RegentHelpButton(
                        onClick = {
                            ActiveHelpWindowCapture.setOverrideWindow(resolveDialogWindow(localView))
                            onOpenHelp()
                        },
                    )
                }
            }
            Text(
                text = title,
                style = RegentType.NavTitle,
                color = RegentColors.Chrome,
                textAlign = TextAlign.Center,
            )
            Box { trailing?.invoke() }
        },
    ) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val (start, heading, end) = children.map { it.measure(loose) }
        val width = constraints.maxWidth
        val titleX = (width - heading.width) / 2
        // Keep the title centered, on its own line if it would cover either control.
        val stacked = titleX < maxOf(start.width, end.width)
        val controlsHeight = maxOf(start.height, end.height)
        val rowHeight = if (stacked) controlsHeight else maxOf(controlsHeight, heading.height)
        layout(width, if (stacked) rowHeight + heading.height else rowHeight) {
            start.placeRelative(0, (rowHeight - start.height) / 2)
            heading.placeRelative(titleX, if (stacked) rowHeight else (rowHeight - heading.height) / 2)
            end.placeRelative(width - end.width, (rowHeight - end.height) / 2)
        }
    }
}

internal object ActiveHelpWindowCapture {
    @Volatile
    private var overrideWindowRef: WeakReference<Window>? = null

    fun setOverrideWindow(window: Window?) {
        overrideWindowRef = window?.let(::WeakReference)
    }

    fun consumeOverrideWindow(): Window? {
        val window = overrideWindowRef?.get()
        overrideWindowRef = null
        return window
    }
}

private fun resolveDialogWindow(view: View?): Window? {
    var parent = view?.parent
    while (parent != null) {
        if (parent is DialogWindowProvider) return parent.window
        parent = (parent as? View)?.parent
    }
    return null
}

/**
 * Captures the active Android window (or active modal sheet dialog window) before opening
 * [HelpAndFeedbackSheet] so the user can optionally attach a screenshot of the exact view
 * they tapped `?` from. Never uploads or persists the image unless the user explicitly attaches and sends.
 */
fun captureWindowScreenshot(
    activity: Activity?,
    onCaptured: (ByteArray?) -> Unit,
) {
    val overrideWin = ActiveHelpWindowCapture.consumeOverrideWindow()
    val window = overrideWin ?: activity?.window
    val decorView = window?.decorView
    if (window == null || decorView == null || decorView.width <= 0 || decorView.height <= 0) {
        onCaptured(null)
        return
    }
    val bitmap = runCatching {
        Bitmap.createBitmap(decorView.width, decorView.height, Bitmap.Config.ARGB_8888)
    }.getOrNull()
    if (bitmap == null) {
        onCaptured(null)
        return
    }

    fun compressAsync(source: Bitmap) {
        Thread {
            val encoded = runCatching { encodeScreenshotBitmap(source, maxEdge = 1_440) }.getOrNull()
            source.recycle()
            Handler(Looper.getMainLooper()).post { onCaptured(encoded) }
        }.start()
    }

    runCatching {
        PixelCopy.request(
            window,
            bitmap,
            { copyResult ->
                if (copyResult == PixelCopy.SUCCESS) {
                    compressAsync(bitmap)
                } else {
                    val drawn = runCatching {
                        val canvas = Canvas(bitmap)
                        decorView.draw(canvas)
                        true
                    }.getOrDefault(false)
                    if (drawn) {
                        compressAsync(bitmap)
                    } else {
                        bitmap.recycle()
                        onCaptured(null)
                    }
                }
            },
            Handler(Looper.getMainLooper()),
        )
    }.onFailure {
        val drawn = runCatching {
            val canvas = Canvas(bitmap)
            decorView.draw(canvas)
            true
        }.getOrDefault(false)
        if (drawn) {
            compressAsync(bitmap)
        } else {
            bitmap.recycle()
            onCaptured(null)
        }
    }
}

private fun encodeScreenshotBitmap(bitmap: Bitmap, maxEdge: Int): ByteArray? {
    val longest = max(bitmap.width, bitmap.height)
    val scaled = if (longest > maxEdge && longest > 0) {
        val ratio = maxEdge.toFloat() / longest.toFloat()
        bitmap.scale(
            width = max(1, (bitmap.width * ratio).roundToInt()),
            height = max(1, (bitmap.height * ratio).roundToInt()),
        )
    } else {
        bitmap
    }
    try {
        val pngOut = ByteArrayOutputStream()
        if (scaled.compress(Bitmap.CompressFormat.PNG, 100, pngOut)) {
            val pngBytes = pngOut.toByteArray()
            if (pngBytes.size <= FeedbackSubmitter.MAX_SINGLE_IMAGE_BYTES) return pngBytes
        }
        for (quality in listOf(86, 72, 58)) {
            val jpgOut = ByteArrayOutputStream()
            if (scaled.compress(Bitmap.CompressFormat.JPEG, quality, jpgOut)) {
                val jpgBytes = jpgOut.toByteArray()
                if (jpgBytes.size <= FeedbackSubmitter.MAX_SINGLE_IMAGE_BYTES) return jpgBytes
            }
        }
        return null
    } finally {
        if (scaled !== bitmap) scaled.recycle()
    }
}

private suspend fun preparePickedImage(
    context: Context,
    uri: Uri,
): PreparedFeedbackImage? = withContext(Dispatchers.IO) {
    val displayName = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "screenshot.jpg"

    val rawBytes = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }.getOrNull() ?: return@withContext null
    if (rawBytes.isEmpty()) return@withContext null

    // Decode & re-encode via BitmapFactory so EXIF/GPS metadata is stripped before upload.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

    var sampleSize = 1
    val maxDim = max(bounds.outWidth, bounds.outHeight)
    while (maxDim / sampleSize > FeedbackSubmitter.MAX_IMAGE_EDGE_PIXELS * 2) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
        ?: return@withContext null

    try {
        val encoded = encodeScreenshotBitmap(decoded, maxEdge = FeedbackSubmitter.MAX_IMAGE_EDGE_PIXELS)
            ?: return@withContext null
        val isPng = encoded.size >= 4 &&
            encoded[0] == 0x89.toByte() &&
            encoded[1] == 0x50.toByte() &&
            encoded[2] == 0x4E.toByte() &&
            encoded[3] == 0x47.toByte()
        PreparedFeedbackImage(
            filename = displayName,
            contentType = if (isPng) "image/png" else "image/jpeg",
            bytes = encoded,
            isCurrentScreen = false,
        )
    } finally {
        decoded.recycle()
    }
}

private enum class ComposerFeedbackKind(val label: String, val wire: FeedbackKind) {
    FEEDBACK("Feedback", FeedbackKind.FEEDBACK),
    BUG_REPORT("Bug Report", FeedbackKind.BUG_REPORT),
}

private data class LocalAttachment(
    val id: String,
    val payload: PreparedFeedbackImage,
    val thumbnail: Bitmap?,
)

/**
 * Contextual per-screen Help & Cloak-style Direct Feedback bottom sheet.
 * Opens directly to guidance tailored for [topic], followed by a direct feedback & bug-report
 * composer supporting an optional auto-captured screenshot of the active view plus photo-picker
 * attachments, secret tripwire scrubbing, and live submission to `sentinel.regents.sh/api/feedback`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpAndFeedbackSheet(
    topic: RegentHelpTopic,
    initialScreenPng: ByteArray?,
    isOnline: Boolean = true,
    isLocalOnly: Boolean = false,
    hideBalances: Boolean = false,
    onSubmitFeedback: suspend (FeedbackSubmissionRequest) -> Result<FeedbackSubmissionReceipt>,
    onOpenUrl: (String) -> Unit,
    onOpenTrioSetup: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val feedbackCard = remember { BringIntoViewRequester() }

    val screenThumb = remember(initialScreenPng) {
        initialScreenPng?.let { bytes ->
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }.getOrNull()
        }
    }

    var selectedKind by remember { mutableStateOf(ComposerFeedbackKind.FEEDBACK) }
    var message by remember { mutableStateOf("") }
    var includeCurrentScreen by remember { mutableStateOf(false) }
    var pickedImages by remember { mutableStateOf<List<LocalAttachment>>(emptyList()) }
    var isSending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var detectedSecretKinds by remember { mutableStateOf<List<String>>(emptyList()) }
    var sentReceipt by remember { mutableStateOf<FeedbackSubmissionReceipt?>(null) }
    var statusNote by remember { mutableStateOf<String?>(null) }

    val activeAttachments = remember(includeCurrentScreen, initialScreenPng, pickedImages) {
        buildList {
            if (includeCurrentScreen && initialScreenPng != null) {
                add(
                    PreparedFeedbackImage(
                        filename = "regents-android-${topic.name.lowercase(Locale.US)}.png",
                        contentType = "image/png",
                        bytes = initialScreenPng,
                        isCurrentScreen = true,
                    ),
                )
            }
            pickedImages.forEach { add(it.payload) }
        }
    }
    val totalAttachmentBytes = remember(activeAttachments) {
        activeAttachments.sumOf { it.bytes.size }
    }
    val canAddMoreImages = activeAttachments.size < FeedbackSubmitter.MAX_DIRECT_IMAGES

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            sendError = null
            val prepared = preparePickedImage(context, uri)
            if (prepared == null) {
                sendError = "Couldn't prepare that image (must be PNG or JPEG under 4 MB)."
                return@launch
            }
            if (activeAttachments.size >= FeedbackSubmitter.MAX_DIRECT_IMAGES) {
                sendError = "Direct send supports up to ${FeedbackSubmitter.MAX_DIRECT_IMAGES} images."
                return@launch
            }
            if (totalAttachmentBytes + prepared.bytes.size > FeedbackSubmitter.MAX_TOTAL_IMAGE_BYTES) {
                sendError = "Total attached images cannot exceed 10 MB."
                return@launch
            }
            val thumb = withContext(Dispatchers.Default) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    BitmapFactory.decodeByteArray(prepared.bytes, 0, prepared.bytes.size, opts)
                }.getOrNull()
            }
            pickedImages = pickedImages + LocalAttachment(
                id = "${System.nanoTime()}-${pickedImages.size}",
                payload = prepared,
                thumbnail = thumb,
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSending) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Bg,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius)),
        ) {
            RegentBackdrop(
                chapter = chapter,
                style = RegentBackdropStyle.GLOWS,
                modifier = Modifier.matchParentSize(),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                RegentSheetToolbar(
                    title = "Help & Feedback",
                    onDismiss = onDismiss,
                    dismissEnabled = !isSending,
                    onOpenHelp = null,
                    trailing = {
                        TextButton(
                            onClick = {
                                scope.launch { feedbackCard.bringIntoView() }
                            },
                        ) {
                            Text("Feedback ↓", style = RegentType.Medium, color = chapter.key)
                        }
                    },
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(top = 6.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // --- Section 1: Contextual Help for Current View ---
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RegentSectionEyebrow("Help · This View", accent = chapter.key)
                        Text(
                            text = topic.screenTitle,
                            style = RegentType.Display.copy(fontSize = 24.sp),
                            color = RegentColors.Chrome,
                        )
                        Text(
                            text = topic.summary,
                            style = RegentType.Body14.copy(textDirection = TextDirection.Content),
                            color = RegentColors.Prose,
                        )
                    }

                    RegentCard(borderColor = RegentColors.Success.copy(alpha = 0.35f)) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = RegentColors.Success,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(18.dp),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "Privacy Boundary",
                                    style = RegentType.SemiBold.copy(fontSize = 13.sp),
                                    color = RegentColors.Success,
                                )
                                Text(
                                    text = topic.privacyNote,
                                    style = RegentType.Caption.copy(textDirection = TextDirection.Content),
                                    color = RegentColors.Prose,
                                )
                            }
                        }
                    }

                    RegentHairlineList(
                        items = topic.tips,
                        tone = RegentDividerTone.BORDER,
                    ) { _, tip ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = tip.title,
                                style = RegentType.SemiBold.copy(fontSize = 14.sp),
                                color = RegentColors.Chrome,
                            )
                            Text(
                                text = tip.detail,
                                style = RegentType.Body14.copy(textDirection = TextDirection.Content),
                                color = RegentColors.TextMuted,
                            )
                        }
                    }

                    // Airplane Mode / Offline posture note (1:1 parity with iOS Build 24)
                    RegentCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AirplanemodeActive,
                                contentDescription = null,
                                tint = RegentColors.Success,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(17.dp),
                            )
                            Text(
                                text = topic.offlineNote,
                                style = RegentType.Caption.copy(textDirection = TextDirection.Content),
                                color = RegentColors.TextMuted,
                            )
                        }
                    }

                    RegentDivider(tone = RegentDividerTone.RULE)

                    // --- Section 2: Direct Feedback & Optional Screenshot (Cloak-inspired) ---
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RegentSectionEyebrow("Direct Feedback & Bug Report", accent = chapter.key)
                        Text(
                            text = "Regents Android ${BuildConfig.VERSION_NAME} · Send a direct message to the Regents team with an optional screenshot.",
                            style = RegentType.Caption,
                            color = RegentColors.TextMuted,
                        )
                    }

                    if (!isOnline) {
                        RegentCard(
                            borderColor = RegentColors.Warning.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.WifiOff, null, tint = RegentColors.Warning, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "You’re offline. Copy your message or reconnect to send directly.",
                                    style = RegentType.Caption,
                                    color = RegentColors.Warning,
                                )
                            }
                        }
                    } else if (isLocalOnly) {
                        RegentCard(
                            borderColor = RegentColors.Warning.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Lock, null, tint = RegentColors.Warning, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Direct send is paused in Local-Only mode. Copy your message or allow connections in Settings.",
                                    style = RegentType.Caption,
                                    color = RegentColors.Warning,
                                )
                            }
                        }
                    }

                    RegentPillPicker(
                        options = ComposerFeedbackKind.entries,
                        selected = selectedKind,
                        onSelect = { selectedKind = it },
                        label = { it.label },
                    )

                    // Message composer
                    RegentCard(modifier = Modifier.bringIntoViewRequester(feedbackCard)) {
                        BasicTextField(
                            value = message,
                            onValueChange = { next ->
                                message = next.take(FeedbackSubmitter.MAX_MESSAGE_CHARACTERS)
                                if (detectedSecretKinds.isNotEmpty()) detectedSecretKinds = emptyList()
                                if (sendError != null) sendError = null
                            },
                            enabled = !isSending,
                            textStyle = RegentType.Body14.copy(color = RegentColors.Prose),
                            cursorBrush = SolidColor(chapter.key),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { input ->
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 96.dp)
                                            .clip(RoundedCornerShape(RegentDimens.CardRadius))
                                            .background(RegentColors.Bg)
                                            .padding(12.dp),
                                    ) {
                                        if (message.isEmpty()) {
                                            Text(
                                                text = "Share feedback or report a bug…",
                                                style = RegentType.Body14,
                                                color = RegentColors.TextMuted.copy(alpha = 0.72f),
                                            )
                                        }
                                        input()
                                    }
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "View: ${topic.activeViewTag}",
                                            modifier = Modifier.padding(end = 8.dp),
                                            style = RegentType.Mono.copy(fontSize = 11.sp),
                                            color = RegentColors.TextMuted,
                                        )
                                        Text(
                                            text = "${message.length} / ${FeedbackSubmitter.MAX_MESSAGE_CHARACTERS}",
                                            style = RegentType.Mono.copy(fontSize = 11.sp),
                                            color = RegentColors.TextMuted,
                                        )
                                    }
                                }
                            },
                        )
                    }

                    // Optional screenshot attachment card (current screen snapshot + photo picker)
                    RegentCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Screenshots (optional)",
                                style = RegentType.SemiBold.copy(fontSize = 14.sp),
                                color = RegentColors.Chrome,
                            )
                            Text(
                                text = "${activeAttachments.size}/${FeedbackSubmitter.MAX_DIRECT_IMAGES} · ${formatCompactBytes(totalAttachmentBytes)}",
                                style = RegentType.Mono.copy(fontSize = 11.sp),
                                color = if (totalAttachmentBytes > FeedbackSubmitter.MAX_TOTAL_IMAGE_BYTES) {
                                    RegentColors.Error
                                } else {
                                    RegentColors.TextMuted
                                },
                            )
                        }

                        if (initialScreenPng != null) {
                            if (!hideBalances && topic.exposesFinancialBalances) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Visibility,
                                        contentDescription = null,
                                        tint = RegentColors.Warning,
                                        modifier = Modifier.padding(top = 1.dp).size(14.dp),
                                    )
                                    Text(
                                        text = "Balances are currently visible. Enable Balance Shield before attaching screenshots if you prefer to hide totals.",
                                        style = RegentType.Caption,
                                        color = RegentColors.Warning,
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(RegentDimens.CardRadius))
                                    .background(RegentColors.Bg)
                                    .border(
                                        width = 1.dp,
                                        color = if (includeCurrentScreen) chapter.key.copy(alpha = 0.6f) else RegentColors.Border,
                                        shape = RoundedCornerShape(RegentDimens.CardRadius),
                                    )
                                    .clickable(enabled = !isSending) {
                                        if (!includeCurrentScreen && !canAddMoreImages) {
                                            sendError = "Remove an image first (max ${FeedbackSubmitter.MAX_DIRECT_IMAGES})."
                                        } else {
                                            includeCurrentScreen = !includeCurrentScreen
                                            sendError = null
                                        }
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (screenThumb != null) {
                                    Image(
                                        bitmap = screenThumb.asImageBitmap(),
                                        contentDescription = "Current screen preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 38.dp, height = 56.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .border(1.dp, RegentColors.Border, RoundedCornerShape(6.dp)),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.ScreenshotMonitor,
                                        contentDescription = null,
                                        tint = chapter.key,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Current screen (${topic.screenTitle})",
                                        style = RegentType.Medium.copy(fontSize = 13.sp),
                                        color = RegentColors.Chrome,
                                    )
                                    Text(
                                        text = if (includeCurrentScreen) {
                                            "Attached · ${formatCompactBytes(initialScreenPng.size)}"
                                        } else {
                                            "Tap to attach · ${formatCompactBytes(initialScreenPng.size)}"
                                        },
                                        style = RegentType.Caption,
                                        color = if (includeCurrentScreen) chapter.key else RegentColors.TextMuted,
                                    )
                                }
                                RegentStatusPill(
                                    label = if (includeCurrentScreen) "Attached ✓" else "Attach",
                                    color = if (includeCurrentScreen) chapter.key else RegentColors.TextMuted,
                                )
                            }
                        }

                        if (pickedImages.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pickedImages.forEach { item ->
                                    Box(
                                        modifier = Modifier
                                            .size(width = 64.dp, height = 76.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(RegentColors.Bg)
                                            .border(1.dp, RegentColors.Border, RoundedCornerShape(8.dp)),
                                    ) {
                                        item.thumbnail?.let { bmp ->
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = item.payload.filename,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(3.dp)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(RegentColors.Bg.copy(alpha = 0.85f))
                                                .clickable(enabled = !isSending) {
                                                    pickedImages = pickedImages.filterNot { it.id == item.id }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Remove screenshot",
                                                tint = RegentColors.Chrome,
                                                modifier = Modifier.size(12.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(RegentColors.Track)
                                .clickable(enabled = !isSending && canAddMoreImages) {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = null,
                                tint = if (canAddMoreImages) RegentColors.Chrome else RegentColors.TextMuted,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (canAddMoreImages) "Add screenshot from gallery" else "Maximum 4 images attached",
                                style = RegentType.Medium.copy(fontSize = 13.sp),
                                color = if (canAddMoreImages) RegentColors.Chrome else RegentColors.TextMuted,
                            )
                        }
                    }

                    // Secret Tripwire alert with 1-tap Scrub Secrets
                    if (detectedSecretKinds.isNotEmpty()) {
                        RegentCard(borderColor = RegentColors.Warning.copy(alpha = 0.65f)) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = RegentColors.Warning,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Possible secret detected (${detectedSecretKinds.joinToString(", ")})",
                                        style = RegentType.SemiBold.copy(fontSize = 13.sp),
                                        color = RegentColors.Warning,
                                    )
                                    Text(
                                        text = "Scrub detected secrets before sending to Regents.",
                                        style = RegentType.Caption,
                                        color = RegentColors.Prose,
                                    )
                                    RegentStatusPill(
                                        label = "Scrub Secrets",
                                        color = RegentColors.Warning,
                                        onClick = {
                                            val result = SecretTripwire.scrub(message)
                                            message = result.scrubbedText
                                            detectedSecretKinds = emptyList()
                                            sendError = null
                                            statusNote = "Scrubbed ${result.scrubbedCount} secret(s) — review and tap Send."
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Error message
                    sendError?.let { err ->
                        Text(
                            text = err,
                            style = RegentType.Body14,
                            color = RegentColors.Error,
                        )
                    }

                    // Sent confirmation receipt
                    sentReceipt?.let { receipt ->
                        RegentCard(borderColor = RegentColors.Success.copy(alpha = 0.6f)) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = RegentColors.Success,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Feedback sent",
                                        style = RegentType.SemiBold.copy(fontSize = 14.sp),
                                        color = RegentColors.Success,
                                    )
                                    Text(
                                        text = "Receipt ${receipt.id} · ${receipt.attachmentCount} screenshot(s)",
                                        style = RegentType.Mono.copy(fontSize = 11.sp),
                                        color = RegentColors.Chrome,
                                    )
                                }
                            }
                        }
                    }

                    statusNote?.let { note ->
                        Text(
                            text = note,
                            style = RegentType.Caption,
                            color = chapter.key,
                        )
                    }

                    // Primary Send CTA
                    val canSend = !isSending && isOnline && !isLocalOnly && (message.isNotBlank() || activeAttachments.isNotEmpty())
                    RegentPrimaryButton(
                        text = when {
                            isSending -> "Sending…"
                            selectedKind == ComposerFeedbackKind.BUG_REPORT -> "Send Bug Report"
                            message.isBlank() && activeAttachments.isNotEmpty() -> "Send Screenshot"
                            else -> "Send Feedback"
                        },
                        loading = isSending,
                        enabled = canSend,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                isSending = true
                                sendError = null
                                detectedSecretKinds = emptyList()
                                statusNote = null
                                val req = FeedbackSubmissionRequest(
                                    kind = if (message.isBlank() && activeAttachments.isNotEmpty()) {
                                        FeedbackKind.SCREENSHOT
                                    } else {
                                        selectedKind.wire
                                    },
                                    message = message,
                                    appVersion = BuildConfig.VERSION_NAME,
                                    activeView = topic.activeViewTag,
                                    platform = "android",
                                    attachments = activeAttachments,
                                )
                                onSubmitFeedback(req)
                                    .onSuccess { receipt ->
                                        sentReceipt = receipt
                                        message = ""
                                        includeCurrentScreen = false
                                        pickedImages = emptyList()
                                    }
                                    .onFailure { err ->
                                        if (err is FeedbackSubmitException.SecretsDetected) {
                                            detectedSecretKinds = err.secretKinds
                                        }
                                        sendError = err.message ?: "Could not send feedback."
                                    }
                                isSending = false
                            }
                        },
                    )

                    // Quick alternative channels matching Cloak Desktop FeedbackPane
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FeedbackChannelPill(
                            icon = Icons.Rounded.ContentCopy,
                            label = "Copy text",
                            enabled = message.isNotBlank(),
                            onClick = {
                                clipboard.setText(AnnotatedString(message.trim()))
                                statusNote = "Copied feedback text"
                            },
                        )
                        FeedbackChannelPill(
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            label = "Patchbay",
                            onClick = { onOpenUrl(FeedbackSubmitter.PATCHBAY_URL) },
                        )
                        FeedbackChannelPill(
                            icon = Icons.Rounded.Email,
                            label = "Email",
                            onClick = {
                                val subject = Uri.encode("Regents Android ${BuildConfig.VERSION_NAME} Feedback (${topic.screenTitle})")
                                val body = Uri.encode(message.trim())
                                val mailto = Intent(
                                    Intent.ACTION_SENDTO,
                                    Uri.parse("mailto:${FeedbackSubmitter.SUPPORT_EMAIL}?subject=$subject&body=$body"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(mailto) }
                                    .onFailure {
                                        clipboard.setText(AnnotatedString(FeedbackSubmitter.SUPPORT_EMAIL))
                                        statusNote = "Copied ${FeedbackSubmitter.SUPPORT_EMAIL}"
                                    }
                            },
                        )
                    }

                    Text(
                        text = "Zero telemetry — nothing leaves your phone until you tap Send. Please leave out API keys, recovery phrases, wallet private keys, and sensitive chat transcripts.",
                        style = RegentType.Caption,
                        color = RegentColors.TextMuted,
                    )

                    RegentDivider(tone = RegentDividerTone.RULE)

                    // --- Section 3: Resources (1:1 parity with iOS Build 24) ---
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RegentSectionEyebrow("Resources", accent = chapter.key)
                        RegentCard {
                            if (topic != RegentHelpTopic.TRIO_SETUP) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onDismiss()
                                            onOpenTrioSetup()
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Devices,
                                        contentDescription = null,
                                        tint = chapter.key,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "Connect Phone, Desktop & Web",
                                        style = RegentType.Medium.copy(fontSize = 14.sp),
                                        color = RegentColors.Chrome,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "3-Step Guide",
                                        style = RegentType.MonoSmall,
                                        color = chapter.key,
                                    )
                                }
                                RegentDivider(tone = RegentDividerTone.BORDER)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenUrl(FeedbackSubmitter.DOCS_URL) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = RegentColors.Chrome,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Regents Documentation",
                                    style = RegentType.Medium.copy(fontSize = 14.sp),
                                    color = RegentColors.Chrome,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = RegentColors.TextMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedbackChannelPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(RegentColors.Track)
            .border(1.dp, RegentColors.Border, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) RegentColors.Chrome else RegentColors.TextMuted.copy(alpha = 0.5f),
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = RegentType.Medium.copy(fontSize = 12.sp),
            color = if (enabled) RegentColors.Chrome else RegentColors.TextMuted.copy(alpha = 0.5f),
        )
    }
}

private fun formatCompactBytes(bytes: Int): String = when {
    bytes <= 0 -> "0 KB"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", max(1.0, bytes / 1024.0))
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
