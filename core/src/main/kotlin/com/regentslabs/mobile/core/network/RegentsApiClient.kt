package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.RegentsJson
import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.AgentsListResponse
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BasePortfolio
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CdpSessionTokenResponse
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.EvmBalancesResponse
import com.regentslabs.mobile.core.model.HostedOnrampSessionResponse
import com.regentslabs.mobile.core.model.MobilePortfolioResponse
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.model.PairingCodeIssued
import com.regentslabs.mobile.core.model.PairingCodeStatus
import com.regentslabs.mobile.core.model.PaymentRequestListResponse
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.PaymentRequestSingleResponse
import com.regentslabs.mobile.core.model.PreparePaymentRequestResponse
import com.regentslabs.mobile.core.model.PreparedUsdcTransfer
import com.regentslabs.mobile.core.model.QrAuthApproveRequest
import com.regentslabs.mobile.core.model.QrAuthApproveResponse
import com.regentslabs.mobile.core.model.QrAuthChallengeResponse
import com.regentslabs.mobile.core.model.RampActivityResponse
import com.regentslabs.mobile.core.model.RampAmountSide
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RampMethod
import com.regentslabs.mobile.core.model.RampOptions
import com.regentslabs.mobile.core.model.RampTransaction
import com.regentslabs.mobile.core.model.RegentQrSignInChallenge
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.RegentsAccountResponse
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.SingleAgentResponse
import com.regentslabs.mobile.core.model.SpendPoliciesListResponse
import com.regentslabs.mobile.core.model.SpendPolicySingleResponse
import com.regentslabs.mobile.core.model.TechtreeUpliftDownloadedPackage
import com.regentslabs.mobile.core.model.TechtreeUpliftOrder
import com.regentslabs.mobile.core.model.TechtreeUpliftOrdersResponse
import com.regentslabs.mobile.core.model.UnifiedActivityPage
import com.regentslabs.mobile.core.model.UpdateSpendPolicyRequest
import com.regentslabs.mobile.core.model.WritingModelOrder
import com.regentslabs.mobile.core.model.WritingModelOrdersResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

class RegentsApiException(
    val statusCode: Int,
    override val message: String,
    val errorCode: String? = null,
    val body: String? = null,
) : IOException("HTTP $statusCode: $message")

/**
 * Byte-for-byte wire-compatible REST client for `regents-mobile-server` and `regents.sh` Techtree API,
 * matching `Packages/RegentsKit/Sources/RegentsCore/RegentsAPIClient.swift` and `TechtreeWritingOrderAPI.swift`.
 */
