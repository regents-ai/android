package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.network.ParallelDownloadCheckpoint
import com.regentslabs.mobile.core.network.ParallelRangeDownloader
import com.regentslabs.mobile.core.network.ParallelRangePlanner
import com.regentslabs.mobile.core.network.ParallelRangeProtocolException
import com.regentslabs.mobile.core.network.RangeSegmentState
import com.regentslabs.mobile.core.network.RegentsHttpFactory
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.ConnectionPool
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit

class ParallelRangeDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `plans exact contiguous 4-way range segments for even, odd, and tiny file sizes`() {
        val even = ParallelRangePlanner.planSegments(totalBytes = 1_000_000L, maxStreams = 4)
        assertEquals(4, even.size)
        assertEquals(0L, even.first().start)
        assertEquals(999_999L, even.last().end)
        assertEquals(1_000_000L, even.sumOf { it.length })
        for (i in 1 until even.size) {
            assertEquals(even[i - 1].end + 1L, even[i].start)
        }

        val odd = ParallelRangePlanner.planSegments(totalBytes = 10_003L, maxStreams = 4)
        assertEquals(4, odd.size)
        assertEquals(10_003L, odd.sumOf { it.length })
        assertEquals(2501L, odd[0].length)
        assertEquals(2501L, odd[1].length)
        assertEquals(2501L, odd[2].length)
        assertEquals(2500L, odd[3].length)
        assertEquals(10_002L, odd.last().end)

