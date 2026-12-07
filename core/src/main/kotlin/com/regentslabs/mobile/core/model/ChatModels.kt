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
    val isTeePrivate: Boolean = false,
    val privacyTier: String = "private", // "tee" | "private" | "local"
    val inputUsdPerMillion: Double? = null,
    val outputUsdPerMillion: Double? = null,
    val sizeBytes: Long? = null,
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
    const val ON_DEVICE_DEFAULT_ID = "gemma-3-4b-it-q4"
    const val CLOAK_DESKTOP_DEFAULT_ID = "cloak-desktop-auto"
    const val VENICE_DEFAULT_ID = "llama-3.3-70b"
    const val BOUNDLESS_DEFAULT_ID = "boundless/llama-3.3-70b-instruct"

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
            id = ON_DEVICE_DEFAULT_ID,
            displayName = "Gemma 3 4B (LiteRT-LM Q4)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 16_384,
            supportsTools = true,
            privacyTier = "local",
            sizeBytes = 2_490_000_000L,
            description = "Compact 4-bit LiteRT-LM model for private offline GPU/CPU inference on 8 GB+ Android phones.",
            downloadUrl = "https://huggingface.co/litert-community/Gemma3-4B-IT/resolve/main/gemma3-4b-it-int4.litertlm",
        ),
        ModelDescriptor(
            id = "qwen2.5-1.5b-instruct-q8",
            displayName = "Qwen 2.5 1.5B (LiteRT-LM Q8)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 16_384,
            supportsTools = true,
            privacyTier = "local",
            sizeBytes = 1_600_000_000L,
            description = "Fast low-memory LiteRT-LM on-device model for quick private summaries.",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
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
