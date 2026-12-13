package com.regentslabs.mobile.data.hardware

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ContentResolver
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.AtomicFile
import androidx.core.util.readText
import androidx.core.util.writeText
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LiteRtLmJniException
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.DownloadNetworkPolicy
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.network.ChatCompletionChunk
import com.regentslabs.mobile.core.network.OfflineNetworkException
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.ParallelRangeDownloader
import com.regentslabs.mobile.core.network.ParallelRangePlanner
import com.regentslabs.mobile.core.network.ParallelRangeProtocolException
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.security.RegentsModelPathGuard
import com.regentslabs.mobile.data.local.ExitDiagnosticDao
import com.regentslabs.mobile.data.local.ExitDiagnosticEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class NetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    data class Status(
        val isOnline: Boolean = true,
        val isOnWifiOrEthernet: Boolean = false,
        val isUnmetered: Boolean = false,
        val transportLabel: String = "Online",
        val posture: NetworkPosture = NetworkPosture.FAST_UNMETERED,
        val downstreamKbps: Int = 0,
        val upstreamKbps: Int = 0,
        val isDataSaverActive: Boolean = false,
        val isBandwidthConstrained: Boolean = false,
    ) {
        val readyForModelDownload: Boolean
            get() = isOnWifiOrEthernet && isUnmetered && posture == NetworkPosture.FAST_UNMETERED

        val statusPillLabel: String
            get() = when (posture) {
                NetworkPosture.OFFLINE -> "Offline"
                NetworkPosture.CONSTRAINED -> {
                    val reason = when {
                        isBandwidthConstrained -> "Constrained link"
                        isDataSaverActive -> "Data Saver"
                        downstreamKbps in 1..999 -> "Slow link (${downstreamKbps} kbps)"
                        else -> "Low bandwidth"
                    }
                    "$reason · Compact cloud"
                }
                NetworkPosture.METERED -> "$transportLabel · Metered"
                NetworkPosture.FAST_UNMETERED -> transportLabel
            }
    }

    private val _status = MutableStateFlow(readCurrentStatus().also { RegentsHttpFactory.setGlobalNetworkPosture(it.posture) })
    val status: StateFlow<Status> = _status.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateCurrentStatus()
        }

        override fun onLost(network: Network) {
            updateCurrentStatus()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            updateCurrentStatus()
        }
    }

    private fun updateCurrentStatus() {
        val next = readCurrentStatus()
        RegentsHttpFactory.setGlobalNetworkPosture(next.posture)
        _status.value = next
    }

    init {
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
        }
    }

    private fun readCurrentStatus(): Status {
        val active = connectivityManager.activeNetwork
        val caps = connectivityManager.getNetworkCapabilities(active)
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val isValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val wifiOrLan = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val unmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true &&
            !connectivityManager.isActiveNetworkMetered
        val isCongested = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED) == false
        val isBandwidthConstrained = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED) == false
        } else {
            false
        }
        val isDataSaverActive = connectivityManager.restrictBackgroundStatus ==
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        val downstreamKbps = caps?.linkDownstreamBandwidthKbps ?: 0
        val upstreamKbps = caps?.linkUpstreamBandwidthKbps ?: 0
        val posture = NetworkPosture.classify(
            hasInternet = hasInternet,
            isValidated = isValidated,
            isUnmetered = unmetered,
            isCongested = isCongested,
            isBandwidthConstrained = isBandwidthConstrained,
            isDataSaverActive = isDataSaverActive,
            downstreamKbps = downstreamKbps,
        )
        val label = when {
            !posture.isOnline -> "Offline"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Cellular"
            else -> "Online"
        }
        return Status(
            isOnline = posture.isOnline,
            isOnWifiOrEthernet = wifiOrLan,
            isUnmetered = unmetered,
            transportLabel = label,
            posture = posture,
            downstreamKbps = downstreamKbps,
            upstreamKbps = upstreamKbps,
            isDataSaverActive = isDataSaverActive,
            isBandwidthConstrained = isBandwidthConstrained,
        )
    }
}

data class DeviceTelemetrySnapshot(
    val totalRamGb: Double,
    val availableRamGb: Double,
    val isLowMemory: Boolean,
    val meetsLocalModelRamGate: Boolean,
    val thermalLabel: String,
    val thermalSevere: Boolean,
    val deviceLabel: String,
)

class DeviceTelemetry(private val context: Context) {

    fun snapshot(): DeviceTelemetrySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalGb = memInfo.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
        val availGb = memInfo.availMem.toDouble() / (1024.0 * 1024.0 * 1024.0)

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val (thermalLabel, thermalSevere) = when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "Nominal" to false
            PowerManager.THERMAL_STATUS_LIGHT -> "Warm" to false
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate" to false
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe" to true
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical" to true
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN,
            -> "Emergency" to true
            else -> "Nominal" to false
        }

        return DeviceTelemetrySnapshot(
            totalRamGb = totalGb,
            availableRamGb = availGb,
            isLowMemory = memInfo.lowMemory,
            meetsLocalModelRamGate = totalGb >= MIN_ON_DEVICE_RAM_GB,
            thermalLabel = thermalLabel,
            thermalSevere = thermalSevere,
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})",
        )
    }

    suspend fun ingestHistoricalExitReasons(dao: ExitDiagnosticDao) = withContext(Dispatchers.IO) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val reasons = runCatching {
            am.getHistoricalProcessExitReasons(context.packageName, 0, 15)
        }.getOrDefault(emptyList())

        for (info in reasons) {
            val existing = dao.countMatching(info.timestamp, info.reason)
            if (existing > 0) continue
            dao.insert(
                ExitDiagnosticEntity(
                    timestampMs = info.timestamp,
                    reasonCode = info.reason,
                    reasonLabel = mapExitReasonLabel(info.reason),
                    pssKb = info.pss,
                    rssKb = info.rss,
                    description = info.description?.take(240) ?: "Process exited cleanly or reclaimed by OS.",
                )
            )
        }
    }

    private fun mapExitReasonLabel(code: Int): String = when (code) {
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Low Memory (LMK / OOM)"
        ApplicationExitInfo.REASON_CRASH -> "App Crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native Crash"
        ApplicationExitInfo.REASON_ANR -> "Application Not Responding"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "User Closed"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Excessive Resource Usage"
        else -> "Exit #$code"
    }

    companion object {
        // 8 GB Android phones typically report ~7.1–7.5 GB usable memory to ActivityManager.
        const val MIN_ON_DEVICE_RAM_GB = 6.8
    }
}

