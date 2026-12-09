package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.CloakChatTurnRequest
import com.regentslabs.mobile.core.model.CloakChatTurnResponse
import com.regentslabs.mobile.core.model.CloakControlAppsRequest
import com.regentslabs.mobile.core.model.CloakControlEarnRequest
import com.regentslabs.mobile.core.model.CloakControlSecurityProfileRequest
import com.regentslabs.mobile.core.model.CloakDesktopPlatform
import com.regentslabs.mobile.core.model.CloakMeshModel
import com.regentslabs.mobile.core.model.CloakMeshModelsResponse
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakPendingApproval
import com.regentslabs.mobile.core.model.CloakPendingApprovalsResponse
import com.regentslabs.mobile.core.model.CloakProbeResult
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionRequest
import com.regentslabs.mobile.core.model.CloakRemoteApprovalDecisionResponse
import com.regentslabs.mobile.core.model.CloakRemoteControlStatus
import com.regentslabs.mobile.core.model.CloakScreenshotFolder
import com.regentslabs.mobile.core.model.CloakScreenshotFoldersResponse
import com.regentslabs.mobile.core.model.CloakScreenshotSearchSession
import com.regentslabs.mobile.core.model.CloakStreamEvent
import com.regentslabs.mobile.core.model.CloakTranscript
import com.regentslabs.mobile.core.model.CloakVaultGuardianBundle
import com.regentslabs.mobile.core.model.CloakWalletsSummaryResponse
import com.regentslabs.mobile.core.qr.LanHostValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class CloakSignatureException(message: String) : IOException(message)