        val tiny = ParallelRangePlanner.planSegments(totalBytes = 2L, maxStreams = 4)
        assertEquals(2, tiny.size)
        assertEquals(0L, tiny[0].start)
        assertEquals(0L, tiny[0].end)
        assertEquals(1L, tiny[1].start)
        assertEquals(1L, tiny[1].end)
    }

    @Test
    fun `rejects HTTP 200 and mismatched Content-Range fail-closed while accepting strict HTTP 206`() {
        // Strict valid 206 passes
        ParallelRangePlanner.validateSegmentResponse(
            statusCode = 206,
            contentRangeHeader = "bytes 100-199/400",
            expectedStart = 100L,
            expectedEnd = 199L,
            expectedTotal = 400L,
        )

        // HTTP 200 MUST fail closed
        var rejected200 = false
        try {
            ParallelRangePlanner.validateSegmentResponse(200, "bytes 100-199/400", 100L, 199L, 400L)
        } catch (e: ParallelRangeProtocolException) {
            rejected200 = e.message?.contains("200") == true
        }
        assertTrue("Expected HTTP 200 to fail closed", rejected200)

        // Missing or mismatched Content-Range on 206 MUST fail closed
        for (badRange in listOf(null, "", "bytes 0-199/400", "bytes 100-198/400", "bytes 100-199/500", "bytes */400")) {
            var rejected = false
            try {
                ParallelRangePlanner.validateSegmentResponse(206, badRange, 100L, 199L, 400L)
            } catch (_: ParallelRangeProtocolException) {
                rejected = true
            }
            assertTrue("Expected bad Content-Range '$badRange' to fail closed", rejected)
        }
    }

    @Test
    fun `downloads 4-way parallel Range file end-to-end and verifies exact bytes and SHA-256`() = runTest {
        val payload = ByteArray(262_144) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }
        val expectedSha = sha256Hex(payload)
        val rangeHeadersSeen = Collections.synchronizedList(mutableListOf<String>())

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "HEAD") {
                    return MockResponse.Builder()
                        .code(200)
                        .addHeader("Accept-Ranges", "bytes")
                        .addHeader("Content-Length", payload.size.toString())
                        .addHeader("ETag", "\"model-etag-v1\"")
                        .build()
                }
                val range = request.headers["Range"] ?: return MockResponse.Builder().code(400).build()
                rangeHeadersSeen += range
                val match = Regex("""bytes=(\d+)-(\d+)""").matchEntire(range)
                    ?: return MockResponse.Builder().code(416).build()
                val start = match.groupValues[1].toInt()
                val end = match.groupValues[2].toInt()
                val slice = payload.copyOfRange(start, end + 1)
                return MockResponse.Builder()
                    .code(206)
                    .addHeader("Content-Range", "bytes $start-$end/${payload.size}")
                    .addHeader("Content-Length", slice.size.toString())
                    .addHeader("ETag", "\"model-etag-v1\"")
                    .body(Buffer().write(slice))
                    .build()
            }
        }
        server.start()
        try {
            val url = server.url("/models/gemma.litertlm").toString()
            val partFile = File(tempFolder.root, "gemma.part")
            val cpFile = File(tempFolder.root, "gemma.part.json")
            val downloader = ParallelRangeDownloader(
                clientFactory = {
                    RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true)
                        .newBuilder()
                        .connectionPool(ConnectionPool(1, 10, TimeUnit.SECONDS))
                        .build()
                },
                minParallelBytes = 1024L,
                maxStreams = 4,
                checkpointIntervalMs = 200L,
                progressEmitIntervalMs = 50L,
            )

            val head = downloader.probeHead(url)
            assertNotNull(head)
            assertTrue(head!!.acceptRangesBytes)
            assertEquals(payload.size.toLong(), head.totalBytes)

            downloader.downloadParallel(url, partFile, cpFile, head)

            assertEquals(4, rangeHeadersSeen.size)
            assertArrayEquals(payload, partFile.readBytes())
            assertEquals(expectedSha, sha256Hex(partFile.readBytes()))
            val inspected = ParallelRangePlanner.inspectCheckpointBytes(cpFile)
            assertEquals(payload.size.toLong() to payload.size.toLong(), inspected)
        } finally {
            server.close()
        }
    }

    @Test
    fun `resumes partial segments from part_json checkpoint and rejects stale validators`() = runTest {
        val payload = ByteArray(16_000) { idx -> ((idx * 13 + 7) and 0xFF).toByte() }
        val partFile = File(tempFolder.root, "resume.part")
        val cpFile = File(tempFolder.root, "resume.part.json")
        val requestedRanges = Collections.synchronizedList(mutableListOf<String>())

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "HEAD") {
                    return MockResponse.Builder()
                        .code(200)
                        .addHeader("Accept-Ranges", "bytes")
                        .addHeader("Content-Length", payload.size.toString())
                        .addHeader("ETag", "\"etag-resume\"")
                        .build()
                }
                val range = request.headers["Range"] ?: return MockResponse.Builder().code(400).build()
                requestedRanges += range
                val match = Regex("""bytes=(\d+)-(\d+)""").matchEntire(range)!!
                val start = match.groupValues[1].toInt()
                val end = match.groupValues[2].toInt()
                val slice = payload.copyOfRange(start, end + 1)
                return MockResponse.Builder()
                    .code(206)
                    .addHeader("Content-Range", "bytes $start-$end/${payload.size}")
                    .addHeader("Content-Length", slice.size.toString())
                    .body(Buffer().write(slice))
                    .build()
            }
        }
        server.start()
        try {
            val url = server.url("/models/resume.litertlm").toString()
            // Preallocate .part and pre-populate segment 0 (done), segment 1 (done), segment 2 (half done), segment 3 (0).
            RandomAccessFile(partFile, "rw").use { raf ->
                raf.setLength(payload.size.toLong())
                raf.seek(0L)
                raf.write(payload, 0, 10_000) // covers seg 0 [0..3999], seg 1 [4000..7999], and half of seg 2 [8000..9999]
            }
            val cp = ParallelDownloadCheckpoint(
                version = 1,
                url = url,
                totalBytes = payload.size.toLong(),
                etag = "\"etag-resume\"",
                segments = listOf(
                    RangeSegmentState(0, 0L, 3999L, downloaded = 4000L),
                    RangeSegmentState(1, 4000L, 7999L, downloaded = 4000L),
                    RangeSegmentState(2, 8000L, 11999L, downloaded = 2000L),
                    RangeSegmentState(3, 12000L, 15999L, downloaded = 0L),
                ),
            )
            ParallelRangePlanner.saveCheckpointAtomic(cpFile, cp)

            // Verify incompatible ETag / URL rejects checkpoint
            assertNull(
                ParallelRangePlanner.loadCompatibleCheckpoint(cpFile, partFile, url, payload.size.toLong(), "\"different-etag\"", null)
            )
            assertNull(
                ParallelRangePlanner.loadCompatibleCheckpoint(cpFile, partFile, "$url/other", payload.size.toLong(), "\"etag-resume\"", null)
            )

            val downloader = ParallelRangeDownloader(
                clientFactory = { RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true) },
                minParallelBytes = 1024L,
                maxStreams = 4,
            )
            val head = downloader.probeHead(url)!!
            downloader.downloadParallel(url, partFile, cpFile, head)

            // Only the 2 incomplete segments should have been requested!
            assertEquals(setOf("bytes=10000-11999", "bytes=12000-15999"), requestedRanges.toSet())
            assertArrayEquals(payload, partFile.readBytes())
        } finally {
            server.close()
        }
    }

    @Test
    fun `parallel downloader fails closed when server returns HTTP 200 instead of 206`() = runTest {
        val payload = ByteArray(8_192) { 0x5A }
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "HEAD") {
                    return MockResponse.Builder()
                        .code(200)
                        .addHeader("Accept-Ranges", "bytes")
                        .addHeader("Content-Length", payload.size.toString())
                        .build()
                }
                // Misbehaving proxy strips Range and returns full 200 OK
                return MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Length", payload.size.toString())
                    .body(Buffer().write(payload))
                    .build()
            }
        }
        server.start()
        try {
            val url = server.url("/models/proxy-strip.litertlm").toString()
            val partFile = File(tempFolder.root, "strip.part")
            val cpFile = File(tempFolder.root, "strip.part.json")
            val downloader = ParallelRangeDownloader(
                clientFactory = { RegentsHttpFactory.createEphemeralClient(allowLanCleartext = true) },
                minParallelBytes = 1024L,
                maxStreams = 4,
            )
            val head = downloader.probeHead(url)!!
            var failedClosed = false
            try {
                downloader.downloadParallel(url, partFile, cpFile, head)
            } catch (e: ParallelRangeProtocolException) {
                failedClosed = e.message?.contains("200") == true
            }
            assertTrue("Expected ParallelRangeProtocolException on HTTP 200 response", failedClosed)
        } finally {
            server.close()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(Locale.US, it) }
}