class LocalSpeechController(context: Context) {
    private val appContext = context.applicationContext
    private val _speakingMessageId = MutableStateFlow<String?>(null)
    val speakingMessageId: StateFlow<String?> = _speakingMessageId.asStateFlow()

    private val lock = Any()
    private var ready = false
    private var tts: TextToSpeech? = null
    private var pendingSpeak: Pair<String, String>? = null

    private fun ensureTts(): TextToSpeech = synchronized(lock) {
        tts?.let { return it }
        var created: TextToSpeech? = null
        created = TextToSpeech(appContext) { status ->
            val ok = (status == TextToSpeech.SUCCESS)
            val queued: Pair<String, String>?
            synchronized(lock) {
                ready = ok
                if (ok) {
                    runCatching { created?.language = Locale.getDefault() }
                } else {
                    // M14: Reset failed TTS instance so subsequent taps can re-initialize instead of staying silent.
                    runCatching { created?.shutdown() }
                    if (tts === created) tts = null
                }
                queued = if (ok) pendingSpeak.also { pendingSpeak = null } else {
                    pendingSpeak = null
                    null
                }
            }
            if (queued != null) {
                _speakingMessageId.value = queued.first
                runCatching { created?.speak(queued.second, TextToSpeech.QUEUE_FLUSH, null, queued.first) }
            }
        }.apply {
            setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _speakingMessageId.value = utteranceId
                }

                override fun onDone(utteranceId: String?) {
                    if (_speakingMessageId.value == utteranceId) _speakingMessageId.value = null
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (_speakingMessageId.value == utteranceId) _speakingMessageId.value = null
                }
            })
        }
        tts = created
        created
    }

    fun toggleSpeak(messageId: String, text: String) {
        if (_speakingMessageId.value == messageId) {
            stop()
            return
        }
        if (text.isBlank()) return
        val plain = text
            .replace(Regex("```[\\s\\S]*?```"), " Code block omitted. ")
            .replace(Regex("[#*_`>]"), " ")
            .take(3_800)
        val instance = ensureTts()
        val isReadyNow = synchronized(lock) {
            if (!ready) {
                pendingSpeak = messageId to plain
                false
            } else {
                pendingSpeak = null
                true
            }
        }
        if (isReadyNow) {
            _speakingMessageId.value = messageId
            runCatching { instance.speak(plain, TextToSpeech.QUEUE_FLUSH, null, messageId) }
        }
    }

    fun stop() {
        synchronized(lock) { pendingSpeak = null }
        runCatching { tts?.stop() }
        _speakingMessageId.value = null
    }

    fun shutdown() {
        synchronized(lock) {
            pendingSpeak = null
            ready = false
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            tts = null
        }
        _speakingMessageId.value = null
    }
}

class LocalDocumentExtractor(private val context: Context) {

    suspend fun extract(uri: Uri): ChatAttachment? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var fileName = "attachment.txt"
        var sizeBytes = 0L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
            }
        }
        val mimeType = resolver.getType(uri) ?: "application/octet-stream"
        val md = MessageDigest.getInstance("SHA-256")
        var totalReadBytes = 0L
        val previewBytes = resolver.openInputStream(uri)?.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var remainingPreview = MAX_EXTRACTED_BYTES
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
                totalReadBytes += n
                if (remainingPreview > 0) {
                    val toCopy = minOf(n, remainingPreview)
                    out.write(buf, 0, toCopy)
                    remainingPreview -= toCopy
                }
            }
            out.toByteArray()
        } ?: return@withContext null

        if (sizeBytes <= 0L) sizeBytes = totalReadBytes
        val digest = md.digest().joinToString("") { "%02x".format(Locale.US, it) }

        val hasBinaryNulls = previewBytes.take(4096).any { it == 0.toByte() }
        val isTextType = !hasBinaryNulls && (
            mimeType.startsWith("text/") ||
                mimeType.contains("json") ||
                mimeType.contains("xml") ||
                fileName.endsWith(".md", ignoreCase = true) ||
                fileName.endsWith(".txt", ignoreCase = true) ||
                fileName.endsWith(".csv", ignoreCase = true) ||
                fileName.endsWith(".kt", ignoreCase = true) ||
                fileName.endsWith(".swift", ignoreCase = true)
            )
        val text = if (isTextType) {
            previewBytes.toString(Charsets.UTF_8)
        } else {
            "[Attached binary file: $fileName ($mimeType, $sizeBytes bytes, sha256=${digest.take(12)}…)]"
        }

        ChatAttachment(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            mimeType = mimeType,
            byteCount = sizeBytes,
            extractedText = text.take(MAX_TEXT_CHARS),
            sha256 = digest,
        )
    }

    companion object {
        private const val MAX_EXTRACTED_BYTES = 256 * 1024
        private const val MAX_TEXT_CHARS = 32_000
    }
}

class WaitingForWifiException(
    message: String = "Waiting for Wi-Fi. Download paused with progress preserved.",
) : IOException(message)

class ModelFileException(message: String) : IOException(message)

/**
 * On-Device Model Manager + Inference Engine seam with resilient resumable HTTPS Range + `If-Range`/416
 * downloading, Build 23 Wait-for-Wi-Fi policy & parallel checkpoint preservation, live byte progress emission,
 * strict SHA-256 verification, hardware RAM/thermal gates, and leak-free LiteRT-LM GPU/CPU lifecycle management.
 */
class OnDeviceInferenceEngine(private val context: Context) {

    data class ModelDownloadState(
        val modelId: String,
        val installed: Boolean = false,
        val downloading: Boolean = false,
        val progress: Float = 0f,
        val installedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val statusLabel: String = "Not downloaded",
        val checksumVerified: Boolean = false,
        val waitingForWifi: Boolean = false,
        val verifying: Boolean = false,
        val fromFile: Boolean = false,
        val hasResidualFiles: Boolean = false,
        val installedFailure: String? = null,
        val transferFailure: String? = null,
    ) {
        val hasUsableFile: Boolean get() = installed && installedFailure == null
        val failure: String? = if (downloading) null else transferFailure ?: installedFailure
    }

    data class DeleteModelResult(
        val primaryWeightsRemoved: Boolean,
        val deferredEngineClose: Boolean = false,
        val remainingWeightFiles: List<String> = emptyList(),
        val remainingResidualFiles: List<String> = emptyList(),
        val failureMessage: String? = null,
    ) {
        val deleted: Boolean get() = primaryWeightsRemoved && remainingResidualFiles.isEmpty()
    }

