package com.regentslabs.mobile.core.model

import kotlinx.serialization.Serializable

/**
 * Private AI inference routes supported by Regents Mobile 3.0.
 */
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
        privacySummary = "Runs on your paired Mac/PC over LAN or Tailscale.",
    ),
    ON_DEVICE(
        displayName = "On-Device",
        badgeLabel = "LOCAL",
        isCloud = false,
        privacySummary = "Stays entirely inside device memory with zero network traffic.",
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
        privacySummary = "Open-protocol decentralized inference gateway with Privacy Shield.",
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
    val redactedOutboundContent: String? = null,
    val redactionCount: Int = 0,
    val route: InferenceRoute? = null,
    val modelId: String? = null,
    val attachments: List<ChatAttachment> = emptyList(),
    val toolTraces: List<ToolCallTrace> = emptyList(),
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val latencyMs: Long? = null,
    val createdAtEpochMs: Long,
    val isStreaming: Boolean = false,
    val errorMessage: String? = null,
)

@Serializable
data class ChatThread(
    val id: String,
    val title: String,
    val messages: List<ChatMessage> = emptyList(),
    val route: InferenceRoute = InferenceRoute.ON_DEVICE,
    val modelId: String = DefaultModels.ON_DEVICE_DEFAULT_ID,
    val pinned: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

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
            isTeePrivate = false,
            description = "Routes directly to your paired Cloak desktop engine over local LAN or Tailscale.",
        ),
        ModelDescriptor(
            id = ON_DEVICE_DEFAULT_ID,
            displayName = "Gemma 3 4B (On-Device Q4)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 16_384,
            supportsTools = true,
            supportsVision = false,
            sizeBytes = 2_490_000_000L,
            description = "Compact 4-bit quantized model for private offline replies on 8 GB+ Android phones.",
            sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            downloadUrl = "https://huggingface.co/litert-community/Gemma3-4B-IT",
        ),
        ModelDescriptor(
            id = "qwen3-1.7b-q4",
            displayName = "Qwen 3 1.7B (Lightweight)",
            route = InferenceRoute.ON_DEVICE,
            contextWindow = 16_384,
            supportsTools = true,
            sizeBytes = 1_180_000_000L,
            description = "Fast low-memory on-device model for quick private summaries.",
        ),
        ModelDescriptor(
            id = VENICE_DEFAULT_ID,
            displayName = "Venice Llama 3.3 70B",
            route = InferenceRoute.VENICE_TEE,
            contextWindow = 131_072,
            supportsTools = true,
            isTeePrivate = true,
            description = "Zero-data-retention private inference via Venice API with local Privacy Shield.",
        ),
        ModelDescriptor(
            id = "deepseek-r1-671b",
            displayName = "Venice DeepSeek R1 671B",
            route = InferenceRoute.VENICE_TEE,
            contextWindow = 65_536,
            supportsTools = false,
            isTeePrivate = true,
            description = "Deep reasoning model over confidential Venice zero-retention cloud.",
        ),
        ModelDescriptor(
            id = BOUNDLESS_DEFAULT_ID,
            displayName = "Boundless Llama 3.3 70B",
            route = InferenceRoute.BOUNDLESS_MPP,
            contextWindow = 65_536,
            supportsTools = true,
            isTeePrivate = true,
            description = "Pay-per-request Boundless MPP inference with local Privacy Shield.",
        ),
    )
}
