package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.ActivityFeedResponse
import com.regentslabs.mobile.core.model.AgentListResponse
import com.regentslabs.mobile.core.model.AgentPairingCodeRecord
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.CdpSessionTokenResponse
import com.regentslabs.mobile.core.model.EvmBalanceResponse
import com.regentslabs.mobile.core.model.PaymentRequestListResponse
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.PreparePaymentResponse
import com.regentslabs.mobile.core.model.QrAuthApproveRequest
import com.regentslabs.mobile.core.model.QrAuthChallengeDetails
import com.regentslabs.mobile.core.model.RampListResponse
import com.regentslabs.mobile.core.model.RampOptionsResponse
import com.regentslabs.mobile.core.model.RampSession
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.SpendPolicy
import com.regentslabs.mobile.core.model.SpendPolicyListResponse
import com.regentslabs.mobile.core.model.TechtreeWritingOrder
import com.regentslabs.mobile.core.model.TechtreeWritingOrdersResponse
import com.regentslabs.mobile.core.model.WalletPortfolioResponse
import kotlinx.coroutines.Dispatchers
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

class RegentsApiException(
    val statusCode: Int,
    override val message: String,
    val body: String? = null,
) : IOException("HTTP $statusCode: $message")

/**
 * Full typed REST client for `regents-mobile-server` and first-party `regents.sh` endpoints.
 */