    // Avoid synchronous disk I/O or multi-GB temp cleanup in the constructor (which may run on Main).
    private val appContext = context.applicationContext
    private val cleanedStaleImports = AtomicBoolean(false)
    private val activeStagedImports: MutableSet<File> = Collections.synchronizedSet(mutableSetOf())

    private fun rawModelsDir(): File = File(appContext.noBackupFilesDir, "local_models")

    private fun ensureModelsDir(): File {
        val dir = rawModelsDir()
        if (!dir.exists()) {
            dir.mkdirs()
        }
        if (cleanedStaleImports.compareAndSet(false, true)) {
            // This engine is created once per process. An interrupted import cannot resume a URI grant.
            dir.listFiles { _, name -> name.startsWith("import-") && name.endsWith(".tmp") }
                ?.forEach { candidate ->
                    if (candidate !in activeStagedImports) {
                        candidate.delete()
                    }
                }
        }
        return dir
    }
    private val connectivityManager: ConnectivityManager? =
        runCatching { context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager }
            .getOrNull()
    private val downloadClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = false,
        connectTimeoutMs = 15_000L,
        readTimeoutMs = 60_000L,
        followRedirects = true,
    )
    private val parallelDownloader = ParallelRangeDownloader(
        clientFactory = {
            RegentsHttpFactory.createEphemeralClient(
                allowLanCleartext = false,
                connectTimeoutMs = 15_000L,
                readTimeoutMs = 60_000L,
                followRedirects = true,
            ).newBuilder()
                .connectionPool(ConnectionPool(1, 30, TimeUnit.SECONDS))
                .build()
        },
        minParallelBytes = ParallelRangePlanner.DEFAULT_MIN_PARALLEL_BYTES,
        maxStreams = ParallelRangePlanner.DEFAULT_MAX_STREAMS,
    )
    private val activeDownloadCalls: MutableSet<Call> = Collections.synchronizedSet(mutableSetOf())
    private val inferenceMutex = kotlinx.coroutines.sync.Mutex()
    private val engineCloseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineSlot = LiteRtEngineSlot<Engine>(
        isReady = { it.isInitialized() },
        closeHandle = { it.close() },
    )

    private fun isUnmeteredNetwork(): Boolean {
        val cm = connectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED)
        ) {
            return false
        }
        // M5: System Data Saver restricts metered cellular data, NOT unmetered Wi-Fi.
        return (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED) &&
            !cm.isActiveNetworkMetered
    }

    private fun extensionFor(descriptor: ModelDescriptor?): String {
        val url = descriptor?.downloadUrl?.lowercase(Locale.US).orEmpty()
        return when {
            url.endsWith(".litertlm") -> "litertlm"
            url.endsWith(".task") -> "task"
            else -> "litertlm"
        }
    }

    fun modelFile(modelId: String, descriptor: ModelDescriptor? = null): File {
        val dir = ensureModelsDir()
        val safe = RegentsModelPathGuard.validateModelIdStem(modelId)
            ?: throw IOException("Rejected unsafe local model identifier.")
        val candidates = listOf("litertlm", "task", "bin").map { ext ->
            RegentsModelPathGuard.resolveInside(dir, "$safe.$ext")
        }
        candidates.firstOrNull { it.exists() && it.length() > 0L }?.let { return it }
        return RegentsModelPathGuard.resolveInside(dir, "$safe.${extensionFor(descriptor)}")
    }

    private fun partFile(modelId: String): File {
        val dir = ensureModelsDir()
        val safe = RegentsModelPathGuard.validateModelIdStem(modelId)
            ?: throw IOException("Rejected unsafe local model identifier.")
        return RegentsModelPathGuard.resolveInside(dir, "$safe.part")
    }

    private fun checkpointFile(modelId: String): File {
        val dir = ensureModelsDir()
        val safe = RegentsModelPathGuard.validateModelIdStem(modelId)
            ?: throw IOException("Rejected unsafe local model identifier.")
        return RegentsModelPathGuard.resolveInside(dir, "$safe.part.json")
    }

    private fun etagFile(modelId: String): File {
        val dir = ensureModelsDir()
        val safe = RegentsModelPathGuard.validateModelIdStem(modelId)
            ?: throw IOException("Rejected unsafe local model identifier.")
        return RegentsModelPathGuard.resolveInside(dir, "$safe.etag")
    }

    private fun mismatchMarker(file: File) =
        AtomicFile(RegentsModelPathGuard.resolveInside(ensureModelsDir(), "${file.name}.sha256-mismatch"))

    // A process may stop between replacing a file and deleting the old warning.
    private fun copyStamp(file: File) = "${file.length()}:${file.lastModified()}"

    private fun installedFailure(file: File): String? {
        val marker = mismatchMarker(file)
        if (!hasAtomicMarkerOrBackup(marker.baseFile)) return null
        return if (runCatching { marker.readText() }.getOrNull() == copyStamp(file)) {
            CHECKSUM_MISMATCH
        } else null
    }

    fun cancelActiveDownload() {
        val snapshot = synchronized(activeDownloadCalls) {
            activeDownloadCalls.toList().also { activeDownloadCalls.clear() }
        }
        snapshot.forEach { runCatching { it.cancel() } }
    }

    fun inspectState(descriptor: ModelDescriptor): ModelDownloadState {
        val file = modelFile(descriptor.id, descriptor)
        val part = partFile(descriptor.id)
        val checkpoint = checkpointFile(descriptor.id)
        val etag = etagFile(descriptor.id)
        val hasResidual = part.exists() || checkpoint.exists() || etag.exists()
        return when {
            file.exists() && file.length() > 0L -> ModelDownloadState(
                modelId = descriptor.id,
                installed = true,
                progress = 1f,
                installedBytes = file.length(),
                totalBytes = descriptor.sizeBytes ?: file.length(),
                statusLabel = "Installed (${file.length() / (1024 * 1024)} MB)",
                hasResidualFiles = hasResidual,
                installedFailure = installedFailure(file),
            )
            part.exists() && part.length() > 0L -> {
                val cpProgress = ParallelRangePlanner.inspectCheckpointBytes(checkpoint)
                val downloaded = cpProgress?.first ?: part.length()
                val total = cpProgress?.second ?: descriptor.sizeBytes ?: (part.length() * 2)
                ModelDownloadState(
                    modelId = descriptor.id,
                    installed = false,
                    progress = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else 0f,
                    installedBytes = downloaded,
                    totalBytes = total,
                    statusLabel = "Paused (${downloaded / (1024 * 1024)} MB downloaded)",
                    hasResidualFiles = true,
                )
            }
            else -> ModelDownloadState(
                modelId = descriptor.id,
                installed = false,
                totalBytes = descriptor.sizeBytes ?: 0L,
                statusLabel = if (descriptor.downloadUrl != null) "Ready to download" else "Manual import",
                hasResidualFiles = hasResidual,
            )
        }
    }

    /**
     * Streams a resilient resumable HTTPS download:
     * - For large model files (`>= 64 MiB`) on unmetered networks when `HEAD` confirms `Accept-Ranges: bytes`
     *   and exact `Content-Length`, runs 4-way intra-file parallel HTTP Range downloads writing via
     *   `RandomAccessFile`/`FileChannel` with `<file>.part.json` 2s checkpoints and strict HTTP 206 validation.
     * - Falls back cleanly to single-stream `Range` + `If-Range` + HTTP 416 recovery on metered networks,
     *   smaller files, or servers without `Accept-Ranges: bytes`.
     * - Enforces pinned SHA-256 verification before atomic promotion inside `noBackupFilesDir`.
     */
    fun downloadModel(
        descriptor: ModelDescriptor,
        allowUnverifiedChecksum: Boolean = false,
        networkPolicy: DownloadNetworkPolicy = DownloadNetworkPolicy.WIFI_ONLY,
        onPromoted: (ModelDownloadState) -> Unit = {},
    ): Flow<ModelDownloadState> = channelFlow {
        val url = descriptor.downloadUrl
            ?: throw IOException("No HTTPS download URL configured for ${descriptor.id}.")
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw IOException("Blocked non-HTTPS model URL.")
        }
        val expectedSha = validateExpectedSha256(descriptor.sha256, allowUnverifiedChecksum, descriptor.id)

        val currentPosture = RegentsHttpFactory.getGlobalNetworkPosture()
        if (!currentPosture.isOnline) {
            throw OfflineNetworkException("You're offline. Connect to Wi-Fi or cellular to download ${descriptor.id}.")
        }
        val allowMetered = networkPolicy == DownloadNetworkPolicy.ALLOW_METERED
        if (!allowMetered && !isUnmeteredNetwork()) {
            throw WaitingForWifiException("Waiting for Wi-Fi. Download paused with progress preserved.")
        }

        val part = partFile(descriptor.id)
        val checkpoint = checkpointFile(descriptor.id)
        val etagMeta = etagFile(descriptor.id)
        val checkpointProgress = ParallelRangePlanner.inspectCheckpointBytes(checkpoint)
        val hasParallelCheckpoint = checkpoint.exists() && checkpointProgress != null
        var existingBytes = checkpointProgress?.first ?: if (part.exists()) part.length() else 0L
        var savedValidator = etagMeta.takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }

        // M14: Check available storage before starting a multi-GB weight download.
        val expectedBytes = checkpointProgress?.second ?: descriptor.sizeBytes ?: 0L
        if (expectedBytes > 0L) checkStorage(descriptor, (expectedBytes - part.length()).coerceAtLeast(0L))

        send(
            ModelDownloadState(
                modelId = descriptor.id,
                downloading = true,
                installedBytes = existingBytes,
                totalBytes = checkpointProgress?.second ?: descriptor.sizeBytes ?: 0L,
                statusLabel = "Connecting…",
            )
        )

        var downloaded = 0L
        var total = descriptor.sizeBytes ?: 0L
        val hasLegacySingleStreamPart = part.exists() && part.length() > 0L && !checkpoint.exists()
        var completedViaParallel = false
        var serverRejectedRanges = false
        val desiredStreams = if (isUnmeteredNetwork()) {
            ParallelRangePlanner.DEFAULT_MAX_STREAMS
        } else {
            currentPosture.recommendedDownloadSegments.coerceAtLeast(1)
        }

        if ((isUnmeteredNetwork() || (allowMetered && hasParallelCheckpoint) || (allowMetered && desiredStreams > 1)) &&
            !hasLegacySingleStreamPart
        ) {
            when (
                val probe = parallelDownloader.probeHeadDetailed(
                    url = url,
                    registerCall = { activeDownloadCalls.add(it) },
                    unregisterCall = { activeDownloadCalls.remove(it) },
                )
            ) {
                is ParallelRangeDownloader.HeadProbeResult.Supported -> {
                    val head = probe.head
                    if (head.totalBytes >= parallelDownloader.minParallelBytes || hasParallelCheckpoint) {
                        total = head.totalBytes
                        try {
                            parallelDownloader.downloadParallel(
                                url = url,
                                partFile = part,
                                checkpointFile = checkpoint,
                                head = head,
                                maxStreamsOverride = desiredStreams,
                                registerCall = { activeDownloadCalls.add(it) },
                                unregisterCall = { activeDownloadCalls.remove(it) },
                                onProgress = { progress ->
                                    val frac = if (progress.totalBytes > 0L) {
                                        (progress.downloadedBytes.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 0.99f)
                                    } else {
                                        0f
                                    }
                                    val streamNote = if (progress.activeStreams > 1) " · ${progress.activeStreams}×" else ""
                                    trySend(
                                        ModelDownloadState(
                                            modelId = descriptor.id,
                                            downloading = true,
                                            progress = frac,
                                            installedBytes = progress.downloadedBytes,
                                            totalBytes = progress.totalBytes,
                                            statusLabel = "Downloading ${(frac * 100).toInt()}% (${progress.downloadedBytes / (1024 * 1024)} MB$streamNote)",
                                        )
                                    )
                                },
                            )
                            downloaded = head.totalBytes
                            completedViaParallel = true
                        } catch (proto: ParallelRangeProtocolException) {
                            // Server refused HTTP 206 or sent invalid Content-Range: mark unsupported and fall back.
                            serverRejectedRanges = true
                            checkpoint.delete()
                            part.delete()
                            existingBytes = 0L
                            savedValidator = null
                        }
                    }
                }
                ParallelRangeDownloader.HeadProbeResult.Unsupported -> {
                    serverRejectedRanges = true
                }
                is ParallelRangeDownloader.HeadProbeResult.TransientFailure -> {
                    if (!allowMetered && !isUnmeteredNetwork()) {
                        throw WaitingForWifiException()
                    }
                    if (hasParallelCheckpoint) {
                        // Build 23 parity: preserve paused `.part.json` checkpoint on transient probe failure!
                        throw probe.error
                    }
                }
            }
        }

        if (!completedViaParallel) {
            if (!allowMetered && !isUnmeteredNetwork()) {
                throw WaitingForWifiException()
            }
            if (hasParallelCheckpoint) {
                if (!serverRejectedRanges && !allowMetered) {
                    // Build 23 parity: never discard paused parallel Range progress without explicit metered opt-in.
                    throw WaitingForWifiException()
                }
                // M2: Always clean up preallocated parallel `.part` + `.part.json` before single-stream fallback
                // so single-stream NEVER appends after a full-length placeholder into a corrupt file.
                checkpoint.delete()
                part.delete()
                etagMeta.delete()
                existingBytes = 0L
                savedValidator = null
            } else if (checkpoint.exists()) {
                checkpoint.delete()
            }

            var attempt = 0
            while (attempt < 2) {
                attempt++
                currentCoroutineContext().ensureActive()

                val reqBuilder = Request.Builder().url(url).get()
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                    if (!savedValidator.isNullOrBlank()) {
                        reqBuilder.header("If-Range", savedValidator)
                    }
                }

                val call = downloadClient.newCall(reqBuilder.build())
                activeDownloadCalls.add(call)
                try {
                    call.execute().use { response ->
                        // M14: If HTTP 416 arrives on an already-complete partial file, verify it directly instead of wiping it.
                        if (response.code == 416 && existingBytes > 0L) {
                            val expectedSize = descriptor.sizeBytes ?: 0L
                            if (expectedSize > 0L && part.exists() && part.length() == expectedSize) {
                                downloaded = expectedSize
                                total = expectedSize
                                attempt = 2
                                return@use
                            }
                            if (attempt == 1) {
                                part.delete()
                                etagMeta.delete()
                                existingBytes = 0L
                                savedValidator = null
                                return@use
                            }
                        }
                        if (!response.isSuccessful && response.code != 206) {
                            throw IOException("Model download failed (HTTP ${response.code}).")
                        }

                        val append = response.code == 206 && existingBytes > 0L
                        if (!append) {
                            existingBytes = 0L
                        }
                        val validator = response.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                            ?: response.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
                        if (validator != null) {
                            runCatching { etagMeta.writeText(validator, Charsets.UTF_8) }
                        }

                        val contentLength = response.body.contentLength().coerceAtLeast(0L)
                        total = if (contentLength > 0L) {
                            if (append) existingBytes + contentLength else contentLength
                        } else {
                            descriptor.sizeBytes ?: 0L
                        }
                        downloaded = if (append) existingBytes else 0L
                        var lastEmit = 0L

                        FileOutputStream(part, append).use { out ->
                            response.body.byteStream().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                    downloaded += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 250L) {
                                        lastEmit = now
                                        val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else 0f
                                        send(
                                            ModelDownloadState(
                                                modelId = descriptor.id,
                                                downloading = true,
                                                progress = frac,
                                                installedBytes = downloaded,
                                                totalBytes = total,
                                                statusLabel = "Downloading ${(frac * 100).toInt()}% (${downloaded / (1024 * 1024)} MB)",
                                            )
                                        )
                                    }
                                }
                            }
                            out.fd.sync()
                        }
                        if (total > 0L && downloaded != total) {
                            throw IOException("Model download ended early ($downloaded of $total bytes received).")
                        }
                        attempt = 2 // completed
                    }
                } catch (ce: CancellationException) {
                    call.cancel()
                    throw ce
                } finally {
                    activeDownloadCalls.remove(call)
                }
            }
        }

        // Always compute SHA-256 of the downloaded file on disk before promotion.
        send(
            ModelDownloadState(
                modelId = descriptor.id,
                downloading = true,
                verifying = true,
                progress = 0.99f,
                installedBytes = downloaded,
                totalBytes = total,
                statusLabel = if (expectedSha != null) "Verifying SHA-256…" else "Hashing weights…",
            )
        )
        send(verifyAndInstall(descriptor, part, expectedSha, onPromoted))
    }.flowOn(Dispatchers.IO)

    private fun checkStorage(descriptor: ModelDescriptor, bytes: Long) {
        val dir = ensureModelsDir()
        val needed = bytes.coerceAtLeast(0L) + STORAGE_HEADROOM_BYTES
        val stat = runCatching { StatFs(dir.path) }.getOrNull()
        val total = stat?.totalBytes?.takeIf { it > 0L } ?: dir.totalSpace
        if (total <= 0L) return
        val free = stat?.availableBytes ?: dir.usableSpace
        if (!hasEnoughStorage(freeBytes = free, totalBytes = total, neededBytes = needed)) {
            throw ModelFileException(
                "Not enough free storage for ${descriptor.displayName} (" +
                    "${"%.1f".format(Locale.US, needed / 1e9)} GB needed, ${"%.1f".format(Locale.US, free / 1e9)} GB free)."
            )
        }
    }

    suspend fun importModel(
        descriptor: ModelDescriptor,
        uri: Uri,
        onProgress: suspend (ModelDownloadState) -> Unit,
        onPromoted: (ModelDownloadState) -> Unit = {},
    ): ModelDownloadState = withContext(Dispatchers.IO) {
        val expected = requireNotNull(validateExpectedSha256(descriptor.sha256, false, descriptor.id))
        val size = requireNotNull(descriptor.sizeBytes)
        val mismatch = "Wrong file size for ${descriptor.displayName}."
        val dir = ensureModelsDir()
        val progress = inspectState(descriptor).copy(
            downloading = true, fromFile = true, checksumVerified = false, totalBytes = size,
        )
        // Keep both the installed file and any resumable download until verification succeeds.
        val staged = File.createTempFile("import-", ".tmp", dir)
        activeStagedImports.add(staged)
        try {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val asset = appContext.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException()
            asset.use {
                val length = asset.length
                if (length >= 0 && length != size) throw ModelFileException(mismatch)
                checkStorage(descriptor, size)
                val digest = MessageDigest.getInstance("SHA-256")
                asset.createInputStream().use { input ->
                    staged.outputStream().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var copied = 0L
                        var lastEmit = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            if (copied > size) throw ModelFileException(mismatch)
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEmit >= 250L) {
                                lastEmit = now
                                val fraction = (copied.toFloat() / size).coerceAtMost(0.99f)
                                val update = progress.copy(
                                    progress = fraction,
                                    installedBytes = copied,
                                    statusLabel = "Importing · ${(fraction * 100).toInt()}%",
                                )
                                withContext(Dispatchers.Main.immediate) { onProgress(update) }
                            }
                        }
                        if (copied != size) throw ModelFileException(mismatch)
                        output.fd.sync()
                    }
                }
                val verifyingState = progress.copy(
                    verifying = true,
                    progress = 0.99f,
                    installedBytes = size,
                    statusLabel = "Verifying SHA-256…",
                )
                withContext(Dispatchers.Main.immediate) { onProgress(verifyingState) }
                val actualSha = digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
                return@withContext verifyAndInstall(descriptor, staged, expected, onPromoted, precomputedSha256 = actualSha)
            }
        } finally {
            activeStagedImports.remove(staged)
            if (staged.exists()) staged.delete()
        }
    }

    private suspend fun verifyAndInstall(
        descriptor: ModelDescriptor,
        staged: File,
        expected: String?,
        onPromoted: (ModelDownloadState) -> Unit = {},
        precomputedSha256: String? = null,
    ): ModelDownloadState {
        val target = modelFile(descriptor.id, descriptor)
        val part = partFile(descriptor.id)
        val actual = precomputedSha256 ?: computeFileSha256(staged)
        if (expected != null && actual != expected) {
            if (staged == part) {
                part.delete()
                checkpointFile(descriptor.id).delete()
                etagFile(descriptor.id).delete()
            }
            throw ModelFileException("SHA-256 mismatch for ${descriptor.displayName}.")
        }
        currentCoroutineContext().ensureActive()
        // Complete the file swap, stale marker removal, and promoted state capture atomically so
        // cancellation arriving during swap never leaves stale mismatch state or loses the verified copy.
        return withContext(NonCancellable) {
            if (!staged.renameTo(target)) throw ModelFileException("Could not install ${descriptor.displayName}.")
            mismatchMarker(target).delete()
            if (staged != part) part.delete()
            checkpointFile(descriptor.id).delete()
            etagFile(descriptor.id).delete()
            engineSlot.closeNow(setOf(target.absolutePath))
            val sizeMb = target.length() / (1024 * 1024)
            val verified = inspectState(descriptor).copy(
                statusLabel = if (expected != null) "Installed · Verified ($sizeMb MB)" else "Installed · Unverified checksum ($sizeMb MB)",
                checksumVerified = expected != null,
            )
            onPromoted(verified)
            verified
        }
    }

    suspend fun checkInstalledModel(descriptor: ModelDescriptor): ModelDownloadState = withContext(Dispatchers.IO) {
        val expected = validateExpectedSha256(descriptor.sha256, false, descriptor.id)
        val file = modelFile(descriptor.id, descriptor)
        val actual = computeFileSha256(file)
        currentCoroutineContext().ensureActive()
        val marker = mismatchMarker(file)
        if (actual != expected) {
            try {
                marker.writeText(copyStamp(file))
            } catch (e: IOException) {
                throw IOException("$CHECKSUM_MISMATCH Could not save this warning.", e)
            } finally {
                engineSlot.closeNow(setOf(file.absolutePath))
            }
            throw IOException(CHECKSUM_MISMATCH)
        }
        marker.delete()
        inspectState(descriptor).copy(checksumVerified = true, statusLabel = "Installed · SHA-256 verified")
    }

    fun deleteInstalledModel(modelId: String): DeleteModelResult {
        val dir = ensureModelsDir()
        val safe = RegentsModelPathGuard.validateModelIdStem(modelId)
            ?: return DeleteModelResult(
                primaryWeightsRemoved = false,
                failureMessage = "Invalid model identifier.",
            )
        val candidatePaths = listOf("litertlm", "task", "bin").mapNotNull { ext ->
            runCatching { RegentsModelPathGuard.resolveInside(dir, "$safe.$ext") }.getOrNull()
        }
        // M14 + M8: Exact path match (not substring `.contains(safe)`) and defer close if actively generating.
        val deferredClose = engineSlot.closeNow(candidatePaths.mapTo(HashSet()) { it.absolutePath })
        val remainingWeights = mutableListOf<String>()
        var hadAnyWeightFiles = false
        candidatePaths.forEach { file ->
            if (file.exists()) {
                hadAnyWeightFiles = true
                val removed = runCatching { file.delete() }.getOrDefault(false)
                if (removed || !file.exists()) {
                    mismatchMarker(file).delete()
                } else {
                    remainingWeights += file.name
                }
            } else {
                mismatchMarker(file).delete()
            }
        }
        val remainingResidual = mutableListOf<String>()
        listOfNotNull(
            runCatching { partFile(modelId) }.getOrNull(),
            runCatching { checkpointFile(modelId) }.getOrNull(),
            runCatching { etagFile(modelId) }.getOrNull(),
        ).forEach { residual ->
            if (residual.exists()) {
                val removed = runCatching { residual.delete() }.getOrDefault(false)
                if (!removed && residual.exists()) {
                    remainingResidual += residual.name
                }
            }
        }
        val primaryRemoved = remainingWeights.isEmpty()
        val failureMessage = when {
            !primaryRemoved -> "Could not remove local model weights from storage. Close any active reply and try again."
            remainingResidual.isNotEmpty() && hadAnyWeightFiles -> "Removed model weights, but a partial download file could not be cleared. Tap 'Clear partial download' to retry."
            remainingResidual.isNotEmpty() -> "Could not clear partial download file from storage. Tap 'Clear partial download' to retry."
            else -> null
        }
        return DeleteModelResult(
            primaryWeightsRemoved = primaryRemoved,
            deferredEngineClose = deferredClose,
            remainingWeightFiles = remainingWeights,
            remainingResidualFiles = remainingResidual,
            failureMessage = failureMessage,
        )
    }

    fun close() {
        val detached = engineSlot.detachForClose() ?: return
        val onMainThread = runCatching { Looper.myLooper() == Looper.getMainLooper() }.getOrDefault(false)
        if (onMainThread) {
            engineCloseScope.launch { runCatching { detached.close() } }
        } else {
            runCatching { detached.close() }
        }
    }

    fun closeAsync() {
        val detached = engineSlot.detachForClose() ?: return
        engineCloseScope.launch { runCatching { detached.close() } }
    }

    private fun tryInitializeEngine(
        path: String,
        backend: Backend,
        cappedTokens: Int,
        cachePath: String,
    ): Engine? {
        val candidate = Engine(
            EngineConfig(
                modelPath = path,
                backend = backend,
                maxNumTokens = cappedTokens,
                cacheDir = cachePath,
            )
        )
        return try {
            candidate.initialize()
            candidate
        } catch (t: Throwable) {
            // Always close partially initialized native Engine so GPU fallback never leaks native RAM.
            runCatching { candidate.close() }
            if (backend is Backend.CPU || t is CancellationException) throw t
            null
        }
    }

    private fun getOrCreateLiteRtEngine(modelFile: File, maxTokens: Int): Engine {
        val path = modelFile.absolutePath
        val cappedTokens = maxTokens.coerceIn(512, 4096)
        val cachePath = File(context.cacheDir, "litertlm_cache").apply { mkdirs() }.absolutePath
        return engineSlot.acquireOrCreate(
            path = path,
            maxTokens = cappedTokens,
            create = {
                tryInitializeEngine(path, Backend.GPU(), cappedTokens, cachePath)
                    ?: tryInitializeEngine(path, Backend.CPU(), cappedTokens, cachePath)
                    ?: throw IOException("Failed to initialize LiteRT-LM engine on GPU and CPU backends.")
            },
            verifyStillValidAfterCreate = {
                if (!modelFile.exists() || modelFile.length() <= 0L) {
                    throw ModelFileException("Selected model was removed while loading.")
                }
                installedFailure(modelFile)?.let { throw ModelFileException(it) }
            },
        )
    }

    fun streamLocalReply(
        model: ModelDescriptor,
        messages: List<OpenAiChatMessage>,
        telemetry: DeviceTelemetrySnapshot,
        parameters: InferenceParameters = InferenceParameters.BALANCED,
    ): Flow<ChatCompletionChunk> = flow {
        val lastUserPrompt = messages.lastOrNull { it.role == "user" }?.content.orEmpty()
        val weightFile = modelFile(model.id, model)
        val hasWeights = weightFile.exists() && weightFile.length() > 0L

        if (hasWeights) {
            // Enforce RAM & thermal gates BEFORE allocating LiteRT-LM GPU/CPU native tensors.
            val gateRefusal = checkLoadGate(model, telemetry)
            if (gateRefusal != null) {
                close()
                throw IOException(gateRefusal)
            }

            // M8: Serialize concurrent on-device generations and pin the native Engine against mid-stream trim closes.
            inferenceMutex.lock()
            engineSlot.beginInference()
            try {
                // Check files may have finished while this turn waited for the engine.
                installedFailure(weightFile)?.let { throw ModelFileException(it) }
                val systemText = messages.firstOrNull { it.role == "system" }?.content
                    ?.takeIf { it.isNotBlank() }
                    ?: "You are Regents, a concise private on-device AI assistant."
                val clamped = parameters.clamped()
                val windowTokens = (clamped.maxTokens + 1024).coerceIn(512, model.contextWindow.coerceAtMost(4096))
                val engine = getOrCreateLiteRtEngine(weightFile, windowTokens)
                val convConfig = ConversationConfig(
                    systemInstruction = Contents.of(systemText.take(2_000)),
                    maxOutputToken = clamped.maxTokens.coerceAtMost(windowTokens),
                    samplerConfig = SamplerConfig(
                        topK = clamped.topK.coerceAtLeast(1),
                        topP = clamped.topP,
                        temperature = clamped.temperature,
                        seed = 0,
                    ),
                    thinkingConfig = if (model.supportsThinking) {
                        ThinkingConfig(enableThinking = true)
                    } else {
                        null
                    },
                )
                // ChatStore supplies at most six prior messages. This character budget is an estimate.
                val maxPromptChars = ((windowTokens - clamped.maxTokens.coerceAtMost(windowTokens / 2)).coerceAtLeast(256) * 3)
                val promptWithHistory = buildString {
                    val prior = messages.filter { it.role != "system" }.dropLast(1)
                    if (prior.isNotEmpty()) {
                        appendLine("Recent conversation:")
                        prior.forEach { m -> appendLine("${m.role.uppercase(Locale.US)}: ${m.content.take(600)}") }
                        appendLine()
                    }
                    append(lastUserPrompt)
                }.takeLast(maxPromptChars)
                var emittedChars = 0
                engine.createConversation(convConfig).use { conversation ->
                    try {
                        conversation.sendMessageAsync(promptWithHistory).collect { msg ->
                            currentCoroutineContext().ensureActive()
                            val piece = msg.contents.contents
                                .filterIsInstance<Content.Text>()
                                .joinToString("") { it.text }
                            val thought = msg.channels["thought"]
                                ?: msg.channels["reasoning"]
                                ?: ""
                            if (piece.isNotEmpty() || thought.isNotEmpty()) {
                                emittedChars += piece.length + thought.length
                                emit(
                                    ChatCompletionChunk(
                                        deltaText = piece,
                                        reasoningDelta = thought,
                                    )
                                )
                            }
                        }
                    } catch (ce: CancellationException) {
                        runCatching { conversation.cancelProcess() }
                        throw ce
                    }
                }
                emit(
                    ChatCompletionChunk(
                        promptTokens = (promptWithHistory.length / 4).coerceAtLeast(8),
                        completionTokens = (emittedChars / 4).coerceAtLeast(1),
                        finished = true,
                    )
                )
            } catch (e: LiteRtLmJniException) {
                // A native failure must not leave the same engine cached for the next attempt.
                engineSlot.detachForClose()
                throw IOException("On-device inference failed. Try again or choose a smaller model.", e)
            } finally {
                engineSlot.endInference()
                inferenceMutex.unlock()
            }
            return@flow
        }

        val nextStep = if (telemetry.totalRamGb < requiredTotalRamGb(model)) {
            "Choose a smaller model in Models."
        } else {
            "Open Models to import a matching file or download it when online."
        }
        throw ModelFileException("${model.displayName} is not installed. $nextStep")
    }.flowOn(Dispatchers.Default)

    companion object {
        internal const val CHECKSUM_MISMATCH = "Installed file checksum mismatch. Replace this model before using it."
        private const val STORAGE_HEADROOM_BYTES = 256L * 1024L * 1024L
        private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
        private const val LARGE_MODEL_BYTES_THRESHOLD = 2_000_000_000L

        internal fun hasAtomicMarkerOrBackup(baseFile: File): Boolean =
            baseFile.isFile || File("${baseFile.path}.bak").isFile

        internal fun hasEnoughStorage(freeBytes: Long, totalBytes: Long, neededBytes: Long): Boolean {
            if (totalBytes <= 0L) return true
            return freeBytes >= neededBytes
        }

        internal fun validateExpectedSha256(
            rawSha256: String?,
            allowUnverifiedChecksum: Boolean,
            modelId: String,
        ): String? {
            val trimmed = rawSha256?.trim()?.lowercase(Locale.US)
            if (!trimmed.isNullOrEmpty()) {
                if (!SHA256_HEX_REGEX.matches(trimmed)) {
                    throw IOException("Malformed SHA-256 checksum configured for $modelId.")
                }
                return trimmed
            }
            if (!allowUnverifiedChecksum) {
                throw IOException("Refused unverified download for $modelId: missing pinned SHA-256 checksum.")
            }
            return null
        }

        internal suspend fun computeFileSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { stream ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = stream.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
        }

        fun requiredTotalRamGb(model: ModelDescriptor): Double =
            model.minRamGb ?: if ((model.sizeBytes ?: 0L) >= LARGE_MODEL_BYTES_THRESHOLD) {
                DeviceTelemetry.MIN_ON_DEVICE_RAM_GB
            } else {
                4.0
            }

        fun requiredAvailableRamGb(model: ModelDescriptor): Double =
            model.minAvailableRamGb ?: if ((model.sizeBytes ?: 0L) >= LARGE_MODEL_BYTES_THRESHOLD) {
                2.0
            } else {
                1.2
            }

        /**
         * Pure hardware RAM & thermal safety gate evaluated BEFORE loading LiteRT-LM weights into native memory.
         * Honors per-model [ModelDescriptor.minRamGb] and [ModelDescriptor.minAvailableRamGb] tiers so 4 GB, 8 GB,
         * 12 GB, and 16 GB devices each fail closed before risking an LMK crash.
         * Returns a human-readable refusal reason if unsafe to load, or null if clear to proceed.
         */
        fun checkLoadGate(model: ModelDescriptor, telemetry: DeviceTelemetrySnapshot): String? {
            if (telemetry.thermalSevere) {
                return "On-device inference paused: device thermal state is ${telemetry.thermalLabel}. Cool down or route via Cloak Desktop."
            }
            if (telemetry.isLowMemory) {
                return "On-device inference paused: Android reports low memory pressure. Close background apps or switch to Cloak Desktop."
            }
            val minTotalGb = requiredTotalRamGb(model)
            val minFreeGb = requiredAvailableRamGb(model)
            val failsTotalRam = telemetry.totalRamGb < minTotalGb ||
                (minTotalGb >= DeviceTelemetry.MIN_ON_DEVICE_RAM_GB && !telemetry.meetsLocalModelRamGate)
            if (failsTotalRam) {
                return "Model '${model.displayName}' requires >= ${"%.1f".format(Locale.US, minTotalGb)} GB RAM (device has ${"%.1f".format(Locale.US, telemetry.totalRamGb)} GB)."
            }
            if (telemetry.availableRamGb < minFreeGb) {
                return "Insufficient free RAM (${"%.1f".format(Locale.US, telemetry.availableRamGb)} GB available; ${"%.1f".format(Locale.US, minFreeGb)} GB needed) for '${model.displayName}'."
            }
            return null
        }
    }
}

