package com.regentslabs.mobile.data.hardware

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.network.ChatCompletionChunk
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import com.regentslabs.mobile.core.security.RegentsModelPathGuard
import com.regentslabs.mobile.data.local.ExitDiagnosticDao
import com.regentslabs.mobile.data.local.ExitDiagnosticEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

class NetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    data class Status(
        val isOnline: Boolean = true,
        val isOnWifiOrEthernet: Boolean = false,
        val transportLabel: String = "Online",
    )

    private val _status = MutableStateFlow(readCurrentStatus())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _status.value = readCurrentStatus()
        }

        override fun onLost(network: Network) {
            _status.value = readCurrentStatus()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _status.value = readCurrentStatus()
        }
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
        val wifiOrLan = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val label = when {
            !hasInternet -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            else -> "Online"
        }
        return Status(isOnline = hasInternet, isOnWifiOrEthernet = wifiOrLan, transportLabel = label)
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

        val (thermalLabel, thermalSevere) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            when (pm.currentThermalStatus) {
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
        } else {
            "Nominal" to false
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext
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
        const val MIN_ON_DEVICE_RAM_GB = 7.5
    }
}

class LocalSpeechController(context: Context) {
    private val _speakingMessageId = MutableStateFlow<String?>(null)
    val speakingMessageId: StateFlow<String?> = _speakingMessageId.asStateFlow()

    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = (status == TextToSpeech.SUCCESS)
        if (ready) {
            runCatching { tts.language = Locale.getDefault() }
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

    fun toggleSpeak(messageId: String, text: String) {
        if (_speakingMessageId.value == messageId) {
            stop()
            return
        }
        if (!ready || text.isBlank()) return
        val plain = text
            .replace(Regex("```[\\s\\S]*?```"), " Code block omitted. ")
            .replace(Regex("[#*_`>]"), " ")
            .take(3_800)
        _speakingMessageId.value = messageId
        tts.speak(plain, TextToSpeech.QUEUE_FLUSH, null, messageId)
    }

    fun stop() {
        runCatching { tts.stop() }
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
        val mimeType = resolver.getType(uri) ?: "text/plain"
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var remaining = MAX_EXTRACTED_BYTES
            while (remaining > 0) {
                val n = stream.read(buf, 0, minOf(buf.size, remaining))
                if (n <= 0) break
                out.write(buf, 0, n)
                remaining -= n
            }
            out.toByteArray()
        } ?: return@withContext null

        if (sizeBytes <= 0L) sizeBytes = bytes.size.toLong()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(Locale.US, it) }