class RegentsApiClient(
    private val baseUrl: String = "https://regents-mobile-server.fly.dev",
    private val writingOrderHost: String = "regents.sh",
    private val writingOrderBaseUrl: String? = null,
    private val client: OkHttpClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = false,
        readTimeoutMs = 30_000L,
        followRedirects = false,
    ),
    private val retryPolicy: RegentsRetryPolicy = RegentsRetryPolicy.DEFAULT,
    private val networkPostureProvider: () -> NetworkPosture = { RegentsHttpFactory.getGlobalNetworkPosture() },
    private val accessTokenProvider: suspend () -> String?,
    private val idTokenProvider: suspend () -> String? = { null },
) {
    private val json: Json = RegentsJson.default

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val normalizedBase = baseUrl.trimEnd('/')
    private val techtreeBase: String
        get() = (writingOrderBaseUrl ?: "https://${writingOrderHost.trimEnd('/')}").trimEnd('/')

    // MARK: - Auth, Account & Portfolio

    suspend fun createCdpToken(): String =
        executeJson<CdpSessionTokenResponse>("POST", "$normalizedBase/auth/cdp-token", bodyJson = "{}").token

    suspend fun fetchPortfolio(wallets: List<EvmAddress>): BasePortfolio {
        val url = "$normalizedBase/mobile/portfolio".toHttpUrl().newBuilder()
            .addQueryParameter("wallets", wallets.joinToString(",") { it.value })
            .build()
            .toString()
        return executeJson<MobilePortfolioResponse>("GET", url).portfolio
    }

    suspend fun fetchBaseBalances(address: EvmAddress, network: String = BaseChain.NETWORK_ID): EvmBalancesResponse {
        val url = "$normalizedBase/balances/evm".toHttpUrl().newBuilder()
            .addQueryParameter("address", address.value)
            .addQueryParameter("network", network)
            .build()
            .toString()
        return executeJson("GET", url)
    }

    suspend fun fetchAccountSummary(walletAddress: EvmAddress? = null): RegentsAccountSummary {
        val urlBuilder = "$normalizedBase/mobile/account".toHttpUrl().newBuilder()
        if (walletAddress != null) {
            urlBuilder.addQueryParameter("walletAddress", walletAddress.value)
        }
        return executeJson<RegentsAccountResponse>(
            method = "GET",
            url = urlBuilder.build().toString(),
            includeIdToken = true,
        ).account
    }

    suspend fun registerNativePushToken(userId: String, pushToken: String) {
        @Serializable
        data class PushBody(
            val userId: String,
            val pushToken: String,
            val platform: String = "android",
            val tokenType: String = "native",
        )
        executeRaw("POST", "$normalizedBase/push-tokens", json.encodeToString(PushBody(userId, pushToken)))
    }

    // MARK: - Hosted Coinbase Onramp & Ramps (/server/api, /mobile/ramps*)

    suspend fun createHostedOnrampSession(
        partnerUserRef: String,
        destinationAddress: EvmAddress,
        redirectUrl: String = "regentsmobile://onramp-return",
        idempotencyKey: String = UUID.randomUUID().toString(),
    ): String {
        @Serializable
        data class SessionPayload(
            val purchaseCurrency: String = "USDC",
            val destinationNetwork: String = "base",
            val destinationAddress: String,
            val redirectUrl: String,
        )

        @Serializable
        data class ProxyBody(
            val operation: String = "onramp_session",
            val partnerUserRef: String,
            val idempotencyKey: String,
            val body: SessionPayload,
        )

        val payload = ProxyBody(
            partnerUserRef = partnerUserRef,
            idempotencyKey = idempotencyKey,
            body = SessionPayload(destinationAddress = destinationAddress.value, redirectUrl = redirectUrl),
        )
        val res = executeJson<HostedOnrampSessionResponse>("POST", "$normalizedBase/server/api", json.encodeToString(payload))
        return res.resolvedUrl
            ?: throw RegentsApiException(502, "Server returned missing or untrusted Coinbase checkout URL.")
    }

    suspend fun rampOptions(
        direction: RampDirection,
        country: String = "US",
        subdivision: String? = null,
    ): RampOptions {
        val urlBuilder = "$normalizedBase/mobile/ramps/options".toHttpUrl().newBuilder()
            .addQueryParameter("direction", direction.wire)
            .addQueryParameter("country", country)
        if (!subdivision.isNullOrBlank()) {
            urlBuilder.addQueryParameter("subdivision", subdivision)
        }
        return executeJson("GET", urlBuilder.build().toString())
    }

    suspend fun quoteRamp(
        id: String = UUID.randomUUID().toString().lowercase(),
        direction: RampDirection,
        method: RampMethod = RampMethod.COINBASE,
        amount: BaseUSDC,
        amountSide: RampAmountSide,
        country: String = "US",
        subdivision: String? = null,
        currency: String = "USD",
        paymentMethod: String? = null,
        walletAccessToken: String,
    ): RampTransaction {
        @Serializable
        data class Body(
            val id: String,
            val direction: RampDirection,
            val method: RampMethod,
            val amount: String,
            val amountSide: RampAmountSide,
            val country: String,
            val subdivision: String?,
            val currency: String,
            val paymentMethod: String?,
            val walletAccessToken: String,
        )
        val body = Body(
            id = id.lowercase(),
            direction = direction,
            method = method,
            amount = amount.toPlainDecimalString(),
            amountSide = amountSide,
            country = country,
            subdivision = subdivision,
            currency = currency,
            paymentMethod = paymentMethod,
            walletAccessToken = walletAccessToken,
        )
        return executeJson("POST", "$normalizedBase/mobile/ramps", json.encodeToString(body))
    }

    suspend fun listRampActivity(): List<RampTransaction> =
        executeJson<RampActivityResponse>("GET", "$normalizedBase/mobile/ramps").transactions

    suspend fun getRampTransaction(id: String): RampTransaction =
        executeJson("GET", "$normalizedBase/mobile/ramps/${encodePath(id.lowercase())}")

    suspend fun startRampCheckout(id: String): RampTransaction =
        executeJson("POST", "$normalizedBase/mobile/ramps/${encodePath(id.lowercase())}/checkout", bodyJson = "{}")

    suspend fun recordRampSubmission(
        id: String,
        userOperationHash: String,
        transactionHash: String?,
    ): RampTransaction {
        @Serializable
        data class Body(val userOperationHash: String, val transactionHash: String?)
        return executeJson(
            "POST",
            "$normalizedBase/mobile/ramps/${encodePath(id.lowercase())}/submission",
            json.encodeToString(Body(userOperationHash, transactionHash)),
        )
    }

    // MARK: - My Agents & SIWA Pairing (/mobile/agents*)

    suspend fun listAgents(): AgentsListResponse =
        executeJson("GET", "$normalizedBase/mobile/agents")

    suspend fun addAgent(name: String, kind: AgentKind, walletAddress: EvmAddress): AgentRecord {
        @Serializable
        data class Body(val name: String, val kind: String, val walletAddress: String)
        return executeJson<SingleAgentResponse>(
            "POST",
            "$normalizedBase/mobile/agents",
            json.encodeToString(Body(name, kind.wire, walletAddress.value)),
        ).agent
    }

    suspend fun createPairingCode(name: String, kind: AgentKind = AgentKind.OTHER): PairingCodeIssued {
        @Serializable
        data class Body(val name: String, val kind: String)
        return executeJson(
            "POST",
            "$normalizedBase/mobile/agents/pairing-codes",
            json.encodeToString(Body(name.ifBlank { "Regent Agent" }, kind.wire)),
        )
    }

    suspend fun pairingCodeStatus(code: String): PairingCodeStatus =
        executeJson("GET", "$normalizedBase/mobile/agents/pairing-codes/${encodePath(code)}")

    suspend fun confirmPairing(code: String): AgentRecord =
        executeJson<SingleAgentResponse>(
            "POST",
            "$normalizedBase/mobile/agents/pairing-codes/${encodePath(code)}/confirm",
            bodyJson = "{}",
        ).agent

    suspend fun discardPairing(code: String) {
        executeRaw("DELETE", "$normalizedBase/mobile/agents/pairing-codes/${encodePath(code)}")
    }

    suspend fun renameAgent(id: String, name: String): AgentRecord {
        @Serializable
        data class Body(val name: String)
        return executeJson<SingleAgentResponse>(
            "PATCH",
            "$normalizedBase/mobile/agents/${encodePath(id)}",
            json.encodeToString(Body(name)),
        ).agent
    }

    suspend fun removeAgent(id: String) {
        executeRaw("DELETE", "$normalizedBase/mobile/agents/${encodePath(id)}")
    }

    // MARK: - Payment Requests (/mobile/payment-requests*)

    suspend fun listPaymentRequests(): List<PaymentRequestRecord> =
        executeJson<PaymentRequestListResponse>("GET", "$normalizedBase/mobile/payment-requests").requests

    suspend fun getPaymentRequest(id: String): PaymentRequestRecord =
        executeJson<PaymentRequestSingleResponse>("GET", "$normalizedBase/mobile/payment-requests/${encodePath(id)}").request

    suspend fun preparePaymentRequest(id: String, walletAddress: EvmAddress): PreparedUsdcTransfer {
        @Serializable
        data class Body(val walletAddress: String)
        val res = executeJson<PreparePaymentRequestResponse>(
            "POST",
            "$normalizedBase/mobile/payment-requests/${encodePath(id)}/prepare",
            json.encodeToString(Body(walletAddress.value)),
        )
        return res.walletAction.toPreparedTransfer()
    }

    suspend fun confirmPaymentRequestPaid(
        id: String,
        txHash: String,
        walletAccessToken: String,
    ): PaymentRequestRecord {
        @Serializable
        data class Body(val txHash: String, val walletAccessToken: String)
        return executeJson<PaymentRequestSingleResponse>(
            "POST",
            "$normalizedBase/mobile/payment-requests/${encodePath(id)}/paid",
            json.encodeToString(Body(txHash, walletAccessToken)),
        ).request
    }

    suspend fun declinePaymentRequest(id: String): PaymentRequestRecord =
        executeJson<PaymentRequestSingleResponse>(
            "POST",
            "$normalizedBase/mobile/payment-requests/${encodePath(id)}/decline",
            bodyJson = "{}",
        ).request

    // MARK: - Spend Policies (/mobile/spend-policies)

    suspend fun listSpendPolicies(): List<RegentSpendPolicy> =
        executeJson<SpendPoliciesListResponse>("GET", "$normalizedBase/mobile/spend-policies").policies

    suspend fun upsertSpendPolicy(policy: RegentSpendPolicy): RegentSpendPolicy =
        executeJson<SpendPolicySingleResponse>(
            "PUT",
            "$normalizedBase/mobile/spend-policies",
            json.encodeToString(UpdateSpendPolicyRequest.from(policy)),
        ).policy

    // MARK: - Unified Activity (/mobile/activity)

    suspend fun fetchUnifiedActivity(cursor: String? = null, limit: Int = 50): UnifiedActivityPage {
        val urlBuilder = "$normalizedBase/mobile/activity".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
            .addQueryParameter("format", "json")
        if (!cursor.isNullOrBlank()) {
            urlBuilder.addQueryParameter("cursor", cursor)
        }
        return executeJson("GET", urlBuilder.build().toString())
    }

    suspend fun fetchUnifiedActivityCsv(cursor: String? = null, limit: Int = 100): String {
        val urlBuilder = "$normalizedBase/mobile/activity".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
            .addQueryParameter("format", "csv")
        if (!cursor.isNullOrBlank()) {
            urlBuilder.addQueryParameter("cursor", cursor)
        }
        return executeRaw("GET", urlBuilder.build().toString(), accept = "text/csv")
    }

    // MARK: - QR Sign-In & Device Link (/mobile/qr-auth/*)

    suspend fun fetchQrAuthChallenge(challengeId: String): RegentQrSignInChallenge =
        executeJson<QrAuthChallengeResponse>("GET", "$normalizedBase/mobile/qr-auth/${encodePath(challengeId)}").challenge

    suspend fun submitQrAuthDecision(
        challengeId: String,
        decision: String, // "approve" | "deny"
        deviceName: String?,
        biometricVerified: Boolean,
    ): QrAuthApproveResponse = executeJson(
        "POST",
        "$normalizedBase/mobile/qr-auth/approve",
        json.encodeToString(QrAuthApproveRequest(challengeId, decision, deviceName, biometricVerified)),
    )

    // MARK: - Techtree First-Party Writing Model Orders (/api/v1/techtree/writing/orders)

    suspend fun listWritingOrders(): List<WritingModelOrder> {
        val url = "https://${writingOrderHost.trimEnd('/')}/api/v1/techtree/writing/orders?includeShared=true"
        return executeJson<WritingModelOrdersResponse>("GET", url, includeIdToken = true, requireIdToken = true).orders
    }

    suspend fun createWritingOrder(requestId: String = UUID.randomUUID().toString()): WritingModelOrder {
        @Serializable
        data class Draft(
            val product: String = WritingModelOrder.TWEET_WRITER_PRODUCT,
            val requestId: String,
        )
        val url = "$techtreeBase/api/v1/techtree/writing/orders"
        return executeJson("POST", url, json.encodeToString(Draft(requestId = requestId)), includeIdToken = true, requireIdToken = true)
    }

    // MARK: - Techtree Skill & Environment Uplift Orders & Verified Packages (/api/v1/account/techtree/orders)

    suspend fun listTechtreeUpliftOrders(): List<TechtreeUpliftOrder> {
        val url = "$techtreeBase/api/v1/account/techtree/orders"
        return executeJson<TechtreeUpliftOrdersResponse>(
            method = "GET",
            url = url,
            includeIdToken = true,
            requireIdToken = false,
        ).orders
    }

    suspend fun downloadTechtreeOrderPackage(
        orderId: String,
        expectedSha256: String? = null,
        preferredFilename: String? = null,
    ): TechtreeUpliftDownloadedPackage = withContext(Dispatchers.IO) {
        val safeOrderId = validateTechtreeOrderId(orderId)
        val url = "$techtreeBase/api/v1/account/techtree/orders/$safeOrderId/package"

        val posture = networkPostureProvider()
        if (!posture.isOnline && !url.startsWith("http://127.0.0.1") && !url.startsWith("http://localhost")) {
            throw OfflineNetworkException()
        }

        val accessToken = accessTokenProvider()
        if (accessToken.isNullOrBlank()) {
            throw RegentsApiException(401, "Sign in with Privy to download this package.")
        }
        val idToken = idTokenProvider()

        val builder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/gzip, application/octet-stream, */*")
            .header("X-Regents-Client", "android/3.0.0")
            .header("Authorization", "Bearer $accessToken")
        if (!idToken.isNullOrBlank()) {
            builder.header("Privy-Id-Token", idToken)
        }

        val downloadClient = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .readTimeout(60_000L, TimeUnit.MILLISECONDS)
            .build()

        downloadClient.newCall(builder.build()).execute().use { response ->
            if (response.code in 300..399) {
                throw RegentsApiException(response.code, "Unexpected redirect while downloading Techtree package.")
            }
            if (response.code == 409) {
                throw RegentsApiException(409, "This uplift package is not ready to download yet.", errorCode = "package_not_delivered")
            }
            if (!response.isSuccessful) {
                val errBody = runCatching { response.body.string().take(512) }.getOrNull()
                throw RegentsApiException(
                    statusCode = response.code,
                    message = "Couldn't download Techtree package (HTTP ${response.code}).",
                    body = errBody,
                )
            }

            val stream = response.body.byteStream()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16_384)
            var total = 0
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_TECHTREE_PACKAGE_BYTES) {
                    throw RegentsApiException(413, "Downloaded Techtree package exceeded the 32 MiB limit.")
                }
                out.write(buf, 0, n)
            }
            val bytes = out.toByteArray()
            val computedSha = sha256Hex(bytes)

            val headerSha = response.header("X-Package-SHA256")?.trim()?.lowercase()
            if (!headerSha.isNullOrEmpty() && headerSha != computedSha) {
                throw RegentsApiException(502, "Downloaded package checksum did not match server header; file was not saved.")
            }
            val expSha = expectedSha256?.trim()?.lowercase()
            if (!expSha.isNullOrEmpty() && expSha != computedSha) {
                throw RegentsApiException(502, "Downloaded package checksum did not match order record; file was not saved.")
            }

            val headerFilename = extractDispositionFilename(response.header("Content-Disposition"))
            val filename = sanitizePackageFilename(preferredFilename ?: headerFilename, safeOrderId)
            TechtreeUpliftDownloadedPackage(
                orderId = safeOrderId,
                filename = filename,
                sha256 = computedSha,
                bytes = bytes,
            )
        }
    }

    private fun validateTechtreeOrderId(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 64 || !trimmed.all { it.isLetterOrDigit() || it == '-' }) {
            throw RegentsApiException(400, "Invalid Techtree order identifier.")
        }
        return trimmed
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun extractDispositionFilename(disposition: String?): String? {
        if (disposition.isNullOrBlank()) return null
        val idx = disposition.indexOf("filename=", ignoreCase = true)
        if (idx < 0) return null
        val raw = disposition.substring(idx + 9).substringBefore(';').trim().trim('"')
        return raw.takeIf { it.isNotEmpty() }
    }

    private fun sanitizePackageFilename(raw: String?, orderId: String): String {
        val fallback = "techtree-order-${orderId.take(8)}.tar.gz"
        if (raw.isNullOrBlank()) return fallback
        val leaf = raw.substringAfterLast('/').substringAfterLast('\\')
        val clean = leaf.filter { it.code < 128 && (it.isLetterOrDigit() || it == '-' || it == '_' || it == '.') }
            .trim('.')
        if (clean.isEmpty()) return fallback
        val suffixed = if (clean.endsWith(".tar.gz")) clean else "$clean.tar.gz"
        return suffixed.take(120)
    }

    companion object {
        private const val MAX_TECHTREE_PACKAGE_BYTES = 32 * 1024 * 1024
    }

    // MARK: - Internal Pipeline

    private suspend inline fun <reified T> executeJson(
        method: String,
        url: String,
        bodyJson: String? = null,
        includeIdToken: Boolean = false,
        requireIdToken: Boolean = false,
    ): T {
        val raw = executeRaw(method, url, bodyJson, includeIdToken = includeIdToken, requireIdToken = requireIdToken)
        return json.decodeFromString(raw)
    }

    private suspend fun executeRaw(
        method: String,
        url: String,
        bodyJson: String? = null,
        accept: String = "application/json",
        includeIdToken: Boolean = false,
        requireIdToken: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("X-Regents-Client", "android/3.0.0")

        val accessToken = accessTokenProvider()
        if (!accessToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $accessToken")
        }
        if (includeIdToken) {
            val idToken = idTokenProvider()
            if (requireIdToken && idToken.isNullOrBlank()) {
                throw RegentsApiException(401, "Missing Privy identity token. Sign in again.")
            }
            if (!idToken.isNullOrBlank()) {
                builder.header("Privy-Id-Token", idToken)
            }
        }

        val upperMethod = method.uppercase()
        val requestBody = bodyJson?.toRequestBody(jsonMediaType)
        when (upperMethod) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            "DELETE" -> if (requestBody != null) builder.delete(requestBody) else builder.delete()
            "POST" -> builder.post(requestBody ?: "{}".toRequestBody(jsonMediaType))
            "PUT" -> builder.put(requestBody ?: "{}".toRequestBody(jsonMediaType))
            "PATCH" -> builder.patch(requestBody ?: "{}".toRequestBody(jsonMediaType))
            else -> throw IllegalArgumentException("Unsupported HTTP method: $method")
        }

        val posture = networkPostureProvider()
        if (!posture.isOnline && !url.startsWith("http://127.0.0.1") && !url.startsWith("http://localhost")) {
            throw OfflineNetworkException()
        }

        val isIdempotent = RegentsRetryPolicy.isIdempotentMethod(upperMethod)
        val maxRetries = if (isIdempotent) retryPolicy.maxIdempotentRetries else 0
        val callClient = if (isIdempotent) {
            client.newBuilder()
                .readTimeout(posture.recommendedApiReadTimeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } else {
            client
        }
        val builtRequest = builder.build()

        var attempt = 0
        while (true) {
            val responseResult = try {
                callClient.newCall(builtRequest).execute().use { response ->
                    val responseText = response.body.string()
                    if (!response.isSuccessful) {
                        if (attempt < maxRetries && RegentsRetryPolicy.isTransientHttpStatus(response.code)) {
                            null
                        } else {
                            @Serializable
                            data class ErrDetail(val code: String = "", val message: String = "")
                            @Serializable
                            data class ErrEnvelope(val error: ErrDetail? = null)
                            val parsedErr = runCatching { json.decodeFromString<ErrEnvelope>(responseText).error }.getOrNull()
                            throw RegentsApiException(
                                statusCode = response.code,
                                message = parsedErr?.message?.takeIf { it.isNotBlank() } ?: response.message.ifBlank { "Request failed" },
                                errorCode = parsedErr?.code?.takeIf { it.isNotBlank() },
                                body = responseText.take(512),
                            )
                        }
                    } else {
                        responseText
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (apiErr: RegentsApiException) {
                throw apiErr
            } catch (t: Throwable) {
                if (attempt < maxRetries && RegentsRetryPolicy.isTransientTransportError(t) && networkPostureProvider().isOnline) {
                    null
                } else {
                    throw t
                }
            }
            if (responseResult != null) return@withContext responseResult
            attempt++
            delay(retryPolicy.delayForAttemptMs(attempt))
        }
        error("Unreachable")
    }

    private fun encodePath(segment: String): String =
        URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
