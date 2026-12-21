package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.RegentsJson
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.InferenceParameters
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.model.VeniceTopUpReceipt
import com.regentslabs.mobile.core.model.VeniceTopUpTerms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.Locale

@Serializable
data class OpenAiToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String = "{}",
)

@Serializable
data class OpenAiToolDefinition(
    val name: String,
    val description: String,
)

data class OpenAiToolCallDelta(
    val index: Int,
    val id: String? = null,
    val name: String? = null,
    val argumentsChunk: String? = null,
)

/**
 * Reassembles streamed OpenAI `choices[0].delta.tool_calls` chunks across SSE frames,
 * matching `OpenAIToolCallAccumulator` in `BoundlessClient.swift`.
 */
class OpenAiToolCallAccumulator {
    private data class Partial(
        var id: String,
        var name: String = "",
        val args: StringBuilder = StringBuilder(),
    )

    private val partials = LinkedHashMap<Int, Partial>()

    fun ingest(deltas: List<OpenAiToolCallDelta>) {
        for (delta in deltas) {
            val current = partials.getOrPut(delta.index) {
                Partial(id = delta.id?.takeIf { it.isNotBlank() } ?: "call_${delta.index}")
            }
            if (!delta.id.isNullOrBlank()) current.id = delta.id
            if (!delta.name.isNullOrEmpty()) current.name += delta.name
            if (!delta.argumentsChunk.isNullOrEmpty()) current.args.append(delta.argumentsChunk)
        }
    }

    fun finalize(): List<OpenAiToolCall> = partials.entries
        .sortedBy { it.key }
        .mapNotNull { (_, item) ->
            if (item.name.isBlank()) return@mapNotNull null
            val args = item.args.toString().ifBlank { "{}" }
            OpenAiToolCall(id = item.id, name = item.name, argumentsJson = args)
        }
}

@Serializable
data class OpenAiChatMessage(
    val role: String,
    val content: String = "",
    val name: String? = null,
    val toolCallId: String? = null,
    val toolCalls: List<OpenAiToolCall> = emptyList(),
)

@Serializable
data class ChatCompletionChunk(
    val deltaText: String = "",
    val reasoningDelta: String = "",
    val completedToolCalls: List<OpenAiToolCall> = emptyList(),
    val finishReason: String? = null,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val costUsd: Double? = null,
    val finished: Boolean = false,
)

/**
 * Signs Venice x402 Base USDC requests (`SIGN-IN-WITH-X` EIP-191 and
 * EIP-3009 `TransferWithAuthorization` EIP-712) using the Privy embedded Ethereum wallet.
 */
class VeniceWalletSigner(
    val address: EvmAddress,
    val signPersonalMessage: suspend (message: String) -> String,
    val signTypedData: suspend (typedDataJson: String) -> String,
)

sealed interface VeniceAuth {
    data class ApiKey(val key: String) : VeniceAuth
    data class Wallet(val signer: VeniceWalletSigner) : VeniceAuth
}

/**
 * Deterministic Ordered JSON serializer matching `VeniceClient.swift` byte-for-byte
 * for Venice `SIGN-IN-WITH-X` and EIP-3009 x402 `payment-signature` headers.
 */
sealed interface OrderedJson {
    data class Str(val value: String) : OrderedJson
    data class Num(val value: Long) : OrderedJson
    data class Arr(val items: List<OrderedJson>) : OrderedJson
    data class Obj(val fields: List<Pair<String, OrderedJson>>) : OrderedJson

    fun encode(): String = when (this) {
        is Str -> escape(value)
        is Num -> value.toString()
        is Arr -> "[${items.joinToString(",") { it.encode() }}]"
        is Obj -> "{${fields.joinToString(",") { "${escape(it.first)}:${it.second.encode()}" }}}"
    }

    companion object {
        private fun escape(text: String): String = buildString(text.length + 2) {
            append('"')
            for (ch in text) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) {
                        append("\\u%04x".format(Locale.US, ch.code))
                    } else {
                        append(ch)
                    }
                }
            }
            append('"')
        }
    }
}