        val text = if (mimeType.startsWith("text/") ||
            mimeType.contains("json") ||
            mimeType.contains("xml") ||
            fileName.endsWith(".md", ignoreCase = true) ||
            fileName.endsWith(".txt", ignoreCase = true) ||
            fileName.endsWith(".csv", ignoreCase = true) ||
            fileName.endsWith(".kt", ignoreCase = true) ||
            fileName.endsWith(".swift", ignoreCase = true)
        ) {
            bytes.toString(Charsets.UTF_8)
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

/**
 * On-Device Model Manager + Inference Engine seam with real resumable HTTPS Range downloading,
 * live byte progress emission, SHA-256 verification, and hardware RAM gate checks.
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
    )

    private val modelsDir: File = File(context.noBackupFilesDir, "local_models").apply { mkdirs() }
    private val downloadClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = false,
        connectTimeoutMs = 15_000L,
        readTimeoutMs = 60_000L,
        followRedirects = true,
    )
    private val engineLock = Any()
    private var loadedModelPath: String? = null
    private var loadedEngine: Engine? = null

    private fun extensionFor(descriptor: ModelDescriptor?): String {
        val url = descriptor?.downloadUrl?.lowercase(Locale.US).orEmpty()
        return when {
            url.endsWith(".litertlm") -> "litertlm"
            url.endsWith(".task") -> "task"
            else -> "litertlm"
        }
    }

    fun modelFile(modelId: String, descriptor: ModelDescriptor? = null): File {
        val safe = RegentsModelPathGuard.validateModelIdStem(modelId)
            ?: throw IOException("Rejected unsafe local model identifier.")
        val candidates = listOf("litertlm", "task", "bin").map { ext ->
            RegentsModelPathGuard.resolveInside(modelsDir, "$safe.$ext")
        }
        candidates.firstOrNull { it.exists() && it.length() > 0L }?.let { return it }
        return RegentsModelPathGuard.resolveInside(modelsDir, "$safe.${extensionFor(descriptor)}")
    }

    private fun partFile(modelId: String): File {
        val safe = RegentsModelPathGuard.validateModelIdStem(modelId)
            ?: throw IOException("Rejected unsafe local model identifier.")
        return RegentsModelPathGuard.resolveInside(modelsDir, "$safe.part")
    }

    fun inspectState(descriptor: ModelDescriptor): ModelDownloadState {
        val file = modelFile(descriptor.id, descriptor)
        val part = partFile(descriptor.id)
        return when {
            file.exists() && file.length() > 0L -> ModelDownloadState(
                modelId = descriptor.id,
                installed = true,
                progress = 1f,
                installedBytes = file.length(),
                totalBytes = descriptor.sizeBytes ?: file.length(),
                statusLabel = "Installed (${file.length() / (1024 * 1024)} MB)",
            )
            part.exists() && part.length() > 0L -> {
                val total = descriptor.sizeBytes ?: (part.length() * 2)
                ModelDownloadState(
                    modelId = descriptor.id,
                    installed = false,
                    progress = (part.length().toFloat() / total.toFloat()).coerceIn(0f, 0.99f),
                    installedBytes = part.length(),
                    totalBytes = total,
                    statusLabel = "Paused (${part.length() / (1024 * 1024)} MB downloaded)",
                )
            }
            else -> ModelDownloadState(
                modelId = descriptor.id,
                installed = false,
                totalBytes = descriptor.sizeBytes ?: 0L,
                statusLabel = if (descriptor.downloadUrl != null) "Ready to download" else "Manual import",
            )
        }
    }

    /**
     * Streams a resumable HTTPS Range download to `noBackupFilesDir/local_models/<id>.part`,
     * verifies optional SHA-256 digest, and atomically promotes to `.bin`.
     */
    fun downloadModel(descriptor: ModelDescriptor): Flow<ModelDownloadState> = flow {
        val url = descriptor.downloadUrl
            ?: throw IOException("No HTTPS download URL configured for ${descriptor.id}.")
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw IOException("Blocked non-HTTPS model URL.")
        }
        val part = partFile(descriptor.id)
        val target = modelFile(descriptor.id, descriptor)
        val existingBytes = if (part.exists()) part.length() else 0L

        val reqBuilder = Request.Builder().url(url).get()
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        emit(
            ModelDownloadState(
                modelId = descriptor.id,
                downloading = true,
                installedBytes = existingBytes,
                totalBytes = descriptor.sizeBytes ?: 0L,
                statusLabel = "Connecting…",
            )
        )

        downloadClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("Model download failed (HTTP ${response.code}).")
            }
            val append = response.code == 206 && existingBytes > 0L
            val contentLength = response.body.contentLength().coerceAtLeast(0L)
            val total = if (contentLength > 0L) (if (append) existingBytes + contentLength else contentLength) else (descriptor.sizeBytes ?: 0L)
            var downloaded = if (append) existingBytes else 0L
            var lastEmit = 0L