/**
 * Lock-minimal lifecycle state machine for a native LiteRT-LM engine handle.
 * Never holds its monitor across slow native initialization or teardown, preventing
 * Main-thread ANRs when `onTrimMemory()` fires during multi-GB model loading, while
 * guaranteeing zero native handle leaks and zero use-after-close during active inference.
 */
internal class LiteRtEngineSlot<T>(
    private val isReady: (T) -> Boolean,
    private val closeHandle: (T) -> Unit,
) {
    private val lock = Any()
    private var loadedEngine: T? = null
    private var loadedModelPath: String? = null
    private var loadedMaxTokens: Int = 0
    private var initializingModelPath: String? = null
    private var activeInferenceCount: Int = 0
    private var pendingEngineClose: Boolean = false
    private var generation: Long = 0L

    fun beginInference() {
        synchronized(lock) {
            activeInferenceCount += 1
        }
    }

    fun endInference() {
        val toClose = synchronized(lock) {
            activeInferenceCount = (activeInferenceCount - 1).coerceAtLeast(0)
            if (activeInferenceCount == 0 && pendingEngineClose) {
                detachLoadedLocked()
            } else {
                null
            }
        }
        if (toClose != null) runCatching { closeHandle(toClose) }
    }

    fun acquireOrCreate(
        path: String,
        maxTokens: Int,
        create: () -> T,
        verifyStillValidAfterCreate: () -> Unit = {},
    ): T {
        val (reused, staleToClose, genBeforeInit) = synchronized(lock) {
            val current = loadedEngine
            if (current != null && loadedModelPath == path && loadedMaxTokens >= maxTokens && isReady(current)) {
                Triple(current, null, generation)
            } else {
                val old = loadedEngine
                loadedEngine = null
                loadedModelPath = null
                loadedMaxTokens = 0
                initializingModelPath = path
                Triple(null, old, generation)
            }
        }
        if (reused != null) return reused
        if (staleToClose != null) runCatching { closeHandle(staleToClose) }

        val created = try {
            create()
        } catch (t: Throwable) {
            synchronized(lock) {
                if (initializingModelPath == path) initializingModelPath = null
            }
            throw t
        }

        val invalidatedDuringInit = synchronized(lock) {
            if (initializingModelPath == path) initializingModelPath = null
            generation != genBeforeInit
        }
        if (invalidatedDuringInit) {
            try {
                verifyStillValidAfterCreate()
            } catch (t: Throwable) {
                runCatching { closeHandle(created) }
                throw t
            }
        }

        val displaced = synchronized(lock) {
            val prev = loadedEngine
            loadedEngine = created
            loadedModelPath = path
            loadedMaxTokens = maxTokens
            if (generation != genBeforeInit) {
                pendingEngineClose = true
            }
            prev
        }
        if (displaced != null && displaced !== created) {
            runCatching { closeHandle(displaced) }
        }
        return created
    }

    data class DetachResult<T>(
        val handle: T? = null,
        val deferredClose: Boolean = false,
    )

    fun detachForCloseDetailed(pathFilter: Set<String>? = null): DetachResult<T> = synchronized(lock) {
        val matches = pathFilter == null ||
            (loadedModelPath != null && loadedModelPath in pathFilter) ||
            (initializingModelPath != null && initializingModelPath in pathFilter)
        if (!matches) return@synchronized DetachResult()
        generation += 1
        if (activeInferenceCount > 0) {
            pendingEngineClose = true
            DetachResult(handle = null, deferredClose = true)
        } else {
            DetachResult(handle = detachLoadedLocked(), deferredClose = false)
        }
    }

    fun detachForClose(pathFilter: Set<String>? = null): T? =
        detachForCloseDetailed(pathFilter).handle

    fun closeNow(pathFilter: Set<String>? = null): Boolean {
        val result = detachForCloseDetailed(pathFilter)
        result.handle?.let { runCatching { closeHandle(it) } }
        return result.deferredClose
    }

    private fun detachLoadedLocked(): T? {
        val engine = loadedEngine
        loadedEngine = null
        loadedModelPath = null
        loadedMaxTokens = 0
        pendingEngineClose = false
        return engine
    }
}
