package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.RegentsJson
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.security.SecretTripwire
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale

enum class FeedbackKind(val wireValue: String, val label: String) {
    FEEDBACK("feedback", "Feedback"),
    BUG_REPORT("bug_report", "Bug Report"),
    SCREENSHOT("screenshot", "Screenshot"),
}

data class PreparedFeedbackImage(
    val filename: String,
    val contentType: String,
    val bytes: ByteArray,
    val isCurrentScreen: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreparedFeedbackImage) return false
        return filename == other.filename &&
            contentType == other.contentType &&
            bytes.contentEquals(other.bytes) &&
            isCurrentScreen == other.isCurrentScreen
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + contentType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + isCurrentScreen.hashCode()
        return result
    }
}

data class FeedbackSubmissionRequest(
    val kind: FeedbackKind,
    val message: String,
    val appVersion: String,
    val activeView: String? = null,
    val platform: String = "android",
    val attachments: List<PreparedFeedbackImage> = emptyList(),
)

@Serializable
data class FeedbackSubmissionReceipt(
    val ok: Boolean = true,
    val id: String,
    @SerialName("risk_level") val riskLevel: String = "low",
    @SerialName("attachment_count") val attachmentCount: Int = 0,
    @SerialName("secrets_redacted") val secretsRedacted: Boolean = false,
    val message: String = "Feedback received.",
)

@Serializable
private data class FeedbackImageMetaWire(
    @SerialName("is_current_screen") val isCurrentScreen: Boolean,
)

@Serializable
private data class FeedbackErrorEnvelope(
    val error: FeedbackErrorInner? = null,
) {
    @Serializable
    data class FeedbackErrorInner(val message: String? = null)
}

sealed class FeedbackSubmitException(message: String) : Exception(message) {
    class BlockedByLocalOnly : FeedbackSubmitException(
        "Sending feedback is blocked in Local Only mode. Switch Allowed Connections in Settings or copy/email your feedback locally.",
    )

    class EmptySubmission : FeedbackSubmitException(
        "Enter a feedback message or attach a screenshot before sending.",
    )

    class SecretsDetected(val secretKinds: List<String>) : FeedbackSubmitException(
        "Blocked send: detected possible secrets (${secretKinds.joinToString(", ")}). Remove or scrub them first.",
    )

    class TooManyImages(val maxImages: Int) : FeedbackSubmitException(
        "Direct send supports at most $maxImages images per submission.",
    )

    class InvalidImage(val filename: String) : FeedbackSubmitException(
        "Could not prepare $filename as a valid PNG, JPEG, or WebP image.",
    )

    class ImageTooLarge(val filename: String) : FeedbackSubmitException(
        "$filename exceeds the 4 MB per-image limit.",
    )

    class TotalImagesTooLarge : FeedbackSubmitException(
        "Attached images exceed the 10 MB total direct-send limit.",
    )

    class RateLimited(val retryAfterSeconds: Int?) : FeedbackSubmitException(
        retryAfterSeconds?.let { "Too many feedback submissions. Try again in ${it}s." }
            ?: "Too many feedback submissions. Please try again shortly.",
    )

    class ServerRejected(val statusCode: Int, val detail: String) : FeedbackSubmitException(detail)

    class NetworkFailure(val detail: String) : FeedbackSubmitException(
        "Could not reach Regents Sentinel: $detail",
    )
}

/**
 * Direct feedback & screenshot submitter matching Cloak Desktop's `FeedbackSubmitter.swift`
 * contract against `https://sentinel.regents.sh/api/feedback`.
 *
 * Security invariants:
 * - Zero automatic telemetry: runs only on explicit user Send.
 * - Hard-refuses outbound submission in [AllowedConnectionsPolicy.LOCAL_ONLY].
 * - Blocks accidental secret exfiltration via [SecretTripwire.scan] before network I/O.
 * - Verifies image magic bytes (PNG/JPEG/WebP), filename hygiene, and 4 MiB / 10 MiB caps.
 * - Uses an ephemeral OkHttp client with zero cookies and no automatic redirects.
 */