/**
 * Full Venice Private Cloud client aligned byte-for-byte with `VeniceClient.swift`:
 * - Live text model catalog (`Private` + `TEE` privacy tiers + pricing)
 * - API key auth AND accountless Base wallet `SIGN-IN-WITH-X` (EIP-191) auth
 * - 2-step Base USDC x402 top-up (`POST x402/top-up` 402 terms -> EIP-3009 EIP-712 -> `payment-signature`)
 * - OpenAI SSE streaming with `reasoning_content`, `venice_parameters`, `InferenceParameters`, and `onRequestSent`
 */
class VenicePrivateClient(
    private val baseUrl: String = "https://api.venice.ai/api/v1",
    private val client: OkHttpClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = false,
        followRedirects = false,
    ),
    private val nowProvider: () -> Instant = { Instant.now() },
    private val randomBytesProvider: (Int) -> ByteArray = { n -> ByteArray(n).also { SecureRandom().nextBytes(it) } },
) {
    private val json: Json = RegentsJson.default
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val normalizedBase = baseUrl.trimEnd('/')

    suspend fun listModels(includeAnonymous: Boolean = false): List<ModelDescriptor> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$normalizedBase/models?type=text")
            .get()
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                throw RegentsApiException(response.code, "Venice models request failed", body = raw)
            }
            parseVeniceModels(raw, includeAnonymous)
        }
    }

    suspend fun fetchBalance(auth: VeniceAuth): VeniceAccountBalance = withContext(Dispatchers.IO) {
        when (auth) {
            is VeniceAuth.ApiKey -> {
                val req = buildAuthorizedRequest("GET", "$normalizedBase/api_keys/rate_limits", auth)
                client.newCall(req).execute().use { response ->
                    val raw = response.body.string()
                    if (!response.isSuccessful) throw RegentsApiException(response.code, "Venice balance failed", body = raw)
                    val root = json.parseToJsonElement(raw).jsonObject
                    val data = root["data"]?.jsonObject ?: root
                    val balances = data["balances"]?.jsonObject
                    VeniceAccountBalance(
                        usd = balances?.get("USD")?.jsonPrimitive?.doubleOrNull,
                        diem = balances?.get("DIEM")?.jsonPrimitive?.doubleOrNull,
                        canSpend = data["accessPermitted"]?.jsonPrimitive?.booleanOrNull ?: true,
                    )
                }
            }

            is VeniceAuth.Wallet -> {
                val url = "$normalizedBase/x402/balance/${auth.signer.address.value}"
                val req = buildAuthorizedRequest("GET", url, auth)
                client.newCall(req).execute().use { response ->
                    val raw = response.body.string()
                    if (!response.isSuccessful) throw RegentsApiException(response.code, "Venice x402 balance failed", body = raw)
                    val root = json.parseToJsonElement(raw).jsonObject
                    val data = root["data"]?.jsonObject ?: root
                    VeniceAccountBalance(
                        usd = data["balanceUsd"]?.jsonPrimitive?.doubleOrNull
                            ?: data["balance_usd"]?.jsonPrimitive?.doubleOrNull,
                        diem = null,
                        canSpend = data["canConsume"]?.jsonPrimitive?.booleanOrNull ?: true,
                    )
                }
            }
        }
    }

    /**
     * Step 1 of x402 top-up: probes `POST x402/top-up` expecting HTTP 402 and strictly validates
     * Base Mainnet (`eip155:8453`), canonical Base USDC contract, and EIP-712 domain (`USD Coin` v2).
     */
    suspend fun fetchTopUpTerms(): VeniceTopUpTerms = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$normalizedBase/x402/top-up")
            .post("{}".toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (response.code != 402) {
                throw RegentsApiException(response.code, "Venice did not advertise 402 x402 top-up terms", body = raw)
            }
            val root = json.parseToJsonElement(raw).jsonObject
            val accepts = root["accepts"]?.jsonArray ?: throw RegentsApiException(402, "Missing x402 accepts array")
            val entry = accepts.mapNotNull { it as? JsonObject }.firstOrNull { item ->
                item["scheme"]?.jsonPrimitive?.contentOrNull == "exact" &&
                    item["network"]?.jsonPrimitive?.contentOrNull == "eip155:8453" &&
                    item["asset"]?.jsonPrimitive?.contentOrNull.equals(BaseChain.USDC_CONTRACT, ignoreCase = true)
            } ?: throw RegentsApiException(402, "Venice did not advertise valid Base USDC x402 terms")

            val minUnits = entry["amount"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?.let { BaseUSDC.fromMicroUnits(it) }
                ?: throw RegentsApiException(402, "Invalid x402 minimum amount")
            val payTo = EvmAddress.parse(entry["payTo"]?.jsonPrimitive?.contentOrNull)
                ?: throw RegentsApiException(402, "Invalid x402 payTo address")
            val timeout = entry["maxTimeoutSeconds"]?.jsonPrimitive?.intOrNull
                ?.takeIf { it in 30..86_400 }
                ?: throw RegentsApiException(402, "Invalid x402 timeout")
            val extra = entry["extra"]?.jsonObject
            val domainName = extra?.get("name")?.jsonPrimitive?.contentOrNull
            val domainVersion = extra?.get("version")?.jsonPrimitive?.contentOrNull
            if (domainName != BaseChain.EIP712_DOMAIN_NAME || domainVersion != BaseChain.EIP712_DOMAIN_VERSION) {
                throw RegentsApiException(402, "Unexpected EIP-712 USDC domain in Venice x402 terms")
            }

            VeniceTopUpTerms(
                payTo = payTo,
                minimumAmount = minUnits,
                maxTimeoutSeconds = timeout,
                domainName = domainName,
                domainVersion = domainVersion,
            )
        }
    }

    /**
     * Step 2 of x402 top-up: signs EIP-3009 `TransferWithAuthorization` typed data via Privy embedded wallet
     * and posts the base64 `payment-signature` header to `POST x402/top-up`.
     */
    suspend fun topUpWithBaseUsdc(
        amount: BaseUSDC,
        terms: VeniceTopUpTerms,
        signer: VeniceWalletSigner,
    ): VeniceTopUpReceipt = withContext(Dispatchers.IO) {
        if (amount < terms.minimumAmount) {
            throw IllegalArgumentException("Minimum Venice top-up is ${terms.minimumAmount.formattedDollars()}.")
        }
        val nowSec = nowProvider().epochSecond
        val nonceHex = "0x" + hexString(randomBytesProvider(32))
        val transfer = Eip3009Transfer(
            from = signer.address.value,
            to = terms.payTo.value,
            valueUnits = amount.toAtomicString(),
            validAfter = nowSec - 600L,
            validBefore = nowSec + terms.maxTimeoutSeconds.toLong(),
            nonce = nonceHex,
        )
        val typedDataJson = buildEip3009TypedDataJson(transfer, terms)
        val signature = signer.signTypedData(typedDataJson)
        val paymentHeader = buildX402PaymentHeader(transfer, signature)

        val request = Request.Builder()
            .url("$normalizedBase/x402/top-up")
            .post("{}".toRequestBody(jsonMediaType))
            .header("payment-signature", paymentHeader)
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                throw RegentsApiException(response.code, "Venice refused Base USDC x402 top-up", body = raw)
            }
            // Once Venice returns HTTP 2xx the payment has settled; never report a false failure on sparse receipt bodies.
            val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            val data = (root?.get("data") as? JsonObject) ?: root
            val credited = data?.get("amountCredited")?.jsonPrimitive?.doubleOrNull
                ?: data?.get("amount_credited")?.jsonPrimitive?.doubleOrNull
                ?: data?.get("creditedUsd")?.jsonPrimitive?.doubleOrNull
                ?: amount.toBigDecimal().toDouble()
            val newBal = data?.get("newBalance")?.jsonPrimitive?.doubleOrNull
                ?: data?.get("new_balance")?.jsonPrimitive?.doubleOrNull
                ?: data?.get("balanceUsd")?.jsonPrimitive?.doubleOrNull
                ?: data?.get("balance_usd")?.jsonPrimitive?.doubleOrNull
                ?: credited
            VeniceTopUpReceipt(creditedUsd = credited, newBalanceUsd = newBal)
        }
    }

    fun streamChat(
        auth: VeniceAuth,
        modelId: String,
        messages: List<OpenAiChatMessage>,
        parameters: InferenceParameters = InferenceParameters.BALANCED,
        tools: List<OpenAiToolDefinition> = emptyList(),
        onRequestSent: suspend () -> Unit = {},
    ): Flow<ChatCompletionChunk> = flow {
        val url = "$normalizedBase/chat/completions"
        val bodyJson = encodeOpenAiChatBody(
            modelId = modelId,
            messages = messages,
            parameters = parameters,
            tools = tools,
            includeVeniceParameters = true,
        )
        val req = buildAuthorizedRequest("POST", url, auth, bodyJson)
        streamOpenAiRequest(client, json, req, onRequestSent).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    private suspend fun buildAuthorizedRequest(
        method: String,
        url: String,
        auth: VeniceAuth,
        bodyJson: String? = null,
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", if (bodyJson != null) "text/event-stream" else "application/json")
            .header("Cache-Control", "no-store")

        when (auth) {
            is VeniceAuth.ApiKey -> builder.header("Authorization", "Bearer ${auth.key}")
            is VeniceAuth.Wallet -> {
                val nonce = hexString(randomBytesProvider(16))
                val siwx = buildSiwxHeader(url, auth.signer, nowProvider(), nonce)
                builder.header("sign-in-with-x", siwx)
            }
        }
        when (method.uppercase(Locale.US)) {
            "GET" -> builder.get()
            "POST" -> builder.post((bodyJson ?: "{}").toRequestBody(jsonMediaType))
        }
        return builder.build()
    }

    private fun parseVeniceModels(raw: String, includeAnonymous: Boolean): List<ModelDescriptor> {
        val root = json.parseToJsonElement(raw).jsonObject
        val array = root["data"]?.jsonArray ?: JsonArray(emptyList())
        return array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: "text"
            if (type != "text") return@mapNotNull null
            val spec = obj["model_spec"]?.jsonObject
            val offline = spec?.get("offline")?.jsonPrimitive?.booleanOrNull ?: false
            val remapped = spec?.get("deprecation")?.jsonObject?.get("autoRemap")?.jsonPrimitive?.booleanOrNull ?: false
            if (offline || remapped) return@mapNotNull null

            val caps = spec?.get("capabilities")?.jsonObject
            val tee = caps?.get("supportsTeeAttestation")?.jsonPrimitive?.booleanOrNull == true
            val privacy = spec?.get("privacy")?.jsonPrimitive?.contentOrNull.orEmpty()
            val tier = when {
                tee -> "tee"
                privacy == "private" -> "private"
                else -> "anonymous"
            }
            if (!includeAnonymous && tier == "anonymous") return@mapNotNull null

            val pricing = spec?.get("pricing")?.jsonObject
            val inputPrice = pricing?.get("input")?.jsonObject?.get("usd")?.jsonPrimitive?.doubleOrNull
            val outputPrice = pricing?.get("output")?.jsonObject?.get("usd")?.jsonPrimitive?.doubleOrNull

            ModelDescriptor(
                id = id,
                displayName = spec?.get("name")?.jsonPrimitive?.contentOrNull ?: id,
                route = InferenceRoute.VENICE_TEE,
                contextWindow = spec?.get("availableContextTokens")?.jsonPrimitive?.intOrNull ?: 32_768,
                supportsTools = caps?.get("supportsFunctionCalling")?.jsonPrimitive?.booleanOrNull ?: true,
                isTeePrivate = tee,
                privacyTier = tier,
                inputUsdPerMillion = inputPrice,
                outputUsdPerMillion = outputPrice,
            )
        }
    }

    data class Eip3009Transfer(
        val from: String,
        val to: String,
        val valueUnits: String,
        val validAfter: Long,
        val validBefore: Long,
        val nonce: String,
    ) {
        fun orderedFields(): OrderedJson = OrderedJson.Obj(
            listOf(
                "from" to OrderedJson.Str(from),
                "to" to OrderedJson.Str(to),
                "value" to OrderedJson.Str(valueUnits),
                "validAfter" to OrderedJson.Str(validAfter.toString()),
                "validBefore" to OrderedJson.Str(validBefore.toString()),
                "nonce" to OrderedJson.Str(nonce),
            )
        )
    }

    companion object {
        private const val SIWX_DOMAIN = "api.venice.ai"
        private const val SIWX_STATEMENT = "Sign in to Venice AI"

        fun buildSiwxMessage(
            address: String,
            uri: String,
            nonce: String,
            issuedAt: String,
            expirationTime: String,
        ): String = """
            $SIWX_DOMAIN wants you to sign in with your Ethereum account:
            $address

            $SIWX_STATEMENT

            URI: $uri
            Version: 1
            Chain ID: 8453
            Nonce: $nonce
            Issued At: $issuedAt
            Expiration Time: $expirationTime
        """.trimIndent()

        suspend fun buildSiwxHeader(
            url: String,
            signer: VeniceWalletSigner,
            now: Instant,
            nonce: String,
        ): String {
            val issued = now.toString()
            val expires = now.plusSeconds(300).toString()
            val message = buildSiwxMessage(signer.address.value, url, nonce, issued, expires)
            val signature = signer.signPersonalMessage(message)
            val ordered = OrderedJson.Obj(
                listOf(
                    "domain" to OrderedJson.Str(SIWX_DOMAIN),
                    "address" to OrderedJson.Str(signer.address.value),
                    "statement" to OrderedJson.Str(SIWX_STATEMENT),
                    "uri" to OrderedJson.Str(url),
                    "version" to OrderedJson.Str("1"),
                    "nonce" to OrderedJson.Str(nonce),
                    "issuedAt" to OrderedJson.Str(issued),
                    "expirationTime" to OrderedJson.Str(expires),
                    "chainId" to OrderedJson.Str("eip155:8453"),
                    "type" to OrderedJson.Str("eip191"),
                    "signature" to OrderedJson.Str(signature),
                )
            )
            return Base64.getEncoder().encodeToString(ordered.encode().toByteArray(Charsets.UTF_8))
        }

        fun buildEip3009TypedDataJson(transfer: Eip3009Transfer, terms: VeniceTopUpTerms): String {
            fun field(name: String, type: String) = OrderedJson.Obj(
                listOf("name" to OrderedJson.Str(name), "type" to OrderedJson.Str(type))
            )
            val doc = OrderedJson.Obj(
                listOf(
                    "types" to OrderedJson.Obj(
                        listOf(
                            "EIP712Domain" to OrderedJson.Arr(
                                listOf(
                                    field("name", "string"),
                                    field("version", "string"),
                                    field("chainId", "uint256"),
                                    field("verifyingContract", "address"),
                                )
                            ),
                            "TransferWithAuthorization" to OrderedJson.Arr(
                                listOf(
                                    field("from", "address"),
                                    field("to", "address"),
                                    field("value", "uint256"),
                                    field("validAfter", "uint256"),
                                    field("validBefore", "uint256"),
                                    field("nonce", "bytes32"),
                                )
                            ),
                        )
                    ),
                    "primaryType" to OrderedJson.Str("TransferWithAuthorization"),
                    "domain" to OrderedJson.Obj(
                        listOf(
                            "name" to OrderedJson.Str(terms.domainName),
                            "version" to OrderedJson.Str(terms.domainVersion),
                            "chainId" to OrderedJson.Num(BaseChain.CHAIN_ID),
                            "verifyingContract" to OrderedJson.Str(BaseChain.USDC_CONTRACT),
                        )
                    ),
                    "message" to transfer.orderedFields(),
                )
            )
            return doc.encode()
        }

        fun buildX402PaymentHeader(transfer: Eip3009Transfer, signature: String): String {
            val doc = OrderedJson.Obj(
                listOf(
                    "x402Version" to OrderedJson.Num(2L),
                    "scheme" to OrderedJson.Str("exact"),
                    "network" to OrderedJson.Str("base"),
                    "payload" to OrderedJson.Obj(
                        listOf(
                            "signature" to OrderedJson.Str(signature),
                            "authorization" to transfer.orderedFields(),
                        )
                    ),
                )
            )
            return Base64.getEncoder().encodeToString(doc.encode().toByteArray(Charsets.UTF_8))
        }

        private fun hexString(bytes: ByteArray): String =
            bytes.joinToString("") { "%02x".format(Locale.US, it) }
    }
}

