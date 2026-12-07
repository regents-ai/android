package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakPendingApprovalsResponse
import com.regentslabs.mobile.core.model.CloakScreenshotFolder
import com.regentslabs.mobile.core.model.CloakScreenshotFoldersResponse
import com.regentslabs.mobile.core.model.CloakScreenshotSearchSession
import com.regentslabs.mobile.core.model.CloakTransferItem
import com.regentslabs.mobile.core.model.CloakTransfersResponse
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.qr.LanHostValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class CloakSignatureException(message: String) : IOException(message)

/**
 * Cloak Desktop Companion v2 protocol client.
 *
 * Security invariants matching Regents iOS 3.0 & Cloak Desktop:
 * - LAN-first (3.5s connect timeout) with automatic HTTPS Tailscale (`*.ts.net`, 8s timeout) failover.
 * - Redirects disabled on all requests.
 * - Constant-time HMAC-SHA256 `X-Cloak-Signature: hmac-sha256=<64-hex>` verification using key
 *   `SHA256("cloak-companion-sig-v1:" + hex(SHA256(bearerToken)))` on wallet summaries and `.cloakvault` Guardian bundles.
 * - 1.48 MB hard ceiling on fetched screenshot search result images.
 */
class CloakCompanionClient(
    private val lanClient: OkHttpClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = true,
        connectTimeoutMs = 3_500L,
        readTimeoutMs = 25_000L,
        followRedirects = false,
    ),
    private val tailscaleClient: OkHttpClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = false,
        connectTimeoutMs = 8_000L,
        readTimeoutMs = 30_000L,
        followRedirects = false,
    ),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Serializable
    data class PairResponse(
        val deviceId: String,
        val deviceName: String,
        val bearerToken: String,
        val platform: String = "macOS",
        val cloakVersion: String? = null,
        val tailscaleUrl: String? = null,
        val fingerprint: String? = null,
    )

    @Serializable
    data class ChatTurnRequest(
        val prompt: String,
        val threadId: String? = null,
        val modelId: String? = null,
    )

    @Serializable
    data class ChatTurnResponse(
        val reply: String,
        val modelId: String? = null,
        val promptTokens: Int? = null,
        val completionTokens: Int? = null,
        val latencyMs: Long? = null,
    )

    suspend fun pairDevice(
        endpointUrl: String,
        tailscaleUrl: String?,
        pairingCode: String,
        mobileDeviceName: String = "Regents Android",
    ): PairResponse {
        @Serializable
        data class PairBody(val pairingCode: String, val deviceName: String, val platform: String = "android")
        val body = json.encodeToString(PairBody(pairingCode, mobileDeviceName))
        val (raw, _) = executeWithFailover(
            lanEndpoint = endpointUrl,
            tailscaleEndpoint = tailscaleUrl,
            path = "/v1/pair",
            method = "POST",
            bearerToken = null,
            bodyJson = body,
            requireHmacSignature = false,
        )
        return json.decodeFromString(raw)
    }

    suspend fun getDeviceStatus(device: CloakPairedDevice, bearerToken: String): CloakPairedDevice {
        val (raw, transport) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/device",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
        val parsed = runCatching { json.decodeFromString<CloakPairedDevice>(raw) }.getOrNull()
        return (parsed ?: device).copy(
            activeTransport = transport,
            lastSeenEpochMs = System.currentTimeMillis(),
        )
    }

    suspend fun unpairDevice(device: CloakPairedDevice, bearerToken: String) {
        executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/device",
            method = "DELETE",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
    }

    suspend fun getWalletsSummary(device: CloakPairedDevice, bearerToken: String): CloakWalletsSummaryResponse {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/wallets/summary",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = true,
        )
        return json.decodeFromString<CloakWalletsSummaryResponse>(raw).copy(
            signatureVerified = true,
            fetchedAtEpochMs = System.currentTimeMillis(),
        )
    }

    suspend fun getGuardianBundle(device: CloakPairedDevice, bearerToken: String): CloakVaultGuardianBundle {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/vault/guardian-bundle",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = true,
        )
        val bundle = json.decodeFromString<CloakVaultGuardianBundle>(raw).copy(signatureVerified = true)
        when (val check = bundle.verify()) {
            CloakVaultGuardianBundle.VerificationResult.Valid -> return bundle
            is CloakVaultGuardianBundle.VerificationResult.Invalid ->
                throw CloakSignatureException("Guardian vault verification failed: ${check.reason}")
        }
    }

    suspend fun getPendingApprovals(device: CloakPairedDevice, bearerToken: String): List<CloakPendingApproval> {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/approvals/pending",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
        return runCatching { json.decodeFromString<CloakPendingApprovalsResponse>(raw).approvals }
            .getOrElse { json.decodeFromString<List<CloakPendingApproval>>(raw) }
    }

    suspend fun submitApprovalDecision(
        device: CloakPairedDevice,
        bearerToken: String,
        approvalId: String,
        approved: Boolean,
        biometricVerified: Boolean = true,
    ) {
        @Serializable
        data class DecisionBody(val decision: String, val biometricVerified: Boolean)
        val body = json.encodeToString(DecisionBody(if (approved) "approve" else "deny", biometricVerified))
        executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/approvals/$approvalId/decision",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = body,
            requireHmacSignature = false,
        )
    }

    suspend fun sendChatTurn(
        device: CloakPairedDevice,
        bearerToken: String,
        request: ChatTurnRequest,
    ): ChatTurnResponse {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/chat/turn",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = json.encodeToString(request),
            requireHmacSignature = false,
        )
        return json.decodeFromString(raw)
    }

    suspend fun listTransfers(device: CloakPairedDevice, bearerToken: String): List<CloakTransferItem> {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/transfers",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
        return runCatching { json.decodeFromString<CloakTransfersResponse>(raw).transfers }
            .getOrElse { json.decodeFromString<List<CloakTransferItem>>(raw) }
    }

    suspend fun createTransfer(
        device: CloakPairedDevice,
        bearerToken: String,
        kind: String,
        title: String,
        content: String,
    ): CloakTransferItem {
        @Serializable
        data class CreateTransferBody(val kind: String, val title: String, val content: String)
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/transfers",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = json.encodeToString(CreateTransferBody(kind, title, content)),
            requireHmacSignature = false,
        )
        return json.decodeFromString(raw)
    }

    suspend fun deleteTransfer(device: CloakPairedDevice, bearerToken: String, transferId: String) {
        executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/transfers/$transferId",
            method = "DELETE",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
    }

    suspend fun listScreenshotFolders(device: CloakPairedDevice, bearerToken: String): List<CloakScreenshotFolder> {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/screenshots/folders",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
        return runCatching { json.decodeFromString<CloakScreenshotFoldersResponse>(raw).folders }
            .getOrElse { json.decodeFromString<List<CloakScreenshotFolder>>(raw) }
    }

    suspend fun startScreenshotSearch(
        device: CloakPairedDevice,
        bearerToken: String,
        query: String,
        folderId: String? = null,
    ): CloakScreenshotSearchSession {
        @Serializable
        data class SearchBody(val query: String, val folderId: String? = null)
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/screenshots/search",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = json.encodeToString(SearchBody(query, folderId)),
            requireHmacSignature = false,
        )
        return json.decodeFromString(raw)
    }

    suspend fun getScreenshotSearch(
        device: CloakPairedDevice,
        bearerToken: String,
        searchId: String,
    ): CloakScreenshotSearchSession {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/screenshots/search/$searchId",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
        return json.decodeFromString(raw)
    }

    suspend fun deleteScreenshotSearch(device: CloakPairedDevice, bearerToken: String, searchId: String) {
        executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/screenshots/search/$searchId",
            method = "DELETE",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
    }

    suspend fun fetchScreenshotResultBytes(
        device: CloakPairedDevice,
        bearerToken: String,
        searchId: String,
        resultId: String,
    ): ByteArray = withContext(Dispatchers.IO) {
        val candidates = buildCandidates(device.endpointUrl, device.tailscaleUrl)
        var lastError: Exception? = null
        for ((base, useTailscale) in candidates) {
            try {
                val httpClient = if (useTailscale) tailscaleClient else lanClient
                val request = Request.Builder()
                    .url("${base.trimEnd('/')}/v1/screenshots/search/$searchId/results/$resultId")
                    .get()
                    .header("Authorization", "Bearer $bearerToken")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw RegentsApiException(response.code, "Screenshot fetch failed")
                    }
                    val bytes = response.body.bytes()
                    if (bytes.size > MAX_SCREENSHOT_BYTES) {
                        throw IOException("Screenshot image exceeds 1.48 MB safety limit (${bytes.size} bytes).")
                    }
                    return@withContext bytes
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("No reachable Cloak Desktop endpoint.")
    }

    private suspend fun executeWithFailover(
        lanEndpoint: String,
        tailscaleEndpoint: String?,
        path: String,
        method: String,
        bearerToken: String?,
        bodyJson: String? = null,
        requireHmacSignature: Boolean,
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val candidates = buildCandidates(lanEndpoint, tailscaleEndpoint)
        if (candidates.isEmpty()) {
            throw IOException("No valid LAN or Tailscale endpoint configured for Cloak Desktop.")
        }
        var lastError: Exception? = null
        for ((base, isTailscale) in candidates) {
            try {
                val httpClient = if (isTailscale) tailscaleClient else lanClient
                val requestBuilder = Request.Builder()
                    .url("${base.trimEnd('/')}$path")
                    .header("Accept", "application/json")
                    .header("X-Regents-Client", "android/3.0.0")
                if (!bearerToken.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $bearerToken")
                }
                val body = bodyJson?.toRequestBody(jsonMediaType)
                when (method.uppercase(Locale.US)) {
                    "GET" -> requestBuilder.get()
                    "DELETE" -> if (body != null) requestBuilder.delete(body) else requestBuilder.delete()
                    "POST" -> requestBuilder.post(body ?: "{}".toRequestBody(jsonMediaType))
                    else -> throw IllegalArgumentException("Unsupported method $method")
                }

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    val rawBytes = response.body.bytes()
                    val rawText = rawBytes.toString(Charsets.UTF_8)
                    if (!response.isSuccessful) {
                        throw RegentsApiException(response.code, "Cloak companion error", rawText.take(512))
                    }
                    if (requireHmacSignature) {
                        val token = bearerToken
                            ?: throw CloakSignatureException("Missing bearer token for HMAC verification.")
                        val header = response.header("X-Cloak-Signature")
                            ?: throw CloakSignatureException("Missing required X-Cloak-Signature header.")
                        if (!verifyHmacSignature(token, rawBytes, header)) {
                            throw CloakSignatureException("Invalid X-Cloak-Signature HMAC on $path.")
                        }
                    }
                    return@withContext rawText to (if (isTailscale) "tailscale" else "lan")
                }
            } catch (sig: CloakSignatureException) {
                // Never failover past an active signature tampering / mismatch failure.
                throw sig
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Cloak Desktop is unreachable.")
    }

    private fun buildCandidates(lanEndpoint: String, tailscaleEndpoint: String?): List<Pair<String, Boolean>> {
        val list = mutableListOf<Pair<String, Boolean>>()
        val trimmedLan = lanEndpoint.trim()
        if (trimmedLan.isNotEmpty() && LanHostValidator.isAllowedCloakEndpoint(trimmedLan)) {
            list += trimmedLan to LanHostValidator.isTailscaleHttpsUrl(trimmedLan)
        }
        val trimmedTs = tailscaleEndpoint?.trim().orEmpty()
        if (trimmedTs.isNotEmpty() &&
            trimmedTs != trimmedLan &&
            LanHostValidator.isTailscaleHttpsUrl(trimmedTs)
        ) {
            list += trimmedTs to true
        }
        return list
    }

    companion object {
        const val MAX_SCREENSHOT_BYTES: Int = 1_551_892 // 1.48 MiB
        private const val SIG_KEY_DOMAIN = "cloak-companion-sig-v1:"
        private const val SIG_HEADER_PREFIX = "hmac-sha256="

        /**
         * Derives the 32-byte HMAC signing key:
         * `SHA256("cloak-companion-sig-v1:" + hex(SHA256(bearerToken)))`
         */
        fun deriveSignatureKey(bearerToken: String): ByteArray {
            val tokenShaHex = sha256Hex(bearerToken.toByteArray(Charsets.UTF_8))
            val material = (SIG_KEY_DOMAIN + tokenShaHex).toByteArray(Charsets.UTF_8)
            return MessageDigest.getInstance("SHA-256").digest(material)
        }

        fun computeSignatureHeader(bearerToken: String, bodyBytes: ByteArray): String {
            val key = deriveSignatureKey(bearerToken)
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            val digest = mac.doFinal(bodyBytes)
            val hex = digest.joinToString("") { "%02x".format(Locale.US, it) }
            return "$SIG_HEADER_PREFIX$hex"
        }

        fun verifyHmacSignature(bearerToken: String, bodyBytes: ByteArray, signatureHeader: String): Boolean {
            val normalized = signatureHeader.trim().lowercase(Locale.US)
            if (!normalized.startsWith(SIG_HEADER_PREFIX)) return false
            val providedHex = normalized.removePrefix(SIG_HEADER_PREFIX)
            if (providedHex.length != 64 || !providedHex.all { it in '0'..'9' || it in 'a'..'f' }) {
                return false
            }
            val expectedHeader = computeSignatureHeader(bearerToken, bodyBytes)
            return CloakVaultGuardianBundle.constantTimeEquals(expectedHeader, normalized)
        }

        private fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(Locale.US, it) }
    }
}
