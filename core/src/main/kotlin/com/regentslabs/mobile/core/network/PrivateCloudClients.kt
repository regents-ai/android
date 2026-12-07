package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.VeniceRateLimitInfo
import com.regentslabs.mobile.core.model.VeniceX402Balance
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
import java.io.IOException

@Serializable
data class OpenAiChatMessage(
    val role: String,
    val content: String,
)

@Serializable
data class ChatCompletionChunk(
    val deltaText: String = "",
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val finished: Boolean = false,
)

/**
 * Direct HTTPS client for Venice Private Cloud (`https://api.venice.ai/api/v1/`).
 * Uses an ephemeral zero-cache, zero-cookie, no-redirect OkHttpClient.
 */
class VenicePrivateClient(
    private val baseUrl: String = "https://api.venice.ai/api/v1",
    private val client: OkHttpClient = RegentsHttpFactory.createEphemeralClient(
        allowLanCleartext = false,
        followRedirects = false,
    ),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val normalizedBase = baseUrl.trimEnd('/')

    suspend fun listModels(apiKey: String?): List<ModelDescriptor> = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url("$normalizedBase/models?type=text")
            .get()
            .header("Accept", "application/json")
        if (!apiKey.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $apiKey")
        }
        client.newCall(builder.build()).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                throw RegentsApiException(response.code, "Venice models request failed", raw)
            }
            parseModelsArray(raw, InferenceRoute.VENICE_TEE)
        }
    }

    suspend fun getRateLimits(apiKey: String): VeniceRateLimitInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$normalizedBase/api_keys/rate_limits")
            .get()
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                throw RegentsApiException(response.code, "Venice rate limits failed", raw)
            }
            val root = json.parseToJsonElement(raw).jsonObject
            val data = root["data"]?.jsonObject ?: root
            val balances = data["balances"]?.jsonObject
            VeniceRateLimitInfo(
                apiTier = data["apiTier"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
                    ?: data["tier"]?.jsonPrimitive?.contentOrNull
                    ?: "Standard",
                balanceUsd = balances?.get("USD")?.jsonPrimitive?.doubleOrNull
                    ?: balances?.get("DIEM")?.jsonPrimitive?.doubleOrNull,
                remainingRequests = data["rateLimits"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("remaining")?.jsonPrimitive?.intOrNull,
                limitRequests = data["rateLimits"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("limit")?.jsonPrimitive?.intOrNull,
            )
        }
    }

    suspend fun getX402Balance(walletAddress: String): VeniceX402Balance = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$normalizedBase/x402/balance/$walletAddress")
            .get()
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                throw RegentsApiException(response.code, "Venice x402 balance failed", raw)
            }
            json.decodeFromString<VeniceX402Balance>(raw)
        }
    }

    suspend fun submitX402TopUp(
        walletAddress: String,
        amountMicroUnits: Long,
        paymentSignatureHeader: String,
    ): VeniceX402Balance = withContext(Dispatchers.IO) {
        @Serializable
        data class TopUpBody(val walletAddress: String, val amountMicroUnits: Long)
        val request = Request.Builder()
            .url("$normalizedBase/x402/top-up")
            .post(json.encodeToString(TopUpBody(walletAddress, amountMicroUnits)).toRequestBody(jsonMediaType))
            .header("X-PAYMENT", paymentSignatureHeader)
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                throw RegentsApiException(response.code, "Venice x402 top-up failed", raw)
            }
            json.decodeFromString<VeniceX402Balance>(raw)
        }
    }

    fun streamChat(
        apiKey: String,
        modelId: String,
        messages: List<OpenAiChatMessage>,
        temperature: Double = 0.7,
    ): Flow<ChatCompletionChunk> = streamOpenAiSse(
        client = client,
        json = json,
        url = "$normalizedBase/chat/completions",
        authorizationHeader = "Bearer $apiKey",
        modelId = modelId,
        messages = messages,
        temperature = temperature,
    )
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
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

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
                    throw RegentsApiException(response.code, "Boundless models request failed", raw)
                }
                parseModelsArray(raw, InferenceRoute.BOUNDLESS_MPP)
            }
        }

    fun streamChat(
        gatewayUrl: String = defaultGatewayUrl,
        apiKey: String?,
        modelId: String,
        messages: List<OpenAiChatMessage>,
        temperature: Double = 0.7,
    ): Flow<ChatCompletionChunk> = streamOpenAiSse(
        client = client,
        json = json,
        url = "${gatewayUrl.trimEnd('/')}/v1/chat/completions",
        authorizationHeader = apiKey?.takeIf { it.isNotBlank() }?.let { "Bearer $it" },
        modelId = modelId,
        messages = messages,
        temperature = temperature,
    )
}