/**
 * Direct HTTPS client for Boundless MPP (`https://api.inference.boundless.network/mpp`).
 */
class BoundlessMppClient(
    private val defaultGatewayUrl: String = "https://api.inference.boundless.network/mpp",
    private val client: OkHttpClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = false,
        followRedirects = false,
    ),
) {
    private val json: Json = RegentsJson.default
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun listModels(gatewayUrl: String = defaultGatewayUrl, apiKey: String? = null): List<ModelDescriptor> =
        withContext(Dispatchers.IO) {
            val base = gatewayUrl.trimEnd('/')
            val builder = Request.Builder()
                .url("$base/v1/models")
                .get()
                .header("Accept", "application/json")
            if (!apiKey.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $apiKey")
            }
            client.newCall(builder.build()).execute().use { response ->
                val raw = response.body.string()
                if (!response.isSuccessful) {
                    throw RegentsApiException(response.code, "Boundless models request failed", body = raw)
                }
                val root = json.parseToJsonElement(raw)
                val arr = (root as? JsonObject)?.get("data")?.jsonArray ?: (root as? JsonArray) ?: JsonArray(emptyList())
                arr.mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val pricing = obj["pricing"]?.jsonObject
                    ModelDescriptor(
                        id = id,
                        displayName = id.substringAfterLast('/'),
                        route = InferenceRoute.BOUNDLESS_MPP,
                        contextWindow = obj["context_length"]?.jsonPrimitive?.intOrNull ?: 65_536,
                        supportsTools = true,
                        isTeePrivate = true,
                        privacyTier = "private",
                        inputUsdPerMillion = pricing?.get("input")?.jsonPrimitive?.doubleOrNull,
                        outputUsdPerMillion = pricing?.get("output")?.jsonPrimitive?.doubleOrNull,
                    )
                }
            }
        }

    fun streamChat(
        gatewayUrl: String = defaultGatewayUrl,
        apiKey: String?,
        modelId: String,
        messages: List<OpenAiChatMessage>,
        parameters: InferenceParameters = InferenceParameters.BALANCED,
        tools: List<OpenAiToolDefinition> = emptyList(),
        onRequestSent: suspend () -> Unit = {},
    ): Flow<ChatCompletionChunk> = flow {
        val bodyJson = encodeOpenAiChatBody(
            modelId = modelId,
            messages = messages,
            parameters = parameters,
            tools = tools,
            includeVeniceParameters = false,
        )
        val builder = Request.Builder()
            .url("${gatewayUrl.trimEnd('/')}/v1/chat/completions")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-store")
        if (!apiKey.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $apiKey")
        }
        streamOpenAiRequest(client, json, builder.build(), onRequestSent).collect { emit(it) }
    }.flowOn(Dispatchers.IO)
}

