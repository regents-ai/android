package com.regentslabs.mobile.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class InferenceRoute(
    val displayName: String,
    val badgeLabel: String,
    val isCloud: Boolean,
    val privacySummary: String,
) {
    CLOAK_DESKTOP(
        displayName = "Cloak Desktop",
        badgeLabel = "LAN / TS",
        isCloud = false,
        privacySummary = "Runs on your paired Mac/PC over LAN or private Tailscale.",
    ),
    ON_DEVICE(
        displayName = "On-Device",
        badgeLabel = "LOCAL",
        isCloud = false,
        privacySummary = "Stays entirely inside Android memory with zero network traffic.",
    ),
    VENICE_TEE(
        displayName = "Venice Private",
        badgeLabel = "TEE",
        isCloud = true,
        privacySummary = "Zero-data-retention confidential cloud inference with Privacy Shield.",
    ),
    BOUNDLESS_MPP(
        displayName = "Boundless",
        badgeLabel = "MPP",
        isCloud = true,
        privacySummary = "Open-protocol accountless inference gateway with Privacy Shield.",
    ),
}

@Serializable
data class ModelDescriptor(
    val id: String,
    val displayName: String,
    val route: InferenceRoute,
    val contextWindow: Int = 32_768,
    val supportsTools: Boolean = true,
    val supportsVision: Boolean = false,
    val supportsThinking: Boolean = false,
    val isRecommended: Boolean = false,
    val isTeePrivate: Boolean = false,
    val privacyTier: String = "private", // "tee" | "private" | "local"
    val inputUsdPerMillion: Double? = null,
    val outputUsdPerMillion: Double? = null,
    val sizeBytes: Long? = null,
    val minRamGb: Double? = null,
    val minAvailableRamGb: Double? = null,
    val description: String = "",
    val sha256: String? = null,
    val downloadUrl: String? = null,
)

@Serializable
enum class ChatRole {
    USER,
    ASSISTANT,
    SYSTEM,
}

@Serializable
data class ChatAttachment(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val byteCount: Long,
    val extractedText: String,
    val sha256: String,
)

@Serializable
data class ToolCallTrace(
    val id: String,
    val toolName: String,
    val argumentsSummary: String,
    val resultSummary: String,
    val succeeded: Boolean = true,
    val durationMs: Long = 0L,
)

@Serializable
data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val content: String,
    val reasoningContent: String? = null,
    val redactedOutboundContent: String? = null,
    val redactionCount: Int = 0,
    val sentCloudReceipt: SentCloudReceipt? = null,
    val route: InferenceRoute? = null,
    val modelId: String? = null,
    val attachments: List<ChatAttachment> = emptyList(),
    val toolTraces: List<ToolCallTrace> = emptyList(),
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val costUsd: Double? = null,
    val latencyMs: Long? = null,
    val createdAtEpochMs: Long,
    val isStreaming: Boolean = false,
    val wasStopped: Boolean = false,
    val errorMessage: String? = null,
)

@Serializable
data class ChatThread(
    val id: String,
    val cloakThreadId: String? = null,
    val title: String,
    val messages: List<ChatMessage> = emptyList(),
    val route: InferenceRoute = InferenceRoute.ON_DEVICE,
    val modelId: String = DefaultModels.ON_DEVICE_DEFAULT_ID,
    val pinned: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    /** True if any completed assistant turn in this thread was generated locally (On-Device or Cloak Desktop). */
    val hasLocalOnlyTurns: Boolean
        get() = messages.any { it.role == ChatRole.ASSISTANT && it.route != null && !it.route.isCloud }
}

object DefaultModels {
    const val ON_DEVICE_NANBEIGE_ID = "nanbeige-4.3-3b-int4-litertlm"
    const val ON_DEVICE_DEFAULT_ID = "gemma-4-e2b-it-litertlm"
    const val ON_DEVICE_E4B_ID = "gemma-4-e4b-it-litertlm"
    const val ON_DEVICE_MINICPM5_ID = "minicpm5-15b-a2.5b-int4"
    const val ON_DEVICE_BUDGET_ID = "qwen2.5-1.5b-instruct-q8"
    const val LEGACY_ON_DEVICE_DEFAULT_ID = "gemma-3-4b-it-q4"
    const val CLOAK_DESKTOP_DEFAULT_ID = "cloak-desktop-auto"
    const val VENICE_DEFAULT_ID = "llama-3.3-70b"
    const val BOUNDLESS_DEFAULT_ID = "boundless/llama-3.3-70b-instruct"

    fun normalizeModelId(raw: String?): String = when (raw?.trim()) {
        null, "", LEGACY_ON_DEVICE_DEFAULT_ID -> ON_DEVICE_DEFAULT_ID
        else -> raw.trim()
    }

