package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.RegentsJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class ParallelRangeProtocolException(message: String) : IOException(message)

@Serializable
data class RangeSegmentState(
    val index: Int,
    val start: Long,
    val end: Long,
    val downloaded: Long = 0L,
) {
    val length: Long
        get() = (end - start + 1L).coerceAtLeast(0L)

    val nextOffset: Long
        get() = start + downloaded

    val isComplete: Boolean
        get() = downloaded >= length
}

@Serializable
data class ParallelDownloadCheckpoint(
    val version: Int = 1,
    val url: String,
    val totalBytes: Long,
    val etag: String? = null,
    val lastModified: String? = null,
    val segments: List<RangeSegmentState>,
    val updatedAtEpochMs: Long = 0L,
) {
    val downloadedBytes: Long
        get() = segments.sumOf { it.downloaded.coerceIn(0L, it.length) }

    val isComplete: Boolean
        get() = totalBytes > 0L && segments.isNotEmpty() && segments.all { it.isComplete }

    val validator: String?
        get() = etag?.trim()?.takeIf { it.isNotEmpty() }
            ?: lastModified?.trim()?.takeIf { it.isNotEmpty() }
}

data class ParsedContentRange(
    val start: Long,
    val end: Long,
    val total: Long,
)

data class ParallelProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val activeStreams: Int,
)

object ParallelRangePlanner {
    const val DEFAULT_MIN_PARALLEL_BYTES: Long = 64L * 1024L * 1024L // 64 MiB
    const val DEFAULT_MAX_STREAMS: Int = 4
    private val CONTENT_RANGE_REGEX = Regex("""^bytes\s+(\d+)-(\d+)/(\d+)$""", RegexOption.IGNORE_CASE)

    fun planSegments(
        totalBytes: Long,
        maxStreams: Int = DEFAULT_MAX_STREAMS,
    ): List<RangeSegmentState> {
        require(totalBytes > 0L) { "totalBytes must be positive" }
        val streams = minOf(maxStreams.coerceIn(1, DEFAULT_MAX_STREAMS).toLong(), totalBytes).toInt()
        val baseSize = totalBytes / streams
        val remainder = totalBytes % streams
        val segments = ArrayList<RangeSegmentState>(streams)
        var cursor = 0L
        for (i in 0 until streams) {
            val segLen = baseSize + if (i < remainder) 1L else 0L
            val end = cursor + segLen - 1L
            segments += RangeSegmentState(index = i, start = cursor, end = end, downloaded = 0L)
            cursor = end + 1L
        }
        return segments
    }

    fun parseContentRange(header: String?): ParsedContentRange? {
        val trimmed = header?.trim() ?: return null
        val match = CONTENT_RANGE_REGEX.matchEntire(trimmed) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        if (start < 0L || end < start || total <= end) return null
        return ParsedContentRange(start = start, end = end, total = total)
    }

    /**
     * Enforces strict HTTP 206 Partial Content + matching Content-Range on parallel range segments.
     * Fails closed on HTTP 200 (proxy stripping / ignored Range header) or mismatched byte boundaries.
     */
    fun validateSegmentResponse(
        statusCode: Int,
        contentRangeHeader: String?,
        expectedStart: Long,
        expectedEnd: Long,
        expectedTotal: Long,
    ) {
        if (statusCode == 200) {
            throw ParallelRangeProtocolException(
                "Refused HTTP 200 full-body response for parallel Range segment; HTTP 206 Partial Content is required."
            )
        }
        if (statusCode != 206) {
            throw ParallelRangeProtocolException(
                "Expected HTTP 206 Partial Content for parallel Range segment, received HTTP $statusCode."
            )
        }
        val parsed = parseContentRange(contentRangeHeader)
            ?: throw ParallelRangeProtocolException(
                "Missing or malformed Content-Range header '${contentRangeHeader.orEmpty()}' on HTTP 206 response."
            )
        if (parsed.start != expectedStart || parsed.end != expectedEnd || parsed.total != expectedTotal) {
            throw ParallelRangeProtocolException(
                "Mismatched Content-Range 'bytes ${parsed.start}-${parsed.end}/${parsed.total}'; " +
                    "expected 'bytes $expectedStart-$expectedEnd/$expectedTotal'."
            )
        }
    }