private fun encodeOpenAiChatBody(
    modelId: String,
    messages: List<OpenAiChatMessage>,
    parameters: InferenceParameters,
    tools: List<OpenAiToolDefinition>,
    includeVeniceParameters: Boolean,
): String {
    val p = parameters.clamped()
    @Serializable
    data class StreamOptions(val include_usage: Boolean = true)

    @Serializable
    data class VeniceParams(
        val include_venice_system_prompt: Boolean = false,
        val enable_web_search: String = "off",
    )

    @Serializable
    data class WireToolFunctionCall(val name: String, val arguments: String)

    @Serializable
    data class WireToolCall(val id: String, val type: String = "function", val function: WireToolFunctionCall)

    @Serializable
    data class WireMessage(
        val role: String,
        val content: String? = null,
        val name: String? = null,
        val tool_call_id: String? = null,
        val tool_calls: List<WireToolCall>? = null,
    )

    @Serializable
    data class WireEmptyParams(
        val type: String = "object",
        val properties: Map<String, String> = emptyMap(),
    )

    @Serializable
    data class WireToolFunctionDef(
        val name: String,
        val description: String,
        val parameters: WireEmptyParams = WireEmptyParams(),
    )

    @Serializable
    data class WireToolDef(
        val type: String = "function",
        val function: WireToolFunctionDef,
    )

    @Serializable
    data class ChatBody(
        val model: String,
        val messages: List<WireMessage>,
        val stream: Boolean = true,
        val temperature: Double,
        val top_p: Double,
        val max_tokens: Int,
        val stop: List<String>? = null,
        val tools: List<WireToolDef>? = null,
        val stream_options: StreamOptions = StreamOptions(),
        val venice_parameters: VeniceParams? = null,
    )

    val wireMessages = messages.map { m ->
        WireMessage(
            role = m.role,
            content = m.content.takeIf { it.isNotEmpty() || m.toolCalls.isEmpty() },
            name = m.name,
            tool_call_id = m.toolCallId,
            tool_calls = m.toolCalls.takeIf { it.isNotEmpty() }?.map { tc ->
                WireToolCall(id = tc.id, function = WireToolFunctionCall(name = tc.name, arguments = tc.argumentsJson))
            },
        )
    }
    val wireTools = tools.takeIf { it.isNotEmpty() }?.map { t ->
        WireToolDef(function = WireToolFunctionDef(name = t.name, description = t.description))
    }

    return RegentsJson.omitNulls.encodeToString(
        ChatBody(
            model = modelId,
            messages = wireMessages,
            stream = true,
            temperature = p.temperature,
            top_p = p.topP,
            max_tokens = p.maxTokens,
            stop = p.stopSequences.takeIf { it.isNotEmpty() },
            tools = wireTools,
            venice_parameters = if (includeVeniceParameters) VeniceParams() else null,
        )
    )
}