class FeedbackSubmitter(
    private val endpointUrl: String = PRODUCTION_ENDPOINT,
    private val userAgentRelease: String = "Android",
    private val httpClient: OkHttpClient = defaultClient(),
) {

    fun buildRequest(
        submission: FeedbackSubmissionRequest,
        connectionsPolicy: AllowedConnectionsPolicy,
    ): Request {
        if (connectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) {
            throw FeedbackSubmitException.BlockedByLocalOnly()
        }

        val parsedUrl = endpointUrl.trim().toHttpUrlOrNull()
            ?: throw FeedbackSubmitException.NetworkFailure("Invalid feedback endpoint URL.")
        val isLoopback = parsedUrl.host == "127.0.0.1" || parsedUrl.host == "localhost" || parsedUrl.host == "::1"
        if (!parsedUrl.isHttps && !isLoopback) {
            throw FeedbackSubmitException.NetworkFailure("Feedback endpoint must use HTTPS.")
        }

        val trimmedMessage = submission.message.trim().take(MAX_MESSAGE_CHARACTERS)
        if (trimmedMessage.isEmpty() && submission.attachments.isEmpty()) {
            throw FeedbackSubmitException.EmptySubmission()
        }

        val secretHits = SecretTripwire.scan(trimmedMessage)
        if (secretHits.isNotEmpty()) {
            throw FeedbackSubmitException.SecretsDetected(secretHits.map { it.label }.distinct())
        }

        if (submission.attachments.size > MAX_DIRECT_IMAGES) {
            throw FeedbackSubmitException.TooManyImages(MAX_DIRECT_IMAGES)
        }

        val validatedImages = mutableListOf<PreparedFeedbackImage>()
        var totalImageBytes = 0
        for (rawImg in submission.attachments) {
            val safeName = sanitizeFilename(rawImg.filename)
            val detectedMime = detectSupportedImageMime(rawImg.bytes)
                ?: throw FeedbackSubmitException.InvalidImage(safeName)
            if (rawImg.bytes.size > MAX_SINGLE_IMAGE_BYTES) {
                throw FeedbackSubmitException.ImageTooLarge(safeName)
            }
            totalImageBytes += rawImg.bytes.size
            if (totalImageBytes > MAX_TOTAL_IMAGE_BYTES) {
                throw FeedbackSubmitException.TotalImagesTooLarge()
            }
            val finalExt = when (detectedMime) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }
            validatedImages += PreparedFeedbackImage(
                filename = ensureExtension(safeName, finalExt),
                contentType = detectedMime,
                bytes = rawImg.bytes,
                isCurrentScreen = rawImg.isCurrentScreen,
            )
        }

        val resolvedKind = if (trimmedMessage.isEmpty() && validatedImages.isNotEmpty()) {
            FeedbackKind.SCREENSHOT
        } else {
            submission.kind
        }

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("kind", resolvedKind.wireValue)
            .addFormDataPart("message", trimmedMessage)
            .addFormDataPart("app_version", submission.appVersion.trim().ifEmpty { "3.0.0" }.take(64))
            .addFormDataPart("platform", submission.platform.trim().lowercase(Locale.US).ifEmpty { "android" })

        val cleanView = submission.activeView?.trim()?.take(MAX_ACTIVE_VIEW_CHARACTERS)
        if (!cleanView.isNullOrEmpty()) {
            multipart.addFormDataPart("active_view", cleanView)
        }

        if (validatedImages.isNotEmpty()) {
            val metaJson = RegentsJson.default.encodeToString(
                validatedImages.map { FeedbackImageMetaWire(isCurrentScreen = it.isCurrentScreen) },
            )
            multipart.addFormDataPart("image_meta", metaJson)
            for (img in validatedImages) {
                multipart.addFormDataPart(
                    name = "images[]",
                    filename = img.filename,
                    body = img.bytes.toRequestBody(img.contentType.toMediaType()),
                )
            }
        }

        return Request.Builder()
            .url(parsedUrl)
            .post(multipart.build())
            .header("Accept", "application/json")
            .header("User-Agent", "RegentsMobile/${submission.appVersion.take(32)} ($userAgentRelease)")
            .build()
    }

    suspend fun submit(
        submission: FeedbackSubmissionRequest,
        connectionsPolicy: AllowedConnectionsPolicy,
    ): FeedbackSubmissionReceipt = withContext(Dispatchers.IO) {
        val request = buildRequest(submission, connectionsPolicy)
        val response = try {
            httpClient.newCall(request).execute()
        } catch (blocked: PrivacyPolicyBlockedException) {
            throw FeedbackSubmitException.BlockedByLocalOnly()
        } catch (t: Throwable) {
            throw FeedbackSubmitException.NetworkFailure(t.message ?: t.javaClass.simpleName)
        }

        response.use { res ->
            val rawBody = res.body.string()
            if (res.isSuccessful) {
                return@withContext runCatching {
                    RegentsJson.default.decodeFromString<FeedbackSubmissionReceipt>(rawBody)
                }.getOrElse {
                    throw FeedbackSubmitException.ServerRejected(res.code, "Invalid receipt from Sentinel.")
                }
            }
            if (res.code == 429) {
                val retryAfter = res.header("Retry-After")?.trim()?.toIntOrNull()
                throw FeedbackSubmitException.RateLimited(retryAfter)
            }
            val parsedMessage = runCatching {
                RegentsJson.default.decodeFromString<FeedbackErrorEnvelope>(rawBody).error?.message
            }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: "Sentinel returned HTTP ${res.code}."
            throw FeedbackSubmitException.ServerRejected(res.code, parsedMessage)
        }
    }

    companion object {
        const val PRODUCTION_ENDPOINT = "https://sentinel.regents.sh/api/feedback"
        const val DOCS_URL = "https://regents.sh/docs"
        const val PATCHBAY_URL = "https://regents.sh/patchbay/cloak"
        const val SUPPORT_EMAIL = "build@regents.sh"
        const val MAX_DIRECT_IMAGES = 4
        const val MAX_SINGLE_IMAGE_BYTES = 4 * 1024 * 1024
        const val MAX_TOTAL_IMAGE_BYTES = 10 * 1024 * 1024
        const val MAX_MESSAGE_CHARACTERS = 8_000
        const val MAX_ACTIVE_VIEW_CHARACTERS = 80
        const val MAX_IMAGE_EDGE_PIXELS = 2_560

        fun defaultClient(): OkHttpClient = RegentsHttpFactory.createEphemeralClient(
            allowLanCleartext = false,
            connectTimeoutMs = 20_000L,
            readTimeoutMs = 35_000L,
            followRedirects = false,
        )

        internal fun detectSupportedImageMime(bytes: ByteArray): String? {
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() &&
                bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() &&
                bytes[7] == 0x0A.toByte()
            ) {
                return "image/png"
            }
            if (bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            ) {
                return "image/jpeg"
            }
            if (bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte()
            ) {
                return "image/webp"
            }
            return null
        }

        internal fun sanitizeFilename(raw: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\')
            val cleaned = buildString(base.length) {
                for (ch in base) {
                    val ok = ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '.' || ch == '_' || ch == '-'
                    append(if (ok) ch else '_')
                }
            }.trim('.', '_')
            return if (cleaned.isEmpty()) "screenshot" else cleaned.take(64)
        }

        internal fun ensureExtension(filename: String, ext: String): String {
            val stem = filename.substringBeforeLast('.').ifBlank { "screenshot" }
            return "$stem.$ext"
        }
    }
}