private fun parseModelsArray(raw: String, route: InferenceRoute): List<ModelDescriptor> {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }
    val root = json.parseToJsonElement(raw)
    val dataArray: JsonArray = when (root) {
        is JsonObject -> root["data"]?.jsonArray ?: root["models"]?.jsonArray ?: JsonArray(emptyList())
        is JsonArray -> root
        else -> JsonArray(emptyList())
    }
    return dataArray.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val spec = obj["model_spec"]?.jsonObject
        val name = spec?.get("name")?.jsonPrimitive?.contentOrNull
            ?: obj["name"]?.jsonPrimitive?.contentOrNull
            ?: id
        val context = spec?.get("availableContextTokens")?.jsonPrimitive?.intOrNull
            ?: obj["context_length"]?.jsonPrimitive?.intOrNull
            ?: 32_768
        ModelDescriptor(
            id = id,
            displayName = name,
            route = route,
            contextWindow = context,
            supportsTools = true,
            isTeePrivate = true,
        )
    }
}

private fun streamOpenAiSse(
    client: OkHttpClient,
    json: Json,
    url: String,
    authorizationHeader: String?,
    modelId: String,
    messages: List<OpenAiChatMessage>,
    temperature: Double,
): Flow<ChatCompletionChunk> = flow {
    @Serializable
    data class StreamOptions(val include_usage: Boolean = true)

    @Serializable
    data class ChatBody(
        val model: String,
        val messages: List<OpenAiChatMessage>,
        val stream: Boolean = true,
        val temperature: Double = 0.7,
        val stream_options: StreamOptions = StreamOptions(),
    )

    val mediaType = "application/json; charset=utf-8".toMediaType()
    val payload = json.encodeToString(ChatBody(modelId, messages, true, temperature))
    val builder = Request.Builder()
        .url(url)
        .post(payload.toRequestBody(mediaType))
        .header("Accept", "text/event-stream")
        .header("Cache-Control", "no-store")
    if (!authorizationHeader.isNullOrBlank()) {
        builder.header("Authorization", authorizationHeader)
    }

    client.newCall(builder.build()).execute().use { response ->
        if (!response.isSuccessful) {
            val err = response.body.string().take(512)
            throw RegentsApiException(response.code, "Cloud inference failed", err)
        }
        val body = response.body
        val reader: BufferedReader = body.charStream().buffered()
        var promptTokens: Int? = null
        var completionTokens: Int? = null

        while (true) {
            val line = reader.readLine() ?: break
            val trimmed = line.trim()
            if (!trimmed.startsWith("data:")) continue
            val data = trimmed.removePrefix("data:").trim()
            if (data == "[DONE]") {
                emit(
                    ChatCompletionChunk(
                        deltaText = "",
                        promptTokens = promptTokens,
                        completionTokens = completionTokens,
                        finished = true,
                    )
                )
                return@flow
            }
            val parsed = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
            val usage = parsed["usage"]?.jsonObject
            if (usage != null) {
                promptTokens = usage["prompt_tokens"]?.jsonPrimitive?.intOrNull ?: promptTokens
                completionTokens = usage["completion_tokens"]?.jsonPrimitive?.intOrNull ?: completionTokens
            }
            val delta = parsed["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("delta")?.jsonObject
                ?.get("content")?.jsonPrimitive?.contentOrNull
                .orEmpty()
            if (delta.isNotEmpty()) {
                emit(ChatCompletionChunk(deltaText = delta))
            }
        }
        emit(
            ChatCompletionChunk(
                deltaText = "",
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                finished = true,
            )
        )
    }
}.flowOn(Dispatchers.IO)