    fun loadCompatibleCheckpoint(
        checkpointFile: File,
        partFile: File,
        url: String,
        totalBytes: Long,
        etag: String?,
        lastModified: String?,
    ): ParallelDownloadCheckpoint? {
        if (!checkpointFile.isFile || !partFile.isFile || partFile.length() != totalBytes) return null
        val raw = runCatching { checkpointFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val cp = runCatching { RegentsJson.default.decodeFromString<ParallelDownloadCheckpoint>(raw) }.getOrNull()
            ?: return null
        if (cp.version != 1 || cp.url != url || cp.totalBytes != totalBytes || cp.segments.isEmpty()) {
            return null
        }
        if (!validatorsCompatible(cp.etag, etag) || !validatorsCompatible(cp.lastModified, lastModified)) {
            return null
        }
        // Verify contiguous coverage of [0, totalBytes - 1] with valid progress bounds.
        val sorted = cp.segments.sortedBy { it.index }
        var expectedStart = 0L
        for (seg in sorted) {
            if (seg.start != expectedStart || seg.end < seg.start || seg.downloaded < 0L || seg.downloaded > seg.length) {
                return null
            }
            expectedStart = seg.end + 1L
        }
        if (expectedStart != totalBytes) return null
        return cp.copy(segments = sorted)
    }

    fun saveCheckpointAtomic(
        checkpointFile: File,
        checkpoint: ParallelDownloadCheckpoint,
    ) {
        val parent = checkpointFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val encoded = RegentsJson.default.encodeToString(checkpoint)
        val tmp = File(checkpointFile.parentFile, "${checkpointFile.name}.tmp")
        tmp.writeText(encoded, Charsets.UTF_8)
        if (!tmp.renameTo(checkpointFile)) {
            checkpointFile.writeText(encoded, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun inspectCheckpointBytes(checkpointFile: File): Pair<Long, Long>? {
        if (!checkpointFile.isFile) return null
        val raw = runCatching { checkpointFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val cp = runCatching { RegentsJson.default.decodeFromString<ParallelDownloadCheckpoint>(raw) }.getOrNull()
            ?: return null
        if (cp.version != 1 || cp.totalBytes <= 0L || cp.segments.isEmpty()) return null
        return cp.downloadedBytes to cp.totalBytes
    }

    private fun validatorsCompatible(saved: String?, fresh: String?): Boolean {
        val s = saved?.trim()?.takeIf { it.isNotEmpty() }
        val f = fresh?.trim()?.takeIf { it.isNotEmpty() }
        // If only one side has a validator, refuse to splice; if both are absent, allow only when URL + totalBytes match.
        if (s == null && f == null) return true
        if (s == null || f == null) return false
        return s == f
    }
}

/**
 * 4-way intra-file parallel HTTP Range downloader:
 * - Probes `HEAD` for `Accept-Ranges: bytes` + exact `Content-Length`.
 * - Preallocates `.part` and spawns up to 4 independent OkHttp clients/connections writing to
 *   disjoint offsets via `RandomAccessFile` + `FileChannel`.
 * - Enforces strict HTTP 206 + `Content-Range` (fail-closed on HTTP 200).
 * - Atomically checkpoints segment progress into `<file>.part.json` every 2 seconds and on exit.
 */
class ParallelRangeDownloader(
    private val clientFactory: () -> OkHttpClient,
    val minParallelBytes: Long = ParallelRangePlanner.DEFAULT_MIN_PARALLEL_BYTES,
    val maxStreams: Int = ParallelRangePlanner.DEFAULT_MAX_STREAMS,
    private val checkpointIntervalMs: Long = 2_000L,
    private val progressEmitIntervalMs: Long = 250L,
) {
    data class HeadProbe(
        val totalBytes: Long,
        val acceptRangesBytes: Boolean,
        val etag: String?,
        val lastModified: String?,
    ) {
        val validator: String?
            get() = etag?.trim()?.takeIf { it.isNotEmpty() }
                ?: lastModified?.trim()?.takeIf { it.isNotEmpty() }
    }

    sealed interface HeadProbeResult {
        data class Supported(val head: HeadProbe) : HeadProbeResult
        data object Unsupported : HeadProbeResult
        data class TransientFailure(val error: IOException) : HeadProbeResult
    }

    /**
     * Distinguishes explicit lack of Range support (`Unsupported`) from transient transport/5xx errors
     * (`TransientFailure`) so paused `.part.json` parallel checkpoints are NEVER wiped on flaky links
     * (matching iOS Build 23 `InklingParallelRangeDownloader.probeRangeSupport`).
     */
    fun probeHeadDetailed(
        url: String,
        registerCall: (Call) -> Unit = {},
        unregisterCall: (Call) -> Unit = {},
    ): HeadProbeResult {
        val req = Request.Builder()
            .url(url)
            .head()
            .header("Accept-Encoding", "identity")
            .build()
        val call = clientFactory().newCall(req)
        registerCall(call)
        return try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    return if (RegentsRetryPolicy.isTransientHttpStatus(response.code)) {
                        HeadProbeResult.TransientFailure(IOException("Transient HEAD HTTP ${response.code}"))
                    } else {
                        HeadProbeResult.Unsupported
                    }
                }
                val contentLength = response.header("Content-Length")?.trim()?.toLongOrNull()
                    ?: return HeadProbeResult.Unsupported
                if (contentLength <= 0L) return HeadProbeResult.Unsupported
                val acceptRanges = response.headers("Accept-Ranges")
                    .flatMap { it.split(',') }
                    .any { it.trim().equals("bytes", ignoreCase = true) }
                if (!acceptRanges) return HeadProbeResult.Unsupported
                HeadProbeResult.Supported(
                    HeadProbe(
                        totalBytes = contentLength,
                        acceptRangesBytes = true,
                        etag = response.header("ETag")?.trim()?.takeIf { it.isNotEmpty() },
                        lastModified = response.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() },
                    )
                )
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } catch (io: IOException) {
            HeadProbeResult.TransientFailure(io)
        } finally {
            unregisterCall(call)
        }
    }

    fun probeHead(
        url: String,
        registerCall: (Call) -> Unit = {},
        unregisterCall: (Call) -> Unit = {},
    ): HeadProbe? = when (val res = probeHeadDetailed(url, registerCall, unregisterCall)) {
        is HeadProbeResult.Supported -> res.head
        HeadProbeResult.Unsupported,
        is HeadProbeResult.TransientFailure,
        -> null
    }

    suspend fun downloadParallel(
        url: String,
        partFile: File,
        checkpointFile: File,
        head: HeadProbe,
        maxStreamsOverride: Int = maxStreams,
        registerCall: (Call) -> Unit = {},
        unregisterCall: (Call) -> Unit = {},
        onProgress: suspend (ParallelProgress) -> Unit = {},
    ) {
        require(head.acceptRangesBytes) { "Server does not advertise Accept-Ranges: bytes" }
        require(head.totalBytes > 0L) { "Exact Content-Length is required for parallel Range downloads" }

        val existingCheckpoint = ParallelRangePlanner.loadCompatibleCheckpoint(
            checkpointFile = checkpointFile,
            partFile = partFile,
            url = url,
            totalBytes = head.totalBytes,
            etag = head.etag,
            lastModified = head.lastModified,
        )

        val initialCheckpoint = if (existingCheckpoint != null) {
            existingCheckpoint
        } else {
            checkpointFile.delete()
            if (partFile.exists()) partFile.delete()
            partFile.parentFile?.mkdirs()
            RandomAccessFile(partFile, "rw").use { raf ->
                raf.setLength(head.totalBytes)
            }
            ParallelDownloadCheckpoint(
                version = 1,
                url = url,
                totalBytes = head.totalBytes,
                etag = head.etag,
                lastModified = head.lastModified,
                segments = ParallelRangePlanner.planSegments(
                    head.totalBytes,
                    maxStreamsOverride.coerceIn(1, ParallelRangePlanner.DEFAULT_MAX_STREAMS),
                ),
                updatedAtEpochMs = System.currentTimeMillis(),
            ).also { ParallelRangePlanner.saveCheckpointAtomic(checkpointFile, it) }
        }

        val segmentProgress = Array(initialCheckpoint.segments.size) { idx ->
            AtomicLong(initialCheckpoint.segments[idx].downloaded)
        }
        val totalDownloaded = AtomicLong(initialCheckpoint.downloadedBytes)
        val activeStreams = AtomicInteger(0)

        fun snapshotCheckpoint(): ParallelDownloadCheckpoint = initialCheckpoint.copy(
            segments = initialCheckpoint.segments.mapIndexed { idx, seg ->
                seg.copy(downloaded = segmentProgress[idx].get().coerceIn(0L, seg.length))
            },
            updatedAtEpochMs = System.currentTimeMillis(),
        )

        if (initialCheckpoint.isComplete) {
            onProgress(ParallelProgress(head.totalBytes, head.totalBytes, 0))
            return
        }

        try {
            coroutineScope {
                val reporterJob = launch(Dispatchers.IO) {
                    var lastCheckpointMs = System.currentTimeMillis()
                    while (isActive) {
                        delay(progressEmitIntervalMs)
                        val now = System.currentTimeMillis()
                        if (now - lastCheckpointMs >= checkpointIntervalMs) {
                            lastCheckpointMs = now
                            runCatching { ParallelRangePlanner.saveCheckpointAtomic(checkpointFile, snapshotCheckpoint()) }
                        }
                        onProgress(
                            ParallelProgress(
                                downloadedBytes = totalDownloaded.get().coerceAtMost(head.totalBytes),
                                totalBytes = head.totalBytes,
                                activeStreams = activeStreams.get().coerceAtLeast(1),
                            )
                        )
                    }
                }

                try {
                    val workerJobs = initialCheckpoint.segments.mapIndexedNotNull { idx, seg ->
                        if (seg.isComplete) return@mapIndexedNotNull null
                        async(Dispatchers.IO) {
                            downloadSegment(
                                url = url,
                                partFile = partFile,
                                segment = seg,
                                totalBytes = head.totalBytes,
                                validator = head.validator,
                                segmentCounter = segmentProgress[idx],
                                totalCounter = totalDownloaded,
                                activeStreams = activeStreams,
                                registerCall = registerCall,
                                unregisterCall = unregisterCall,
                            )
                        }
                    }
                    workerJobs.awaitAll()
                } finally {
                    reporterJob.cancel()
                }
            }

            // Ensure all segment bytes are flushed to storage before SHA-256 verification.
            RandomAccessFile(partFile, "rw").use { raf ->
                raf.fd.sync()
            }
            ParallelRangePlanner.saveCheckpointAtomic(checkpointFile, snapshotCheckpoint())
            onProgress(ParallelProgress(totalDownloaded.get().coerceAtMost(head.totalBytes), head.totalBytes, 0))
        } catch (ce: CancellationException) {
            runCatching { ParallelRangePlanner.saveCheckpointAtomic(checkpointFile, snapshotCheckpoint()) }
            throw ce
        } catch (t: Throwable) {
            runCatching { ParallelRangePlanner.saveCheckpointAtomic(checkpointFile, snapshotCheckpoint()) }
            throw t
        }
    }

    private suspend fun downloadSegment(
        url: String,
        partFile: File,
        segment: RangeSegmentState,
        totalBytes: Long,
        validator: String?,
        segmentCounter: AtomicLong,
        totalCounter: AtomicLong,
        activeStreams: AtomicInteger,
        registerCall: (Call) -> Unit,
        unregisterCall: (Call) -> Unit,
    ) {
        val currentDone = segmentCounter.get()
        if (currentDone >= segment.length) return
        val rangeStart = segment.start + currentDone
        val rangeEnd = segment.end
        val expectedRemaining = rangeEnd - rangeStart + 1L

        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Range", "bytes=$rangeStart-$rangeEnd")
            .header("Accept-Encoding", "identity")
        if (!validator.isNullOrBlank()) {
            reqBuilder.header("If-Range", validator)
        }

        // Dedicated OkHttpClient per segment so HTTP/2 never collapses parallel streams onto one socket.
        val call = clientFactory().newCall(reqBuilder.build())
        registerCall(call)
        activeStreams.incrementAndGet()
        val cancelHandle = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { call.cancel() }
        }
        try {
            call.execute().use { response ->
                ParallelRangePlanner.validateSegmentResponse(
                    statusCode = response.code,
                    contentRangeHeader = response.header("Content-Range"),
                    expectedStart = rangeStart,
                    expectedEnd = rangeEnd,
                    expectedTotal = totalBytes,
                )

                var writePos = rangeStart
                var writtenThisAttempt = 0L
                RandomAccessFile(partFile, "rw").use { raf ->
                    val channel = raf.channel
                    response.body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (writtenThisAttempt + read > expectedRemaining) {
                                throw ParallelRangeProtocolException(
                                    "Range segment ${segment.index} overflowed declared byte boundary."
                                )
                            }
                            val byteBuf = ByteBuffer.wrap(buffer, 0, read)
                            while (byteBuf.hasRemaining()) {
                                writePos += channel.write(byteBuf, writePos)
                            }
                            writtenThisAttempt += read
                            segmentCounter.addAndGet(read.toLong())
                            totalCounter.addAndGet(read.toLong())
                        }
                    }
                }
                if (writtenThisAttempt != expectedRemaining) {
                    throw IOException(
                        String.format(
                            Locale.US,
                            "Range segment %d truncated: expected %d bytes, received %d.",
                            segment.index,
                            expectedRemaining,
                            writtenThisAttempt,
                        )
                    )
                }
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } finally {
            cancelHandle?.dispose()
            activeStreams.decrementAndGet()
            unregisterCall(call)
        }
    }
}
