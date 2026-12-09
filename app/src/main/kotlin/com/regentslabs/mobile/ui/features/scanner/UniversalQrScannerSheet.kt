package com.regentslabs.mobile.ui.features.scanner

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.regentslabs.mobile.ui.components.RegentPrimaryButton
import com.regentslabs.mobile.ui.components.RegentSecondaryButton
import com.regentslabs.mobile.ui.components.RegentSectionEyebrow
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Universal QR scanner covering all 4 Regents QR families:
 * 1. regents.sh / Cloak Desktop Sign-In
 * 2. Cloak Desktop LAN/Tailscale Pairing
 * 3. SIWA Agent Pairing
 * 4. Base USDC / EIP-681 Payments
 *
 * Powered by CameraX + on-device ML Kit Barcode Scanning, plus Photo Picker import,
 * Torch control, Clipboard Paste, and Manual entry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UniversalQrScannerSheet(
    targetDeviceHint: String? = null,
    onPayloadScanned: (String) -> Unit,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val chapter = LocalRegentChapter.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var manualInput by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    val delivered = remember { AtomicBoolean(false) }

    val deliverOnce: (String) -> Unit = { raw ->
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty() && delivered.compareAndSet(false, true)) {
            onPayloadScanned(trimmed)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val image = InputImage.fromFilePath(context, uri)
            val scanner = BarcodeScanning.getClient(
                BarcodeScannerOptions.Builder()
                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                    .build()
            )
            scanner.process(image)
                .addOnSuccessListener { barcodes ->
                    val value = barcodes.firstOrNull()?.rawValue
                    if (!value.isNullOrBlank()) {
                        deliverOnce(value)
                    } else {
                        statusMessage = "No QR code detected in the selected photo."
                    }
                }
                .addOnFailureListener {
                    statusMessage = "Could not inspect that image for a QR code."
                }
        }.onFailure {
            statusMessage = "Failed to open selected photo."
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RegentSheetToolbar(
                title = "Scan QR",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
                trailing = {
                    if (hasCameraPermission && boundCamera != null) {
                        IconButton(
                            onClick = {
                                torchEnabled = !torchEnabled
                                boundCamera?.cameraControl?.enableTorch(torchEnabled)
                            },
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = "Toggle flashlight",
                                tint = if (torchEnabled) chapter.key else RegentColors.TextMuted,
                            )
                        }
                    }
                },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column {
                    RegentSectionEyebrow(text = "Universal Scanner", accent = chapter.key)
                    Text(
                        text = "Sign in, pair Cloak or agents, or pay Base USDC",
                        style = RegentType.Caption,
                    )
                }

                if (!targetDeviceHint.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(RegentDimens.CardRadius))
                            .background(RegentColors.Success.copy(alpha = RegentColors.TintFillAlpha))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = RegentColors.Success,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = targetDeviceHint,
                            style = RegentType.Caption,
                            color = RegentColors.Chrome,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

            if (hasCameraPermission) {
                CameraQrPreview(
                    onQrDetected = deliverOnce,
                    onCameraBound = { boundCamera = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(RegentDimens.InputRadius))
                        .border(1.5.dp, chapter.key.copy(alpha = 0.55f), RoundedCornerShape(RegentDimens.InputRadius)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(RegentDimens.InputRadius))
                        .background(RegentColors.Bg)
                        .border(1.dp, RegentColors.Border, RoundedCornerShape(RegentDimens.InputRadius)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            tint = chapter.key,
                            modifier = Modifier.size(34.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(text = "Camera access enables instant QR scanning", style = RegentType.Medium)
                        Spacer(Modifier.height(12.dp))
                        RegentPrimaryButton(
                            text = "Enable Camera",
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            accentColor = chapter.key,
                            contentColor = RegentColors.OnAccent,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RegentSecondaryButton(
                    text = "Photo Library",
                    icon = Icons.Rounded.PhotoLibrary,
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
                RegentSecondaryButton(
                    text = "Paste Clipboard",
                    icon = Icons.Rounded.ContentPaste,
                    onClick = {
                        val clip = clipboard.getText()?.text?.trim().orEmpty()
                        if (clip.isNotEmpty()) {
                            deliverOnce(clip)
                        } else {
                            statusMessage = "Clipboard is empty."
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = manualInput,
                    onValueChange = { manualInput = it },
                    placeholder = {
                        Text(
                            "Paste 0x address, ABCD-EFGH, cloak://, or regents.sh link",
                            style = RegentType.Caption,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(RegentDimens.InputRadius),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = chapter.key,
                        unfocusedBorderColor = RegentColors.Border,
                        focusedTextColor = RegentColors.Chrome,
                        unfocusedTextColor = RegentColors.Chrome,
                    ),
                    modifier = Modifier.weight(1f),
                )
                RegentPrimaryButton(
                    text = "Go",
                    enabled = manualInput.isNotBlank(),
                    onClick = { deliverOnce(manualInput) },
                    accentColor = chapter.key,
                    contentColor = RegentColors.OnAccent,
                )
            }

            statusMessage?.let { msg ->
                Text(text = msg, style = RegentType.Caption, color = RegentColors.Warning)
            }
            }
        }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraQrPreview(
    onQrDetected: (String) -> Unit,
    onCameraBound: (Camera) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { barcodeScanner.close() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener(
                {
                    val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@addListener
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { analysis ->
                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                val mediaImage = imageProxy.image
                                if (mediaImage == null) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val input = InputImage.fromMediaImage(
                                    mediaImage,
                                    imageProxy.imageInfo.rotationDegrees,
                                )
                                barcodeScanner.process(input)
                                    .addOnSuccessListener { codes ->
                                        val first = codes.firstOrNull()?.rawValue
                                        if (!first.isNullOrBlank()) {
                                            onQrDetected(first)
                                        }
                                    }
                                    .addOnCompleteListener {
                                        imageProxy.close()
                                    }
                            }
                        }

                    runCatching {
                        cameraProvider.unbindAll()
                        val camera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageAnalysis,
                        )
                        onCameraBound(camera)
                    }
                },
                ContextCompat.getMainExecutor(ctx),
            )
            previewView
        },
    )
}
