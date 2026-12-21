package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.RegentsJson
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.AztecCreateHandoffRequest
import com.regentslabs.mobile.core.model.AztecHandoffsListResponse
import com.regentslabs.mobile.core.model.AztecProofSubmissionRequest
import com.regentslabs.mobile.core.model.AztecZkTlsHandoffSession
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
import com.regentslabs.mobile.core.model.OpenFaceDiscoverResponse
import com.regentslabs.mobile.core.model.OpenFaceStageRequest
import com.regentslabs.mobile.core.model.OpenFaceStageResponse
import com.regentslabs.mobile.core.security.LanHostValidator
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import java.net.URLEncoder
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
        devicePublicKeySpkiB64: String? = null,
    ): PairResult {
        val generatedToken = generateDeviceBearerToken()
        @Serializable
        data class PairBody(
            val name: String,
            val token: String,
            val publicKey: String? = null,
        )
        val pairBody = RegentsJson.omitNulls.encodeToString(
            PairBody(
                name = mobileDeviceName,
                token = generatedToken,
                publicKey = devicePublicKeySpkiB64,
            )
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
            expectedFingerprint = fingerprint,
            extraHeaders = devicePublicKeySpkiB64?.let { mapOf("X-Cloak-Device-PubKey" to it) }.orEmpty(),
        )

        val (statusCode, rawDevice, transport) = executeWithFailoverDetailed(
            lanEndpoint = endpointUrl,
            tailscaleEndpoint = tailscaleUrl,
            path = "/v1/device",
            method = "GET",
            bearerToken = generatedToken,
            requireHmacSignature = false,
            allowAccepted202 = true,
            expectedFingerprint = fingerprint,
        )

        @Serializable
        data class DevicePayload(
            val name: String? = null,
            val platform: String? = null,
            val capabilities: JsonElement? = null,
        )
        val decodedDevice = runCatching { json.decodeFromString<DevicePayload>(rawDevice) }.getOrNull()
        val resolvedName = decodedDevice?.name?.takeIf { it.isNotBlank() } ?: fallbackDeviceName
        val resolvedPlatform = CloakDesktopPlatform.parse(decodedDevice?.platform ?: platform)?.wire ?: "unknown"
        val resolvedCapabilities = decodeCapabilitiesElement(decodedDevice?.capabilities)

        val now = System.currentTimeMillis()
        val device = CloakPairedDevice(
            deviceName = resolvedName,
            endpointUrl = endpointUrl.trimEnd('/'),
            tailscaleUrl = tailscaleUrl?.trimEnd('/'),
            bonjourServiceName = bonjourServiceName,
            platform = resolvedPlatform,
            fingerprint = fingerprint,
            confirmed = (statusCode == 200),
            capabilities = resolvedCapabilities,
            pairedAtEpochMs = now,
            lastSeenEpochMs = now,
            activeTransport = transport,
        )
        return PairResult(device = device, bearerToken = generatedToken)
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
            expectedFingerprint = device.fingerprint,
        )
        @Serializable
        data class DevicePayload(
            val name: String? = null,
            val platform: String? = null,
            val capabilities: JsonElement? = null,
        )
        val decoded = runCatching { json.decodeFromString<DevicePayload>(raw) }.getOrNull()
        val resolvedPlatform = CloakDesktopPlatform.parse(decoded?.platform)?.wire ?: device.platform
        val resolvedCapabilities = decodeCapabilitiesElement(decoded?.capabilities).ifEmpty { device.capabilities }
        return device.copy(
            deviceName = decoded?.name?.takeIf { it.isNotBlank() } ?: device.deviceName,
            platform = resolvedPlatform,
            confirmed = (statusCode == 200),
            capabilities = resolvedCapabilities,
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

    data class CloakLockdownDeliveryResult(
        val deliveryState: com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState,
        val status: CloakRemoteControlStatus? = null,
        val note: String,
    )

    suspend fun lockDesktopToLocalOnly(device: CloakPairedDevice, bearerToken: String): CloakRemoteControlStatus =
        executeControlRequest(
            device = device,
            bearerToken = bearerToken,
            path = "/v1/control/security-profile",
            method = "POST",
            bodyJson = json.encodeToString(CloakControlSecurityProfileRequest(securityProfile = "localOnly")),
        )

    /**
     * Explicit delivery-tracked lockdown call: never claims immediate execution when the desktop
     * is asleep or unreachable over LAN/Tailscale, or if desktop did not confirm `localOnly`.
     */
    suspend fun lockDesktopToLocalOnlyTracked(
        device: CloakPairedDevice,
        bearerToken: String,
    ): CloakLockdownDeliveryResult = try {
        val st = lockDesktopToLocalOnly(device, bearerToken)
        if (st.securityProfile.equals("localOnly", ignoreCase = true)) {
            CloakLockdownDeliveryResult(
                deliveryState = com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState.EXECUTED,
                status = st,
                note = "Locked to Local Only — ${device.deviceName} stopped companion sync.",
            )
        } else {
            CloakLockdownDeliveryResult(
                deliveryState = com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState.ACKNOWLEDGED,
                status = st,
                note = "Emergency lock not confirmed (desktop profile: ${st.securityProfile}).",
            )
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (err: Exception) {
        CloakLockdownDeliveryResult(
            deliveryState = com.regentslabs.mobile.core.model.CloakRemoteCommandDeliveryState.UNREACHABLE_PENDING_CONNECTIVITY,
            status = null,
            note = "Lockdown not confirmed — desktop is unreachable or asleep (${err.message ?: "no response"}). Immediate execution cannot be guaranteed until connectivity returns.",
        )
    }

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
            expectedFingerprint = device.fingerprint,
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
            verifyHmacIfPresent = true,
            expectedFingerprint = device.fingerprint,
        )
        val list = runCatching { json.decodeFromString<CloakPendingApprovalsResponse>(raw).approvals }
            .getOrElse { json.decodeFromString<List<CloakPendingApproval>>(raw) }
        return list.filter { it.status.equals("pending", ignoreCase = true) && !it.isExpired() }
    }

    /** Direct authenticated pull of a single bound proposal triggered by a minimal-info FCM wakeup. */
    suspend fun fetchApproval(
        device: CloakPairedDevice,
        bearerToken: String,
        approvalId: String,
    ): CloakPendingApproval {
        val validApprovalId = validateUuidPathParam(approvalId, "approvalId")
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/approvals/$validApprovalId",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = true,
            expectedFingerprint = device.fingerprint,
        )
        return json.decodeFromString(raw)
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
            bodyJson = RegentsJson.omitNulls.encodeToString(decision),
            requireHmacSignature = false,
            verifyHmacIfPresent = true,
            expectedFingerprint = device.fingerprint,
        )
        // Never fabricate approval success if the desktop returned an unparseable or rejected reply.
        val parsed = runCatching { json.decodeFromString<CloakRemoteApprovalDecisionResponse>(raw) }
            .getOrElse { err ->
                throw IOException("Cloak Desktop returned an unreadable approval reply: ${err.message}", err)
            }
        val expectedStatus = decision.decision.trim().lowercase(Locale.US)
        val actualStatus = parsed.status.trim().lowercase(Locale.US)
        if (actualStatus != expectedStatus && actualStatus != "ok" && actualStatus != "accepted") {
            throw IOException(
                parsed.message?.takeIf { it.isNotBlank() }
                    ?: "Cloak Desktop did not accept '$expectedStatus' (status: '${parsed.status}')."
            )
        }
        return parsed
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
            expectedFingerprint = device.fingerprint,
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

    /**
     * Phase 2C: Desktop-proxied OpenFace discovery (`GET /v1/models/discover?source=openface&...`).
     * Fail-closed when Android is in `LOCAL_ONLY` mode; requires HMAC-SHA256 verification and
     * redaction validation on every returned model and provenance entry.
     */
    suspend fun discoverOpenFaceModels(
        device: CloakPairedDevice,
        bearerToken: String,
        query: String = "",
        verifiedOnly: Boolean = true,
        limit: Int = 25,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): OpenFaceDiscoverResponse {
        if (RegentsHttpFactory.getGlobalConnectionsPolicy() == AllowedConnectionsPolicy.LOCAL_ONLY) {
            throw RegentsApiException(
                statusCode = 403,
                message = OPENFACE_LOCAL_ONLY_BLOCKED_MESSAGE,
                errorCode = "local_only_blocked",
            )
        }
        val clampedLimit = limit.coerceIn(1, 40)
        val trimmedQuery = query.trim().take(120)
        val path = buildString {
            append("/v1/models/discover?source=openface&verified_only=")
            append(if (verifiedOnly) "true" else "false")
            append("&limit=")
            append(clampedLimit)
            if (trimmedQuery.isNotEmpty()) {
                append("&q=")
                append(URLEncoder.encode(trimmedQuery, Charsets.UTF_8.name()))
            }
        }
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = path,
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = true,
            readTimeoutMsOverride = 20_000L,
            allowTailscale = allowTailscale,
            expectedFingerprint = device.fingerprint,
        )
        val response = json.decodeFromString<OpenFaceDiscoverResponse>(raw)
        val violations = response.redactionViolations()
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in OpenFace discovery response: ${violations.first()}")
        }
        return response
    }

    /**
     * Phase 2C: Review-first staging on paired Cloak Desktop (`POST /v1/models/openface/stage`).
     * Never initiates a direct phone download; stages a review card on the paired desktop only.
     * Fail-closed when Android is in `LOCAL_ONLY` mode.
     */
    suspend fun stageOpenFaceModel(
        device: CloakPairedDevice,
        bearerToken: String,
        request: OpenFaceStageRequest,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): OpenFaceStageResponse {
        if (RegentsHttpFactory.getGlobalConnectionsPolicy() == AllowedConnectionsPolicy.LOCAL_ONLY) {
            throw RegentsApiException(
                statusCode = 403,
                message = OPENFACE_STAGE_LOCAL_ONLY_BLOCKED_MESSAGE,
                errorCode = "local_only_blocked",
            )
        }
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/models/openface/stage",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = RegentsJson.omitNulls.encodeToString(request),
            requireHmacSignature = true,
            readTimeoutMsOverride = 20_000L,
            allowTailscale = allowTailscale,
            expectedFingerprint = device.fingerprint,
        )
        val response = json.decodeFromString<OpenFaceStageResponse>(raw)
        val violations = response.redactionViolations()
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in OpenFace stage response: ${violations.first()}")
        }
        return response
    }

    // --- Priority #7: Aztec / zk.money + Revolut zkTLS Handoff Endpoints (HMAC-SHA256 Verified) ---

    suspend fun listAztecHandoffs(
        device: CloakPairedDevice,
        bearerToken: String,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): AztecHandoffsListResponse {
        ensureAztecRemoteAllowed()
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/wallets/aztec/handoffs",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = true,
            readTimeoutMsOverride = 20_000L,
            allowTailscale = allowTailscale,
            expectedFingerprint = device.fingerprint,
        )
        val parsed = runCatching { json.decodeFromString<AztecHandoffsListResponse>(raw) }
            .getOrElse { AztecHandoffsListResponse(handoffs = json.decodeFromString<List<AztecZkTlsHandoffSession>>(raw)) }
            .let { resp -> resp.copy(handoffs = resp.handoffs.map { it.copy(isLocalSimulation = false) }) }
        val violations = parsed.redactionViolations()
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in Aztec handoffs list: ${violations.first()}")
        }
        return parsed
    }

    suspend fun createAztecHandoff(
        device: CloakPairedDevice,
        bearerToken: String,
        request: AztecCreateHandoffRequest,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): AztecZkTlsHandoffSession {
        ensureAztecRemoteAllowed()
        val reqViolations = request.redactionViolations()
        if (reqViolations.isNotEmpty()) {
            throw IllegalArgumentException(reqViolations.first())
        }
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/wallets/aztec/handoffs",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = RegentsJson.omitNulls.encodeToString(request),
            requireHmacSignature = true,
            readTimeoutMsOverride = 20_000L,
            allowTailscale = allowTailscale,
            expectedFingerprint = device.fingerprint,
        )
        val session = json.decodeFromString<AztecZkTlsHandoffSession>(raw).copy(isLocalSimulation = false)
        val violations = session.redactionViolations()
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in Aztec handoff response: ${violations.first()}")
        }
        return session
    }

    suspend fun getAztecHandoff(
        device: CloakPairedDevice,
        bearerToken: String,
        sessionId: String,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): AztecZkTlsHandoffSession {
        ensureAztecRemoteAllowed()
        val validSessionId = validateSessionIdPathParam(sessionId)
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/wallets/aztec/handoffs/$validSessionId",
            method = "GET",
            bearerToken = bearerToken,
            requireHmacSignature = true,
            readTimeoutMsOverride = 20_000L,
            allowTailscale = allowTailscale,
            expectedFingerprint = device.fingerprint,
        )
        val session = json.decodeFromString<AztecZkTlsHandoffSession>(raw).copy(isLocalSimulation = false)
        val violations = session.redactionViolations()
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in Aztec handoff detail: ${violations.first()}")
        }
        return session
    }

    suspend fun submitAztecHandoffProof(
        device: CloakPairedDevice,
        bearerToken: String,
        sessionId: String,
        request: AztecProofSubmissionRequest,
        allowTailscale: Boolean = defaultAllowTailscale(),
    ): AztecZkTlsHandoffSession {
        ensureAztecRemoteAllowed()
        val validSessionId = validateSessionIdPathParam(sessionId)
        val reqViolations = request.redactionViolations()
        if (reqViolations.isNotEmpty()) {
            throw CloakSignatureException("Blocked outbound Aztec zkTLS proof: ${reqViolations.first()}")
        }
        val (raw, _) = executeWithFailover(
            lanEndpoint = device.endpointUrl,
            tailscaleEndpoint = device.tailscaleUrl,
            path = "/v1/wallets/aztec/handoffs/$validSessionId/proof",
            method = "POST",
            bearerToken = bearerToken,
            bodyJson = RegentsJson.omitNulls.encodeToString(request),
            requireHmacSignature = true,
            readTimeoutMsOverride = 25_000L,
            allowTailscale = allowTailscale,
            expectedFingerprint = device.fingerprint,
        )
        val session = json.decodeFromString<AztecZkTlsHandoffSession>(raw).copy(isLocalSimulation = false)
        val violations = session.redactionViolations()
        if (violations.isNotEmpty()) {
            throw CloakSignatureException("Blocked sensitive data in Aztec proof response: ${violations.first()}")
        }
        return session
    }

    private fun ensureAztecRemoteAllowed() {
        if (RegentsHttpFactory.getGlobalConnectionsPolicy() == AllowedConnectionsPolicy.LOCAL_ONLY) {
            throw RegentsApiException(
                statusCode = 403,
                message = AZTEC_LOCAL_ONLY_BLOCKED_MESSAGE,
                errorCode = "local_only_blocked",
            )
        }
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
                    val pinnedFp = device.fingerprint?.trim()?.takeIf { it.isNotEmpty() }
                    val serverFp = response.header("X-Cloak-Device-Fingerprint")?.trim()?.takeIf { it.isNotEmpty() }
                    if (pinnedFp != null && serverFp != null &&
                        !CloakVaultGuardianBundle.constantTimeEquals(pinnedFp.lowercase(Locale.US), serverFp.lowercase(Locale.US))
                    ) {
                        throw CloakSignatureException("Cloak Desktop fingerprint mismatch on /v1/chat/stream.")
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
            } catch (api: RegentsApiException) {
                if (api.statusCode in TERMINAL_DESKTOP_HTTP_CODES) {
                    throw api
                }
                lastError = api
            } catch (e: Exception) {
                if (lastError !is RegentsApiException) {
                    lastError = e
                }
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
        verifyHmacIfPresent: Boolean = false,
        allowAccepted202: Boolean = false,
        readTimeoutMsOverride: Long? = null,
        allowTailscale: Boolean = defaultAllowTailscale(),
        expectedFingerprint: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Pair<String, String> {
        val (_, raw, transport) = executeWithFailoverDetailed(
            lanEndpoint,
            tailscaleEndpoint,
            path,
            method,
            bearerToken,
            bodyJson,
            requireHmacSignature,
            verifyHmacIfPresent,
            allowAccepted202,
            readTimeoutMsOverride,
            allowTailscale,
            expectedFingerprint,
            extraHeaders,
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
        verifyHmacIfPresent: Boolean = false,
        allowAccepted202: Boolean = false,
        readTimeoutMsOverride: Long? = null,
        allowTailscale: Boolean = defaultAllowTailscale(),
        expectedFingerprint: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Triple<Int, String, String> = withContext(Dispatchers.IO) {
        val candidates = buildCandidates(lanEndpoint, tailscaleEndpoint, allowTailscale)
        if (candidates.isEmpty()) {
            throw IOException("No valid LAN or Tailscale endpoint configured for Cloak Desktop.")
        }
        var lastError: Exception? = null
        for ((base, isTailscale) in candidates) {
            try {
                // DNS-rebinding guard for `.local` / hostname LAN targets before sending any bearer token.
                if (!isTailscale) {
                    val host = runCatching { java.net.URI(base).host }.getOrNull().orEmpty()
                    if (host.endsWith(".local", ignoreCase = true)) {
                        val resolved = java.net.InetAddress.getAllByName(host)
                        if (resolved.isEmpty() || resolved.any { !LanHostValidator.isResolvedPrivateLanAddress(it) }) {
                            throw CloakSignatureException("Blocked LAN host '$host': resolved outside private network.")
                        }
                    }
                }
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
                extraHeaders.forEach { (k, v) -> requestBuilder.header(k, v) }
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
                    val pinnedFp = expectedFingerprint?.trim()?.takeIf { it.isNotEmpty() }
                    val serverFp = response.header("X-Cloak-Device-Fingerprint")?.trim()?.takeIf { it.isNotEmpty() }
                    if (pinnedFp != null && serverFp != null &&
                        !CloakVaultGuardianBundle.constantTimeEquals(pinnedFp.lowercase(Locale.US), serverFp.lowercase(Locale.US))
                    ) {
                        throw CloakSignatureException("Cloak Desktop fingerprint mismatch on $path.")
                    }
                    val signatureHeader = response.header("X-Cloak-Signature")
                    if (requireHmacSignature) {
                        val token = bearerToken
                            ?: throw CloakSignatureException("Missing bearer token for HMAC verification.")
                        val header = signatureHeader
                            ?: throw CloakSignatureException("Missing required X-Cloak-Signature header.")
                        if (!verifyHmacSignature(token, rawBytes, header)) {
                            throw CloakSignatureException("Invalid X-Cloak-Signature HMAC on $path.")
                        }
                    } else if (verifyHmacIfPresent && signatureHeader != null) {
                        val token = bearerToken
                            ?: throw CloakSignatureException("Missing bearer token for HMAC verification.")
                        if (!verifyHmacSignature(token, rawBytes, signatureHeader)) {
                            throw CloakSignatureException("Invalid X-Cloak-Signature HMAC on $path.")
                        }
                    }
                    return@withContext Triple(response.code, rawText, if (isTailscale) "tailscale" else "lan")
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (sig: CloakSignatureException) {
                throw sig
            } catch (api: RegentsApiException) {
                // Deterministic desktop policy/client status codes (e.g. 403 emergency_local_lock_active,
                // 404 unsupported endpoint, 409 listing_changed_rebrowse) must never be retried against
                // a secondary Tailscale URL or overwritten by a network timeout/UnknownHostException.
                if (api.statusCode in TERMINAL_DESKTOP_HTTP_CODES) {
                    throw api
                }
                lastError = api
            } catch (e: Exception) {
                if (lastError !is RegentsApiException) {
                    lastError = e
                }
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
        private val SESSION_ID_REGEX = Regex("^[A-Za-z0-9._-]{6,128}$")

        fun validateUuidPathParam(raw: String, paramName: String): String {
            val trimmed = raw.trim()
            if (!UUID_REGEX.matches(trimmed)) {
                throw IllegalArgumentException("Invalid UUID for Cloak path parameter '$paramName'.")
            }
            return trimmed
        }

        fun validateSessionIdPathParam(raw: String): String {
            val trimmed = raw.trim()
            if (!SESSION_ID_REGEX.matches(trimmed) || trimmed.contains("..")) {
                throw IllegalArgumentException("Invalid Aztec handoff sessionId.")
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

        private val TERMINAL_DESKTOP_HTTP_CODES = setOf(400, 401, 403, 404, 409, 422)

        const val POLICY_EPOCH_DRIFT_MESSAGE =
            "Desktop security settings changed — refresh to review the latest request"
        const val OPENFACE_LOCAL_ONLY_BLOCKED_MESSAGE =
            "OpenFace discovery is blocked while Android is in Local-Only mode."
        const val OPENFACE_STAGE_LOCAL_ONLY_BLOCKED_MESSAGE =
            "Staging OpenFace models is blocked while Android is in Local-Only mode."
        const val AZTEC_LOCAL_ONLY_BLOCKED_MESSAGE =
            "Aztec / zk.money Revolut handoffs are blocked while Android is in Local-Only mode."

        internal fun decodeCapabilitiesElement(element: JsonElement?): List<String> = when (element) {
            is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .distinct()
            is JsonPrimitive -> element.contentOrNull.orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            else -> emptyList()
        }

        fun isPolicyEpochDrift(error: Throwable): Boolean {
            val api = error as? RegentsApiException ?: return false
            if (api.statusCode != 409) return false
            return api.errorCode.equals("policy_epoch_drift", ignoreCase = true) ||
                api.body?.contains("policy_epoch_drift", ignoreCase = true) == true
        }

        fun isListingChangedRebrowse(error: Throwable): Boolean {
            val api = error as? RegentsApiException ?: return false
            if (api.statusCode != 409) return false
            return api.errorCode.equals("listing_changed_rebrowse", ignoreCase = true) ||
                api.body?.contains("listing_changed_rebrowse", ignoreCase = true) == true
        }

        fun isEmergencyLocalLockActive(error: Throwable): Boolean {
            val api = error as? RegentsApiException ?: return false
            if (api.statusCode != 403) return false
            return api.errorCode.equals("emergency_local_lock_active", ignoreCase = true) ||
                api.errorCode.equals("blocked_local_lock", ignoreCase = true) ||
                api.body?.contains("local_lock", ignoreCase = true) == true ||
                api.body?.contains("localOnly", ignoreCase = true) == true
        }

        fun isInvitationUnavailable(error: Throwable): Boolean {
            val api = error as? RegentsApiException ?: return false
            return api.statusCode == 401 &&
                api.body?.contains("invitation unavailable", ignoreCase = true) == true
        }

        fun isDeviceNotPaired(error: Throwable): Boolean {
            val api = error as? RegentsApiException ?: return false
            return api.statusCode == 401 &&
                api.body?.contains("device not paired", ignoreCase = true) == true
        }

        fun isConnectivityFailure(error: Throwable): Boolean =
            error is IOException && error !is RegentsApiException && error !is CloakSignatureException

        fun formatPairingError(error: Throwable, deviceName: String = "Cloak Desktop"): String = when {
            isInvitationUnavailable(error) ->
                "Pairing QR expired or already used — open $deviceName to generate a fresh QR code and scan again."
            isDeviceNotPaired(error) ->
                "Pairing was declined or this device is no longer paired on $deviceName. Scan a new QR code to pair again."
            error is RegentsApiException && error.statusCode == 409 ->
                "This device is already paired with $deviceName."
            else -> "Cloak pairing failed: ${error.message ?: "could not reach $deviceName"}"
        }
    }
}
