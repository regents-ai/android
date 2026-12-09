package com.regentslabs.mobile.core.network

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
import com.regentslabs.mobile.core.model.MachineDirectoryPolicy
import com.regentslabs.mobile.core.model.MachinePassRequest
import com.regentslabs.mobile.core.model.MachinePassResponse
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
import com.regentslabs.mobile.core.model.RegentsMachineDirectory
import com.regentslabs.mobile.core.model.RegisterMobileWalletRequest
import com.regentslabs.mobile.core.model.SingleAgentResponse
import com.regentslabs.mobile.core.model.SpendPoliciesListResponse
import com.regentslabs.mobile.core.model.SpendPolicySingleResponse
import com.regentslabs.mobile.core.model.UnifiedActivityPage
import com.regentslabs.mobile.core.model.UnifiedInboxAckRequest
import com.regentslabs.mobile.core.model.UnifiedInboxAckResponse
import com.regentslabs.mobile.core.model.UnifiedInboxItem
import com.regentslabs.mobile.core.model.UnifiedInboxResponse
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
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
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

    suspend fun fetchAccountSummary(
        walletAddress: EvmAddress? = null,
        walletKind: String? = null,
    ): RegentsAccountSummary {
        val urlBuilder = "$normalizedBase/mobile/account".toHttpUrl().newBuilder()
        val extraHeaders = LinkedHashMap<String, String>()
        if (walletAddress != null) {
            urlBuilder.addQueryParameter("walletAddress", walletAddress.value)
            extraHeaders["x-smart-account-address"] = walletAddress.value
        }
        if (!walletKind.isNullOrBlank()) {
            urlBuilder.addQueryParameter("walletKind", walletKind.trim())
        }
        return executeJson<RegentsAccountResponse>(
            method = "GET",
            url = urlBuilder.build().toString(),
            includeIdToken = true,
            extraHeaders = extraHeaders,
        ).account
    }

    /**
     * Best-effort registration of Android's Privy Embedded EOA alongside iOS's CDP Smart Account
     * under the same unified `privyUserId`.
     */
    suspend fun registerMobileWallet(
        address: EvmAddress,
        kind: String = "embedded",
        label: String = "Android Embedded Wallet",
        platform: String = "android",
        chainId: Int = BaseChain.CHAIN_ID.toInt(),
    ) {
        val body = RegisterMobileWalletRequest(
            address = address.value,
            kind = kind,
            label = label,
            platform = platform,
            chainId = chainId,
        )
        executeRaw(
            method = "POST",
            url = "$normalizedBase/mobile/account/wallet",
            bodyJson = json.encodeToString(body),
            includeIdToken = true,
        )
    }

    // MARK: - Unified Machine Directory & Signed Pass (/mobile/directory*)

    suspend fun fetchMachineDirectory(): RegentsMachineDirectory {
        val raw = executeRaw(
            method = "GET",
            url = "$normalizedBase/mobile/directory",
            includeIdToken = true,
        )
        @Serializable
        data class DirectoryEnvelope(val directory: RegentsMachineDirectory)
        return runCatching { json.decodeFromString<DirectoryEnvelope>(raw).directory }
            .getOrElse { json.decodeFromString<RegentsMachineDirectory>(raw) }
    }

    suspend fun mintMachinePass(
        machineId: String,
        targetKind: String,
        backgroundPoll: Boolean = false,
        knownStatus: String? = null,
    ): MachinePassResponse {
        if (knownStatus != null && !MachineDirectoryPolicy.canRequestPass(targetKind, knownStatus, backgroundPoll)) {
            throw IllegalStateException("Never-wake policy: refusing background pass request for sleeping cloud sprite.")
        }
        val body = MachinePassRequest(targetKind = targetKind, backgroundPoll = backgroundPoll)
        return executeJson(
            method = "POST",
            url = "$normalizedBase/mobile/directory/machines/${encodePath(machineId)}/pass",
            bodyJson = json.encodeToString(body),
            includeIdToken = true,
        )
    }

    // MARK: - Unified Trio Inbox (/mobile/inbox*)

    suspend fun fetchUnifiedInbox(
        status: String? = null,
        limit: Int = 50,
    ): UnifiedInboxResponse {
        val urlBuilder = "$normalizedBase/mobile/inbox".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
        if (!status.isNullOrBlank()) {
            urlBuilder.addQueryParameter("status", status.trim())
        }
        return executeJson(
            method = "GET",
            url = urlBuilder.build().toString(),
            includeIdToken = true,
        )
    }

    suspend fun ackInboxItem(
        id: String,
        status: String = "acknowledged",
    ): UnifiedInboxItem {
        val body = UnifiedInboxAckRequest(status = status)
        return executeJson<UnifiedInboxAckResponse>(
            method = "POST",
            url = "$normalizedBase/mobile/inbox/${encodePath(id)}/ack",
            bodyJson = json.encodeToString(body),
            includeIdToken = true,
        ).item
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
            amount = amount.formattedDollars(includeSymbol = false),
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
        val url = "https://${writingOrderHost.trimEnd('/')}/api/v1/techtree/writing/orders"
        return executeJson("POST", url, json.encodeToString(Draft(requestId = requestId)), includeIdToken = true, requireIdToken = true)
    }

    // MARK: - Internal Pipeline

    private suspend inline fun <reified T> executeJson(
        method: String,
        url: String,
        bodyJson: String? = null,
        includeIdToken: Boolean = false,
        requireIdToken: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
    ): T {
        val raw = executeRaw(
            method = method,
            url = url,
            bodyJson = bodyJson,
            includeIdToken = includeIdToken,
            requireIdToken = requireIdToken,
            extraHeaders = extraHeaders,
        )
        return json.decodeFromString(raw)
    }

    private suspend fun executeRaw(
        method: String,
        url: String,
        bodyJson: String? = null,
        accept: String = "application/json",
        includeIdToken: Boolean = false,
        requireIdToken: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("X-Regents-Client", "android/3.0.0")
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }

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