    val curatedModels: List<ModelDescriptor> = listOf(
        ModelDescriptor(
            id = CLOAK_DESKTOP_DEFAULT_ID,
            displayName = "Cloak Desktop Active Model",
            route = InferenceRoute.CLOAK_DESKTOP,
            contextWindow = 65_536,
            supportsTools = true,
            supportsVision = true,
            privacyTier = "local",
            description = "Routes directly to your paired Cloak desktop engine over local LAN or Tailscale.",
        ),
        ModelDescriptor(
            id = ON_DEVICE_NANBEIGE_ID,
            displayName = "Nanbeige 4.3 3B (LiteRT-LM)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 4_096,
            supportsTools = true,
            supportsVision = false,
            supportsThinking = true,
            isRecommended = true,
            privacyTier = "local",
            sizeBytes = 2_577_995_008L,
            minRamGb = 6.8,
            minAvailableRamGb = 2.0,
            description = "Recommended looped-Transformer reasoning model (4.17B, Apache-2.0) — top open-weights reasoning under 20B with live thought traces for 8 GB+ phones.",
            sha256 = "3ef5006df06268575ef2c7145967f990ceae50b420e6aee47db4597b9e1046f6",
            downloadUrl = "https://huggingface.co/mlboydaisuke/Nanbeige4.3-3B-LiteRT-LM/resolve/88b67fc9c2f93d2bb67168ef1295504087c8ab4c/Nanbeige4.3-3B_int4.litertlm",
        ),
        ModelDescriptor(
            id = ON_DEVICE_DEFAULT_ID,
            displayName = "Gemma 4 E2B (LiteRT-LM)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 32_768,
            supportsTools = true,
            supportsVision = true,
            supportsThinking = true,
            privacyTier = "local",
            sizeBytes = 2_588_147_712L,
            minRamGb = 6.8,
            minAvailableRamGb = 2.0,
            description = "Default offline LiteRT-LM model (Apache-2.0) with vision, tools, and thinking for 8 GB+ Android phones.",
            sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/2e12bfd869b2/gemma-4-E2B-it.litertlm",
        ),
        ModelDescriptor(
            id = ON_DEVICE_E4B_ID,
            displayName = "Gemma 4 E4B (LiteRT-LM)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 32_768,
            supportsTools = true,
            supportsVision = true,
            supportsThinking = true,
            privacyTier = "local",
            sizeBytes = 3_659_530_240L,
            minRamGb = 10.5,
            minAvailableRamGb = 3.0,
            description = "Larger Gemma 4 offline model (Apache-2.0) with vision, tools, and thinking for 12 GB+ flagships.",
            sha256 = "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/f254b5ba6e36/gemma-4-E4B-it.litertlm",
        ),
        ModelDescriptor(
            id = ON_DEVICE_MINICPM5_ID,
            displayName = "MiniCPM5 15B-A2.5B (LiteRT-LM)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 32_768,
            supportsTools = true,
            supportsVision = false,
            supportsThinking = true,
            privacyTier = "local",
            sizeBytes = 7_575_232_432L,
            minRamGb = 14.2,
            minAvailableRamGb = 5.0,
            description = "Sparse MoE text & agent model (Apache-2.0, 2.5B active) for 16 GB+ Android flagships.",
            sha256 = "431ed20101a5e0aa3be7c1a7915ce4bbe7601737e615ca0453fe0145ffa92b28",
            downloadUrl = "https://huggingface.co/openbmb/MiniCPM5-15B-A2.5B-LiteRT/resolve/45c328c98002/sparse_int4/minicpm5-sparse_int4.litertlm",
        ),
        ModelDescriptor(
            id = ON_DEVICE_BUDGET_ID,
            displayName = "Qwen 2.5 1.5B (LiteRT-LM Q8)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 4_096,
            supportsTools = true,
            supportsVision = false,
            supportsThinking = false,
            privacyTier = "local",
            sizeBytes = 1_597_922_856L,
            minRamGb = 3.5,
            minAvailableRamGb = 1.2,
            description = "Fast low-memory LiteRT-LM fallback for 4–6 GB phones and quick private summaries.",
            sha256 = "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
        ),
        ModelDescriptor(
            id = VENICE_DEFAULT_ID,
            displayName = "Venice Llama 3.3 70B",
            route = InferenceRoute.VENICE_TEE,
            contextWindow = 131_072,
            supportsTools = true,
            isTeePrivate = true,
            privacyTier = "tee",
            description = "Zero-data-retention private inference via Venice API or Base USDC x402 wallet.",
        ),
        ModelDescriptor(
            id = "deepseek-r1-671b",
            displayName = "Venice DeepSeek R1 671B",
            route = InferenceRoute.VENICE_TEE,
            contextWindow = 65_536,
            supportsTools = false,
            isTeePrivate = true,
            privacyTier = "tee",
            description = "Deep reasoning model with visible thought traces over confidential Venice cloud.",
        ),
        ModelDescriptor(
            id = BOUNDLESS_DEFAULT_ID,
            displayName = "Boundless Llama 3.3 70B",
            route = InferenceRoute.BOUNDLESS_MPP,
            contextWindow = 65_536,
            supportsTools = true,
            isTeePrivate = true,
            privacyTier = "private",
            description = "Pay-per-request Boundless MPP inference with local Privacy Shield.",
        ),
    )
}