class RegentsApiClient(
    private val baseUrl: String = "https://regents-mobile-server.fly.dev",
    private val writingOrderHost: String = "regents.sh",
    private val client: OkHttpClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = false,
        readTimeoutMs = 30_000L,
    ),
    private val accessTokenProvider: suspend () -> String?,
    private val idTokenProvider: suspend () -> String? = { null },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val normalizedBase = baseUrl.trimEnd('/')

    // --- Account & Auth ---

    suspend fun getAccount(): RegentsAccountSummary =
        executeJson("GET", "$normalizedBase/mobile/account")

    suspend fun mintCdpToken(): CdpSessionTokenResponse =
        executeJson("POST", "$normalizedBase/auth/cdp-token", bodyJson = "{}")

    suspend fun registerPushToken(token: String, platform: String = "android"): Unit {
        @Serializable
        data class PushTokenBody(val token: String, val platform: String)
        executeUnit("POST", "$normalizedBase/push-tokens", json.encodeToString(PushTokenBody(token, platform)))
    }

    // --- Portfolio & Balances ---

    suspend fun getPortfolio(wallets: List<String> = emptyList()): WalletPortfolioResponse {
        val urlBuilder = "$normalizedBase/mobile/portfolio".toHttpUrl().newBuilder()
        if (wallets.isNotEmpty()) {
            urlBuilder.addQueryParameter("wallets", wallets.joinToString(","))
        }
        return executeJson("GET", urlBuilder.build().toString())
    }

    suspend fun getEvmBalance(address: String, network: String = BaseChain.NETWORK_ID): EvmBalanceResponse {
        val url = "$normalizedBase/balances/evm".toHttpUrl().newBuilder()
            .addQueryParameter("address", address)
            .addQueryParameter("network", network)
            .build()
            .toString()
        return executeJson("GET", url)
    }

    // --- Unified Activity ---

    suspend fun getActivity(cursor: String? = null, limit: Int = 40): ActivityFeedResponse {
        val urlBuilder = "$normalizedBase/mobile/activity".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("format", "json")
        if (!cursor.isNullOrBlank()) {
            urlBuilder.addQueryParameter("cursor", cursor)
        }
        return executeJson("GET", urlBuilder.build().toString())
    }

    suspend fun exportActivityCsv(limit: Int = 250): String {
        val url = "$normalizedBase/mobile/activity".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("format", "csv")
            .build()
            .toString()
        return executeRaw("GET", url)
    }

    // --- Agents & SIWA Pairing ---

    suspend fun listAgents(): List<AgentRecord> {
        val raw = executeRaw("GET", "$normalizedBase/mobile/agents")
        return runCatching { json.decodeFromString<AgentListResponse>(raw).agents }
            .getOrElse { json.decodeFromString<List<AgentRecord>>(raw) }
    }

    suspend fun createAgent(name: String, walletAddress: String?, description: String? = null): AgentRecord {
        @Serializable
        data class CreateAgentBody(val name: String, val walletAddress: String?, val description: String?)
        return executeJson("POST", "$normalizedBase/mobile/agents", json.encodeToString(CreateAgentBody(name, walletAddress, description)))
    }

    suspend fun updateAgent(agentId: String, name: String? = null, status: String? = null): AgentRecord {
        @Serializable
        data class PatchAgentBody(val name: String? = null, val status: String? = null)
        return executeJson("PATCH", "$normalizedBase/mobile/agents/$agentId", json.encodeToString(PatchAgentBody(name, status)))
    }

    suspend fun deleteAgent(agentId: String) {
        executeUnit("DELETE", "$normalizedBase/mobile/agents/$agentId")
    }

    suspend fun createAgentPairingCode(label: String? = null): AgentPairingCodeRecord {
        @Serializable
        data class CreatePairingBody(val label: String?)
        return executeJson("POST", "$normalizedBase/mobile/agents/pairing-codes", json.encodeToString(CreatePairingBody(label)))
    }

    suspend fun getAgentPairingCode(code: String): AgentPairingCodeRecord =
        executeJson("GET", "$normalizedBase/mobile/agents/pairing-codes/$code")

    suspend fun confirmAgentPairingCode(code: String): AgentRecord =
        executeJson("POST", "$normalizedBase/mobile/agents/pairing-codes/$code/confirm", bodyJson = "{}")

    suspend fun cancelAgentPairingCode(code: String) {
        executeUnit("DELETE", "$normalizedBase/mobile/agents/pairing-codes/$code")
    }

    // --- Payment Requests & Spend Policies ---

    suspend fun listPaymentRequests(): List<PaymentRequestRecord> {
        val raw = executeRaw("GET", "$normalizedBase/mobile/payment-requests")
        return runCatching { json.decodeFromString<PaymentRequestListResponse>(raw).requests }
            .getOrElse { json.decodeFromString<List<PaymentRequestRecord>>(raw) }
    }

    suspend fun getPaymentRequest(id: String): PaymentRequestRecord =
        executeJson("GET", "$normalizedBase/mobile/payment-requests/$id")

    suspend fun preparePaymentRequest(id: String, smartAccountAddress: String): PreparePaymentResponse {
        @Serializable
        data class PrepareBody(val smartAccountAddress: String)
        return executeJson(
            "POST",
            "$normalizedBase/mobile/payment-requests/$id/prepare",
            json.encodeToString(PrepareBody(smartAccountAddress)),
        )
    }

    suspend fun markPaymentRequestPaid(id: String, txHash: String): PaymentRequestRecord {
        @Serializable
        data class PaidBody(val txHash: String)
        return executeJson(
            "POST",
            "$normalizedBase/mobile/payment-requests/$id/paid",
            json.encodeToString(PaidBody(txHash)),
        )
    }

    suspend fun declinePaymentRequest(id: String, reason: String? = null): PaymentRequestRecord {
        @Serializable
        data class DeclineBody(val reason: String?)
        return executeJson(
            "POST",
            "$normalizedBase/mobile/payment-requests/$id/decline",
            json.encodeToString(DeclineBody(reason)),
        )
    }

    suspend fun getSpendPolicies(): SpendPolicyListResponse =
        executeJson("GET", "$normalizedBase/mobile/spend-policies")

    suspend fun upsertSpendPolicy(policy: SpendPolicy): SpendPolicy =
        executeJson("PUT", "$normalizedBase/mobile/spend-policies", json.encodeToString(policy))

    // --- QR Web Sign-In & Cloak Device Link ---

    suspend fun getQrAuthChallenge(challengeId: String): QrAuthChallengeDetails =
        executeJson("GET", "$normalizedBase/mobile/qr-auth/$challengeId")

    suspend fun approveQrAuth(challengeId: String, biometricVerified: Boolean = true) {
        executeUnit(
            "POST",
            "$normalizedBase/mobile/qr-auth/approve",
            json.encodeToString(QrAuthApproveRequest(challengeId, biometricVerified)),
        )
    }

    // --- Ramps (Hosted Coinbase / Google Pay / Card / ACH) ---

    suspend fun getRampOptions(): RampOptionsResponse =
        executeJson("GET", "$normalizedBase/mobile/ramps/options")

    suspend fun listRamps(): RampListResponse =
        executeJson("GET", "$normalizedBase/mobile/ramps")

    suspend fun createRamp(
        direction: String,
        amountMicroUnits: Long,
        paymentMethod: String,
        walletAddress: String,
    ): RampSession {
        @Serializable
        data class CreateRampBody(
            val direction: String,
            val amountMicroUnits: Long,
            val paymentMethod: String,
            val walletAddress: String,
            val platform: String = "android",
        )
        return executeJson(
            "POST",
            "$normalizedBase/mobile/ramps",
            json.encodeToString(CreateRampBody(direction, amountMicroUnits, paymentMethod, walletAddress)),
        )
    }

    suspend fun getRamp(id: String): RampSession =
        executeJson("GET", "$normalizedBase/mobile/ramps/$id")

    suspend fun startRampCheckout(id: String): RampSession =
        executeJson("POST", "$normalizedBase/mobile/ramps/$id/checkout", bodyJson = "{}")

    suspend fun submitRampReceipt(id: String, txHash: String): RampSession {
        @Serializable
        data class SubmissionBody(val txHash: String)
        return executeJson(
            "POST",
            "$normalizedBase/mobile/ramps/$id/submission",
            json.encodeToString(SubmissionBody(txHash)),
        )
    }

    // --- First-Party Techtree Writing Model Orders (requires Privy-Id-Token) ---

    suspend fun listWritingOrders(): List<TechtreeWritingOrder> {
        val url = "https://${writingOrderHost.trimEnd('/')}/api/v1/techtree/writing/orders"
        val raw = executeRaw("GET", url, includeIdToken = true)
        return runCatching { json.decodeFromString<TechtreeWritingOrdersResponse>(raw).orders }
            .getOrElse { json.decodeFromString<List<TechtreeWritingOrder>>(raw) }
    }

    suspend fun createWritingOrder(title: String, baseModel: String, sampleCount: Int): TechtreeWritingOrder {
        @Serializable
        data class CreateWritingOrderBody(val title: String, val baseModel: String, val sampleCount: Int)
        val url = "https://${writingOrderHost.trimEnd('/')}/api/v1/techtree/writing/orders"
        return executeJson(
            "POST",
            url,
            json.encodeToString(CreateWritingOrderBody(title, baseModel, sampleCount)),
            includeIdToken = true,
        )
    }

    // --- Low-Level Execution ---

    private suspend inline fun <reified T> executeJson(
        method: String,
        url: String,
        bodyJson: String? = null,
        includeIdToken: Boolean = false,
    ): T {
        val raw = executeRaw(method, url, bodyJson, includeIdToken)
        return json.decodeFromString(raw)
    }

    private suspend fun executeUnit(
        method: String,
        url: String,
        bodyJson: String? = null,
        includeIdToken: Boolean = false,
    ) {
        executeRaw(method, url, bodyJson, includeIdToken)
    }

    private suspend fun executeRaw(
        method: String,
        url: String,
        bodyJson: String? = null,
        includeIdToken: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("X-Regents-Client", "android/3.0.0")

        val accessToken = accessTokenProvider()
        if (!accessToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $accessToken")
        }
        if (includeIdToken) {
            val idToken = idTokenProvider()
            if (!idToken.isNullOrBlank()) {
                builder.header("Privy-Id-Token", idToken)
            }
        }

        val requestBody = bodyJson?.toRequestBody(jsonMediaType)
        when (method.uppercase()) {
            "GET" -> builder.get()
            "DELETE" -> if (requestBody != null) builder.delete(requestBody) else builder.delete()
            "POST" -> builder.post(requestBody ?: "{}".toRequestBody(jsonMediaType))
            "PUT" -> builder.put(requestBody ?: "{}".toRequestBody(jsonMediaType))
            "PATCH" -> builder.patch(requestBody ?: "{}".toRequestBody(jsonMediaType))
            else -> throw IllegalArgumentException("Unsupported HTTP method: $method")
        }

        client.newCall(builder.build()).execute().use { response ->
            val responseText = response.body.string()
            if (!response.isSuccessful) {
                throw RegentsApiException(
                    statusCode = response.code,
                    message = response.message.ifBlank { "Request failed" },
                    body = responseText.take(512),
                )
            }
            responseText
        }
    }
}