private fun streamOpenAiRequest(
    client: OkHttpClient,
    json: Json,
    request: Request,
    onRequestSent: suspend () -> Unit,
): Flow<ChatCompletionChunk> = flow {
    client.newCall(request).execute().use { response ->
        onRequestSent()
        if (!response.isSuccessful) {
            val err = response.body.string().take(512)
            throw RegentsApiException(response.code, "Cloud inference failed", body = err)
        }
        val reader: BufferedReader = response.body.charStream().buffered()
        val toolAccumulator = OpenAiToolCallAccumulator()
        var promptTokens: Int? = null
        var completionTokens: Int? = null
        var costUsd: Double? = null
        var lastFinishReason: String? = null

        while (true) {
            val line = reader.readLine() ?: break
            val trimmed = line.trim()
            if (!trimmed.startsWith("data:")) continue
            val data = trimmed.removePrefix("data:").trim()
            if (data == "[DONE]") {
                emit(
                    ChatCompletionChunk(
                        completedToolCalls = toolAccumulator.finalize(),
                        finishReason = lastFinishReason,
                        promptTokens = promptTokens,
                        completionTokens = completionTokens,
                        costUsd = costUsd,
                        finished = true,
                    )
                )
                return@flow
            }
            val parsed = runCatching { json.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: continue
            val usage = parsed["usage"] as? JsonObject
            if (usage != null) {
                promptTokens = usage["prompt_tokens"]?.jsonPrimitive?.intOrNull ?: promptTokens
                completionTokens = usage["completion_tokens"]?.jsonPrimitive?.intOrNull ?: completionTokens
            }
            val costObj = parsed["cost"] as? JsonObject
            costUsd = costObj?.get("usd")?.jsonPrimitive?.doubleOrNull ?: costUsd
            val choice = (parsed["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
            lastFinishReason = choice?.get("finish_reason")?.jsonPrimitive?.contentOrNull ?: lastFinishReason
            val deltaObj = choice?.get("delta") as? JsonObject
            val contentDelta = deltaObj?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            val reasoningDelta = deltaObj?.get("reasoning_content")?.jsonPrimitive?.contentOrNull.orEmpty()
            val rawToolCalls = deltaObj?.get("tool_calls") as? JsonArray
            if (rawToolCalls != null && rawToolCalls.isNotEmpty()) {
                val deltas = rawToolCalls.mapNotNull { elem ->
                    val tc = elem as? JsonObject ?: return@mapNotNull null
                    val fn = tc["function"] as? JsonObject
                    OpenAiToolCallDelta(
                        index = tc["index"]?.jsonPrimitive?.intOrNull ?: 0,
                        id = tc["id"]?.jsonPrimitive?.contentOrNull,
                        name = fn?.get("name")?.jsonPrimitive?.contentOrNull,
                        argumentsChunk = fn?.get("arguments")?.jsonPrimitive?.contentOrNull,
                    )
                }
                toolAccumulator.ingest(deltas)
            }
            if (contentDelta.isNotEmpty() || reasoningDelta.isNotEmpty()) {
                emit(ChatCompletionChunk(deltaText = contentDelta, reasoningDelta = reasoningDelta))
            }
        }
        emit(
            ChatCompletionChunk(
                completedToolCalls = toolAccumulator.finalize(),
                finishReason = lastFinishReason,
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                costUsd = costUsd,
                finished = true,
            )
        )
    }
}