            FileOutputStream(part, append).use { out ->
                response.body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 250L) {
                            lastEmit = now
                            val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else 0f
                            emit(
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
            }

            // Optional SHA-256 integrity verification
            val expectedSha = descriptor.sha256?.trim()?.lowercase(Locale.US)
            if (!expectedSha.isNullOrBlank() && expectedSha.length == 64) {
                emit(
                    ModelDownloadState(
                        modelId = descriptor.id,
                        downloading = true,
                        progress = 0.99f,
                        installedBytes = downloaded,
                        totalBytes = total,
                        statusLabel = "Verifying SHA-256…",
                    )
                )
                val digest = MessageDigest.getInstance("SHA-256")
                part.inputStream().use { stream ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        digest.update(buf, 0, n)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
                if (actual != expectedSha) {
                    part.delete()
                    throw IOException("SHA-256 checksum mismatch for ${descriptor.id}.")
                }
            }

            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                throw IOException("Could not finalize downloaded model weights.")
            }
            emit(
                ModelDownloadState(
                    modelId = descriptor.id,
                    installed = true,
                    downloading = false,
                    progress = 1f,
                    installedBytes = target.length(),
                    totalBytes = target.length(),
                    statusLabel = "Installed (${target.length() / (1024 * 1024)} MB)",
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    fun deleteInstalledModel(modelId: String) {
        val safe = RegentsModelPathGuard.validateModelIdStem(modelId) ?: return
        synchronized(engineLock) {
            if (loadedModelPath?.contains(safe) == true) {
                runCatching { loadedEngine?.close() }
                loadedEngine = null
                loadedModelPath = null
            }
        }
        listOf("litertlm", "task", "bin").forEach { ext ->
            runCatching { RegentsModelPathGuard.resolveInside(modelsDir, "$safe.$ext") }
                .getOrNull()?.takeIf { it.exists() }?.delete()
        }
        runCatching { partFile(modelId) }.getOrNull()?.takeIf { it.exists() }?.delete()
    }

    fun close() {
        synchronized(engineLock) {
            runCatching { loadedEngine?.close() }
            loadedEngine = null
            loadedModelPath = null
        }
    }

    private fun getOrCreateLiteRtEngine(modelFile: File, maxTokens: Int): Engine = synchronized(engineLock) {
        val path = modelFile.absolutePath
        loadedEngine?.takeIf { loadedModelPath == path && it.isInitialized() }?.let { return it }

        runCatching { loadedEngine?.close() }
        loadedEngine = null
        loadedModelPath = null

        val cachePath = File(context.cacheDir, "litertlm_cache").apply { mkdirs() }.absolutePath
        val cappedTokens = maxTokens.coerceIn(512, 4096)

        val engine = try {
            Engine(
                EngineConfig(
                    modelPath = path,
                    backend = Backend.GPU(),
                    maxNumTokens = cappedTokens,
                    cacheDir = cachePath,
                )
            ).apply { initialize() }
        } catch (_: Throwable) {
            Engine(
                EngineConfig(
                    modelPath = path,
                    backend = Backend.CPU(),
                    maxNumTokens = cappedTokens,
                    cacheDir = cachePath,
                )
            ).apply { initialize() }
        }

        loadedEngine = engine
        loadedModelPath = path
        engine
    }

    fun streamLocalReply(
        model: ModelDescriptor,
        messages: List<OpenAiChatMessage>,
        toolSummaries: List<String>,
        telemetry: DeviceTelemetrySnapshot,
        parameters: InferenceParameters = InferenceParameters.BALANCED,
    ): Flow<ChatCompletionChunk> = flow {
        val lastUserPrompt = messages.lastOrNull { it.role == "user" }?.content.orEmpty()
        val weightFile = modelFile(model.id, model)
        val hasWeights = weightFile.exists() && weightFile.length() > 0L

        if (hasWeights) {
            val systemText = messages.firstOrNull { it.role == "system" }?.content
                ?.takeIf { it.isNotBlank() }
                ?: "You are Regents, a concise private on-device AI assistant."
            val clamped = parameters.clamped()
            val engine = getOrCreateLiteRtEngine(weightFile, clamped.maxTokens + 1024)
            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(systemText),
                samplerConfig = SamplerConfig(
                    topK = clamped.topK.coerceAtLeast(1),
                    topP = clamped.topP,
                    temperature = clamped.temperature,
                    seed = 0,
                ),
            )
            val promptWithHistory = buildString {
                val prior = messages.filter { it.role != "system" }.dropLast(1).takeLast(6)
                if (prior.isNotEmpty()) {
                    appendLine("Recent conversation:")
                    prior.forEach { m -> appendLine("${m.role.uppercase(Locale.US)}: ${m.content}") }
                    appendLine()
                }
                append(lastUserPrompt)
            }
            var emittedChars = 0
            engine.createConversation(convConfig).use { conversation ->
                conversation.sendMessageAsync(promptWithHistory).collect { msg ->
                    val piece = msg.contents.contents
                        .filterIsInstance<Content.Text>()
                        .joinToString("") { it.text }
                    if (piece.isNotEmpty()) {
                        emittedChars += piece.length
                        emit(ChatCompletionChunk(deltaText = piece))
                    }
                }
            }
            emit(
                ChatCompletionChunk(
                    promptTokens = (promptWithHistory.length / 4).coerceAtLeast(8),
                    completionTokens = (emittedChars / 4).coerceAtLeast(1),
                    finished = true,
                )
            )
            return@flow
        }

        val response = buildString {
            if (toolSummaries.isNotEmpty()) {
                appendLine("### Local Regents Context")
                toolSummaries.forEach { summary -> appendLine("- $summary") }
                appendLine()
            }
            appendLine("Running in **On-Device Private Mode** (LiteRT-LM ready) — zero bytes left this phone.")
            appendLine()
            if (!telemetry.meetsLocalModelRamGate) {
                appendLine(
                    "> This device reports **${"%.1f".format(Locale.US, telemetry.totalRamGb)} GB RAM** " +
                        "(7.5 GB+ recommended for 4B local weights). Pair **Cloak Desktop** over LAN/Tailscale " +
                        "or switch to **Venice Private TEE** for full 70B reasoning."
                )
                appendLine()
            } else {
                appendLine(
                    "Download LiteRT-LM weights for `${model.id}` in **Settings → On-Device Model Manager** for full offline GPU/CPU generation, pair **Cloak Desktop**, or switch to **Venice Private TEE**."
                )
                appendLine()
            }
            if (lastUserPrompt.isNotBlank() && toolSummaries.isEmpty()) {
                append("Prompt (`${lastUserPrompt.take(80)}${if (lastUserPrompt.length > 80) "…" else ""}`) remained strictly inside Android local memory.")
            }
        }.trim()

        val tokens = response.split(Regex("(?<=\\s)"))
        var emittedChars = 0
        for (chunk in tokens) {
            emit(ChatCompletionChunk(deltaText = chunk))
            emittedChars += chunk.length
            delay(18L)
        }
        emit(
            ChatCompletionChunk(
                promptTokens = (lastUserPrompt.length / 4).coerceAtLeast(8),
                completionTokens = (emittedChars / 4).coerceAtLeast(12),
                finished = true,
            )
        )
    }.flowOn(Dispatchers.Default)
}