/**
 * Byte-for-byte wire-compatible Cloak Desktop Companion v2 client matching `CloakCompanionTransport.swift`:
 * - Mobile generates 256-bit base64url bearer token locally, probes `GET /v1/device`, on 401 calls
 *   `POST /v1/pair` with `Authorization: Bearer <invite>` and `{ "name", "token" }`, then confirms via `GET /v1/device`.
 * - LAN-first (3.5s timeout) with automatic HTTPS Tailscale (`*.ts.net`, 8s timeout) failover; redirects disabled.
 * - Constant-time HMAC-SHA256 `X-Cloak-Signature: hmac-sha256=<64-hex>` verification using key
 *   `SHA256("cloak-companion-sig-v1:" + hex(SHA256(bearerToken)))` on `/v1/wallets/summary` and `/v1/vault/guardian-bundle`.
 * - Strict `CloakTranscript` validation on `/v1/transfers` and 1.48 MB cap on `/v1/screenshots/.../results/:id`.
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
    private val json: Json = RegentsJson.default
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    data class PairResult(
        val device: CloakPairedDevice,
        val bearerToken: String,
    )

    /**
     * Exact Cloak v2 pairing flow matching `CloakCompanionTransport.swift`:
     * 1. Generate 256-bit base64url bearer token on-device.
     * 2. POST `/v1/pair` authenticated with `Authorization: Bearer <invite>` and body `{ "name", "token" }`.
     * 3. GET `/v1/device` authenticated with `Authorization: Bearer <token>` (200 = confirmed, 202 = awaiting desktop confirmation).
     */
    suspend fun pairDevice(
        endpointUrl: String,
        tailscaleUrl: String?,
        inviteToken: String,
        fallbackDeviceName: String = "Cloak Desktop",
        fingerprint: String? = null,
        bonjourServiceName: String? = null,
        platform: String? = null,
        mobileDeviceName: String = "Regents Android",
        publicKey: String? = null,
    ): PairResult {
        val generatedToken = generateDeviceBearerToken()
        @Serializable
        data class PairBody(
            val name: String,
            val token: String,
            val publicKey: String? = null,
        )
        val cleanPubKey = publicKey?.trim()?.takeIf { it.isNotEmpty() }
        val pairBody = RegentsJson.omitNulls.encodeToString(
            PairBody(name = mobileDeviceName, token = generatedToken, publicKey = cleanPubKey)
        )

        executeWithFailover(
            lanEndpoint = endpointUrl,
            tailscaleEndpoint = tailscaleUrl,
            path = "/v1/pair",
            method = "POST",
            bearerToken = inviteToken,
            bodyJson = pairBody,
            requireHmacSignature = false,
            allowAccepted202 = true,
        )

        val (statusCode, rawDevice, transport) = executeWithFailoverDetailed(
            lanEndpoint = endpointUrl,
            tailscaleEndpoint = tailscaleUrl,
            path = "/v1/device",
            method = "GET",
            bearerToken = generatedToken,
            requireHmacSignature = false,
            allowAccepted202 = true,
        )

        @Serializable
        data class DevicePayload(val name: String? = null, val platform: String? = null)
        val decodedDevice = runCatching { json.decodeFromString<DevicePayload>(rawDevice) }.getOrNull()
        val resolvedName = decodedDevice?.name?.takeIf { it.isNotBlank() } ?: fallbackDeviceName
        val resolvedPlatform = CloakDesktopPlatform.parse(decodedDevice?.platform ?: platform)?.wire ?: "unknown"

        val now = System.currentTimeMillis()
        val device = CloakPairedDevice(
            deviceName = resolvedName,
            endpointUrl = endpointUrl.trimEnd('/'),
            tailscaleUrl = tailscaleUrl?.trimEnd('/'),
            bonjourServiceName = bonjourServiceName,
            platform = resolvedPlatform,
            fingerprint = fingerprint,
            confirmed = (statusCode == 200),
            pairedAtEpochMs = now,
            lastSeenEpochMs = now,
            activeTransport = transport,
        )
        return PairResult(device = device, bearerToken = generatedToken)
    }

    /**
     * Cryptographically verifies a candidate LAN or Tailscale endpoint discovered via NSD/mDNS
     * before adopting a roamed IP/origin into a paired Cloak Desktop record:
     * - Sends `GET <origin>/v1/probe?nonce=<32-hex>` with `X-Cloak-Challenge` and `X-Cloak-Key-Id`
     *   (16-char SHA-256 hex prefix of the bearer token) and **NO `Authorization` header**, so the
     *   bearer token is never leaked to spoofed mDNS responders.
     * - Verifies HTTP 200..299 (redirects disabled), valid `X-Cloak-Signature` HMAC-SHA256,
     *   matching challenge `nonce`, and matching `fingerprint` (case-insensitive).
     */
    suspend fun probeCandidateEndpoint(
        origin: String,
        expectedFingerprint: String,
        bearerToken: String,
        isTailscale: Boolean = false,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): CloakProbeResult? = withContext(Dispatchers.IO) {
        val cleanOrigin = origin.trim().trimEnd('/')
        val cleanExpectedFp = expectedFingerprint.trim().lowercase(Locale.US)
        if (cleanOrigin.isEmpty() || cleanExpectedFp.isEmpty() || bearerToken.isBlank()) {
            return@withContext null
        }
        val endpointAllowed = if (isTailscale) {
            allowTailscale && LanHostValidator.isTailscaleHttpsUrl(cleanOrigin)
        } else {
            LanHostValidator.isAllowedCloakEndpoint(cleanOrigin) &&
                (!LanHostValidator.isTailscaleHttpsUrl(cleanOrigin) || allowTailscale)
        }
        if (!endpointAllowed) return@withContext null

        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = nonceBytes.joinToString("") { "%02x".format(Locale.US, it) }
        val keyId = sha256Hex(bearerToken.toByteArray(Charsets.UTF_8)).take(16)

        val request = Request.Builder()
            .url("$cleanOrigin/v1/probe?nonce=$nonce")
            .get()
            .header("Accept", "application/json")
            .header("X-Regents-Client", "android/3.0.0")
            .header("X-Cloak-Challenge", nonce)
            .header("X-Cloak-Key-Id", keyId)
            .build()

        val httpClient = if (isTailscale) tailscaleClient else lanClient
        runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (response.code !in 200..299) return@withContext null
                val rawBytes = readBoundedBytes(
                    body = response.body,
                    maxBytes = MAX_JSON_RESPONSE_BYTES,
                    label = "Cloak probe response",
                )
                val sigHeader = response.header("X-Cloak-Signature") ?: return@withContext null
                if (!verifyHmacSignature(bearerToken, rawBytes, sigHeader)) {
                    return@withContext null
                }
                val parsed = json.decodeFromString<CloakProbeResult>(rawBytes.toString(Charsets.UTF_8))
                if (!CloakVaultGuardianBundle.constantTimeEquals(parsed.nonce.trim(), nonce)) {
                    return@withContext null
                }
                val actualFp = parsed.fingerprint.trim().lowercase(Locale.US)
                if (!CloakVaultGuardianBundle.constantTimeEquals(actualFp, cleanExpectedFp)) {
                    return@withContext null
                }
                parsed
            }
        }.getOrNull()
    }

    suspend fun confirmDeviceStatus(device: CloakPairedDevice, bearerToken: String): CloakPairedDevice {
        val (statusCode, raw, transport) = executeWithFailoverDetailed(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/device",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = false,
            allowAccepted202 = true,
        )
        @Serializable
        data class DevicePayload(val name: String? = null, val platform: String? = null)
        val decoded = runCatching { json.decodeFromString<DevicePayload>(raw) }.getOrNull()
        val resolvedPlatform = CloakDesktopPlatform.parse(decoded?.platform)?.wire ?: device.platform
        return device.copy(
            deviceName = decoded?.name?.takeIf { it.isNotBlank() } ?: device.deviceName,
            platform = resolvedPlatform,
            confirmed = (statusCode == 200),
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
        val summary = json.decodeFromString<CloakWalletsSummaryResponse>(raw).copy(
            signatureVerified = true,
            fetchedAtEpochMs = System.currentTimeMillis(),
        )
        val violations = summary.redactionViolations()
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in Cloak wallets summary: ${violations.first()}")
        }
        return summary
    }

    // --- Cloak Companion v3: Remote Desktop Controls & Idle Earn (HMAC-SHA256 Verified) ---

    suspend fun getControlStatus(device: CloakPairedDevice, bearerToken: String): CloakRemoteControlStatus =
        executeControlRequest(device, bearerToken, path = "/v1/control/status", method = "GET", bodyJson = null)

    suspend fun setAppsPaused(device: CloakPairedDevice, bearerToken: String, paused: Boolean): CloakRemoteControlStatus =
        executeControlRequest(
            device = device,
            bearerToken = bearerToken,
            path = "/v1/control/apps",
            method = "POST",
            bodyJson = json.encodeToString(CloakControlAppsRequest(paused = paused)),
        )

    suspend fun setEarnServing(
        device: CloakPairedDevice,
        bearerToken: String,
        provider: String,
        start: Boolean,
    ): CloakRemoteControlStatus = executeControlRequest(
        device = device,
        bearerToken = bearerToken,
        path = "/v1/control/earn",
        method = "POST",
        bodyJson = json.encodeToString(CloakControlEarnRequest(provider = provider, action = if (start) "start" else "stop")),
    )

    suspend fun lockDesktopToLocalOnly(device: CloakPairedDevice, bearerToken: String): CloakRemoteControlStatus =
        executeControlRequest(
            device = device,
            bearerToken = bearerToken,
            path = "/v1/control/security-profile",
            method = "POST",
            bodyJson = json.encodeToString(CloakControlSecurityProfileRequest(securityProfile = "localOnly")),
        )

    private suspend fun executeControlRequest(
        device: CloakPairedDevice,
        bearerToken: String,
        path: String,
        method: String,
        bodyJson: String?,
    ): CloakRemoteControlStatus {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = path,
            method = method,
            bearerToken = bearerToken,
            bodyJson = bodyJson,
            requireHmacSignature = true,
        )
        val status = json.decodeFromString<CloakRemoteControlStatus>(raw)
        val violations = status.redactionViolations()
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in Cloak control status: ${violations.first()}")
        }
        return status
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
        val list = runCatching { json.decodeFromString<CloakPendingApprovalsResponse>(raw).approvals }
            .getOrElse { json.decodeFromString<List<CloakPendingApproval>>(raw) }
        return list.filter { it.status.equals("pending", ignoreCase = true) && !it.isExpired() }
    }

    suspend fun submitApprovalDecision(
        device: CloakPairedDevice,
        bearerToken: String,
        approvalId: String,
        decision: CloakRemoteApprovalDecisionRequest,
    ): CloakRemoteApprovalDecisionResponse {
        val validApprovalId = validateUuidPathParam(approvalId, "approvalId")
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/approvals/$validApprovalId/decision",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = json.encodeToString(decision),
            requireHmacSignature = false,
        )
        return runCatching { json.decodeFromString<CloakRemoteApprovalDecisionResponse>(raw) }
            .getOrElse {
                CloakRemoteApprovalDecisionResponse(
                    id = validApprovalId,
                    status = decision.decision,
                    biometricVerified = decision.biometricVerified,
                )
            }
    }

    suspend fun fetchRemoteModels(
        device: CloakPairedDevice,
        bearerToken: String,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): List<CloakMeshModel> {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/models",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = true,
            allowTailscale = allowTailscale,
        )
        val parsed = runCatching { json.decodeFromString<CloakMeshModelsResponse>(raw).resolvedModels }
            .getOrElse { json.decodeFromString<List<CloakMeshModel>>(raw) }
        val violations = parsed.flatMap { it.redactionViolations() }
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in Cloak remote models list: ${violations.first()}")
        }
        return parsed.sortedWith(
            compareByDescending<CloakMeshModel> { it.pinned }
                .thenByDescending { it.loaded }
                .thenBy { it.name.lowercase(Locale.US) }
        )
    }

    suspend fun sendChatTurn(
        device: CloakPairedDevice,
        bearerToken: String,
        request: CloakChatTurnRequest,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): CloakChatTurnResponse {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/chat/turn",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = RegentsJson.omitNulls.encodeToString(request),
            requireHmacSignature = false,
            readTimeoutMsOverride = CHAT_TURN_READ_TIMEOUT_MS,
            allowTailscale = allowTailscale,
        )
        return json.decodeFromString(raw)
    }

    /**
     * Streams a live Cloak Mesh chat turn via SSE (`POST /v1/chat/stream`), parsing `meta`, `delta`,
     * `done`, and `error` events. If the paired desktop returns HTTP 404 (pre-Mesh desktop build),
     * transparently falls back to blocking `POST /v1/chat/turn`.
     */
    fun streamChatTurn(
        device: CloakPairedDevice,
        bearerToken: String,
        request: CloakChatTurnRequest,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): Flow<CloakStreamEvent> = flow {
        val candidates = buildCandidates(device.endpointUrl, device.tailscaleUrl, allowTailscale)
        if (candidates.isEmpty()) {
            throw IOException(
                if (!allowTailscale) {
                    "No local LAN Cloak Desktop endpoint configured (Tailscale disabled by LOCAL_ONLY policy)."
                } else {
                    "No valid LAN or Tailscale endpoint configured for Cloak Desktop."
                }
            )
        }
        val bodyJson = RegentsJson.omitNulls.encodeToString(request)
        var lastError: Exception? = null

        for ((base, isTailscale) in candidates) {
            currentCoroutineContext().ensureActive()
            val baseClient = if (isTailscale) tailscaleClient else lanClient
            val httpClient = baseClient.newBuilder()
                .readTimeout(CHAT_TURN_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
            val httpReq = Request.Builder()
                .url("${base.trimEnd('/')}/v1/chat/stream")
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-store")
                .header("Authorization", "Bearer $bearerToken")
                .header("X-Regents-Client", "android/3.0.0")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            val call = httpClient.newCall(httpReq)
            try {
                var needsLegacyFallback = false
                call.execute().use { response ->
                    if (response.code == 404) {
                        needsLegacyFallback = true
                        return@use
                    }
                    if (!response.isSuccessful) {
                        val errText = runCatching {
                            readBoundedBytes(response.body, 8_192, "Cloak stream error").toString(Charsets.UTF_8)
                        }.getOrDefault("")
                        throw RegentsApiException(response.code, "Cloak chat stream failed", body = errText.take(512))
                    }
                    val reader = response.body.charStream().buffered()
                    readSseStream(reader) { event ->
                        currentCoroutineContext().ensureActive()
                        emit(event)
                    }
                }
                if (needsLegacyFallback) {
                    val reply = sendChatTurn(device, bearerToken, request, allowTailscale)
                    emit(
                        CloakStreamEvent.Meta(
                            route = reply.route,
                            model = reply.model,
                            darkbloomYielded = false,
                        )
                    )
                    if (reply.answer.isNotEmpty()) {
                        emit(CloakStreamEvent.Delta(text = reply.answer))
                    }
                    emit(
                        CloakStreamEvent.Done(
                            reply = reply.answer,
                            route = reply.route,
                            model = reply.model,
                            usedFolderIDs = reply.groundedFolderNames,
                            latencyMs = reply.latencyMs,
                            signature = null,
                        )
                    )
                }
                return@flow
            } catch (ce: CancellationException) {
                call.cancel()
                throw ce
            } catch (sig: CloakSignatureException) {
                throw sig
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Cloak Desktop is unreachable.")
    }.flowOn(Dispatchers.IO)

    suspend fun fetchIncomingTranscripts(device: CloakPairedDevice, bearerToken: String): List<CloakTranscript> {
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/transfers",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = false,
        )
        val batch = json.decodeFromString<List<CloakTranscript>>(raw)
        return batch.filter { it.validate() }
    }

    suspend fun sendTranscript(device: CloakPairedDevice, bearerToken: String, transcript: CloakTranscript) {
        require(transcript.validate()) { "Transcript failed validation (empty, >512 messages, or >1 MB)." }
        executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/transfers",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = json.encodeToString(transcript),
            requireHmacSignature = false,
        )
    }

    suspend fun acknowledgeTransfer(device: CloakPairedDevice, bearerToken: String, transferId: String) {
        val validTransferId = validateUuidPathParam(transferId, "transferId")
        executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/transfers/$validTransferId",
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

    suspend fun deleteScreenshotSearch(device: CloakPairedDevice, bearerToken: String, searchId: String) {
        val validSearchId = validateUuidPathParam(searchId, "searchId")
        executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/screenshots/search/$validSearchId",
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
        val validSearchId = validateUuidPathParam(searchId, "searchId")
        val validResultId = validateUuidPathParam(resultId, "resultId")
        val candidates = buildCandidates(device.endpointUrl, device.tailscaleUrl)
        var lastError: Exception? = null
        for ((base, useTailscale) in candidates) {
            try {
                val httpClient = if (useTailscale) tailscaleClient else lanClient
                val request = Request.Builder()
                    .url("${base.trimEnd('/')}/v1/screenshots/search/$validSearchId/results/$validResultId")
                    .get()
                    .header("Authorization", "Bearer $bearerToken")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw RegentsApiException(response.code, "Screenshot fetch failed")
                    }
                    return@withContext readBoundedBytes(
                        body = response.body,
                        maxBytes = MAX_SCREENSHOT_BYTES,
                        label = "Screenshot image",
                    )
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
        allowAccepted202: Boolean = false,
        readTimeoutMsOverride: Long? = null,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): Pair<String, String> {
        val (_, raw, transport) = executeWithFailoverDetailed(
            lanEndpoint,
            tailscaleEndpoint,
            path,
            method,
            bearerToken,
            bodyJson,
            requireHmacSignature,
            allowAccepted202,
            readTimeoutMsOverride,
            allowTailscale,
        )
        return raw to transport
    }

    private suspend fun executeWithFailoverDetailed(
        lanEndpoint: String,
        tailscaleEndpoint: String?,
        path: String,
        method: String,
        bearerToken: String?,
        bodyJson: String? = null,
        requireHmacSignature: Boolean,
        allowAccepted202: Boolean = false,
        readTimeoutMsOverride: Long? = null,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): Triple<Int, String, String> = withContext(Dispatchers.IO) {
        val candidates = buildCandidates(lanEndpoint, tailscaleEndpoint, allowTailscale)
        if (candidates.isEmpty()) {
            throw IOException("No valid LAN or Tailscale endpoint configured for Cloak Desktop.")
        }
        var lastError: Exception? = null
        for ((base, isTailscale) in candidates) {
            try {
                val baseClient = if (isTailscale) tailscaleClient else lanClient
                val httpClient = if (readTimeoutMsOverride != null) {
                    baseClient.newBuilder()
                        .readTimeout(readTimeoutMsOverride, TimeUnit.MILLISECONDS)
                        .build()
                } else {
                    baseClient
                }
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
                    val rawBytes = readBoundedBytes(
                        body = response.body,
                        maxBytes = MAX_JSON_RESPONSE_BYTES,
                        label = "Cloak companion response",
                    )
                    val rawText = rawBytes.toString(Charsets.UTF_8)
                    val ok = response.isSuccessful || (allowAccepted202 && response.code == 202)
                    if (!ok) {
                        throw RegentsApiException(response.code, "Cloak companion error", body = rawText.take(512))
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
                    return@withContext Triple(response.code, rawText, if (isTailscale) "tailscale" else "lan")
                }
            } catch (sig: CloakSignatureException) {
                throw sig
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Cloak Desktop is unreachable.")
    }

    private fun defaultAllowTailscale(): Boolean =
        RegentsHttpFactory.getGlobalConnectionsPolicy() != AllowedConnectionsPolicy.LOCAL_ONLY

    private fun buildCandidates(
        lanEndpoint: String,
        tailscaleEndpoint: String?,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): List<Pair<String, Boolean>> {
        val list = mutableListOf<Pair<String, Boolean>>()
        val trimmedLan = lanEndpoint.trim()
        if (trimmedLan.isNotEmpty() && LanHostValidator.isAllowedCloakEndpoint(trimmedLan)) {
            val isTs = LanHostValidator.isTailscaleHttpsUrl(trimmedLan)
            if (!isTs || allowTailscale) {
                list += trimmedLan to isTs
            }
        }
        val trimmedTs = tailscaleEndpoint?.trim().orEmpty()
        if (allowTailscale &&
            trimmedTs.isNotEmpty() &&
            trimmedTs != trimmedLan &&
            LanHostValidator.isTailscaleHttpsUrl(trimmedTs)
        ) {
            list += trimmedTs to true
        }
        return list
    }

    companion object {
        const val MAX_SCREENSHOT_BYTES: Int = 1_551_892 // 1.48 MiB
        const val MAX_JSON_RESPONSE_BYTES: Int = 2_097_152 // 2 MiB
        const val CHAT_TURN_READ_TIMEOUT_MS: Long = 90_000L
        private const val SIG_KEY_DOMAIN = "cloak-companion-sig-v1:"
        private const val SIG_HEADER_PREFIX = "hmac-sha256="
        private val UUID_REGEX =
            Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        fun validateUuidPathParam(raw: String, paramName: String): String {
            val trimmed = raw.trim()
            if (!UUID_REGEX.matches(trimmed)) {
                throw IllegalArgumentException("Invalid UUID for Cloak path parameter '$paramName'.")
            }
            return trimmed
        }

        internal fun readBoundedBytes(body: ResponseBody, maxBytes: Int, label: String): ByteArray {
            val declaredLength = body.contentLength()
            if (declaredLength > maxBytes.toLong()) {
                throw IOException("$label exceeds $maxBytes byte safety limit ($declaredLength bytes declared).")
            }
            val initialCapacity = if (declaredLength in 1L..maxBytes.toLong()) declaredLength.toInt() else 4096
            val out = ByteArrayOutputStream(initialCapacity)
            val buffer = ByteArray(16 * 1024)
            var total = 0
            body.byteStream().use { input ->
                while (true) {
                    val remaining = maxBytes - total
                    val toRead = minOf(buffer.size, remaining + 1)
                    val read = input.read(buffer, 0, toRead)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IOException("$label exceeds $maxBytes byte safety limit.")
                    }
                    out.write(buffer, 0, read)
                }
            }
            return out.toByteArray()
        }

        fun generateDeviceBearerToken(): String {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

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

        suspend fun readSseStream(
            reader: BufferedReader,
            onEvent: suspend (CloakStreamEvent) -> Unit,
        ) {
            var currentEvent: String? = null
            val dataLines = mutableListOf<String>()

            suspend fun flushFrame() {
                if (dataLines.isEmpty()) {
                    currentEvent = null
                    return
                }
                val payload = dataLines.joinToString("\n")
                dataLines.clear()
                val evType = currentEvent
                currentEvent = null
                parseSseEventFrame(evType, payload)?.let { onEvent(it) }
            }

            while (true) {
                val rawLine = reader.readLine() ?: break
                val line = rawLine.trimEnd('\r')
                if (line.isEmpty()) {
                    flushFrame()
                    continue
                }
                if (line.startsWith(":")) continue
                when {
                    line.startsWith("event:") -> {
                        currentEvent = line.removePrefix("event:").trim().lowercase(Locale.US)
                    }
                    line.startsWith("data:") -> {
                        val rawData = line.removePrefix("data:")
                        dataLines += if (rawData.startsWith(" ")) rawData.substring(1) else rawData
                    }
                }
            }
            flushFrame()
        }

        fun parseSseEventFrame(eventType: String?, data: String): CloakStreamEvent? {
            val trimmed = data.trim()
            if (trimmed.isEmpty() || trimmed == "[DONE]") return null
            val kind = eventType?.trim()?.lowercase(Locale.US)
            return when (kind) {
                "meta" -> runCatching { RegentsJson.default.decodeFromString<CloakStreamEvent.Meta>(trimmed) }.getOrNull()
                "delta" -> runCatching { RegentsJson.default.decodeFromString<CloakStreamEvent.Delta>(trimmed) }.getOrNull()
                "done" -> runCatching { RegentsJson.default.decodeFromString<CloakStreamEvent.Done>(trimmed) }.getOrNull()
                "error" -> parseSseError(trimmed)
                else -> {
                    // Tolerate untyped SSE frames by inspecting JSON keys.
                    val obj = runCatching { RegentsJson.default.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
                        ?: return null
                    when {
                        "text" in obj -> runCatching { RegentsJson.default.decodeFromString<CloakStreamEvent.Delta>(trimmed) }.getOrNull()
                        "reply" in obj -> runCatching { RegentsJson.default.decodeFromString<CloakStreamEvent.Done>(trimmed) }.getOrNull()
                        "darkbloomYielded" in obj -> runCatching { RegentsJson.default.decodeFromString<CloakStreamEvent.Meta>(trimmed) }.getOrNull()
                        "error" in obj || "message" in obj -> parseSseError(trimmed)
                        else -> null
                    }
                }
            }
        }

        private fun parseSseError(data: String): CloakStreamEvent.Error {
            val obj = runCatching { RegentsJson.default.parseToJsonElement(data) as? JsonObject }.getOrNull()
            val message = obj?.get("message")?.jsonPrimitive?.contentOrNull
                ?: obj?.get("error")?.jsonPrimitive?.contentOrNull
                ?: data
            val code = obj?.get("code")?.jsonPrimitive?.contentOrNull
            return CloakStreamEvent.Error(message = message.ifBlank { "Cloak stream error" }, code = code)
        }
    }
}
