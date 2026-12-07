package com.regentslabs.mobile.core.model

import com.regentslabs.mobile.core.security.RedactionMap
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

// MARK: - LM Studio-Style Sampling & Generation Controls

@Serializable
data class InferenceParameters(
    val temperature: Double = 0.0,
    val topP: Double = 0.95,
    val topK: Int = 40,
    val repetitionPenalty: Double = 1.05,
    val maxTokens: Int = 1024,
    val stopSequences: List<String> = emptyList(),
) {
    fun clamped(): InferenceParameters = InferenceParameters(
        temperature = temperature.coerceIn(0.0, 2.0),
        topP = topP.coerceIn(0.05, 1.0),
        topK = topK.coerceAtLeast(0),
        repetitionPenalty = repetitionPenalty.coerceIn(1.0, 2.0),
        maxTokens = maxTokens.coerceIn(64, 8192),
        stopSequences = stopSequences.map { it.trim() }.filter { it.isNotEmpty() },
    )

    val usesGreedyFastPath: Boolean
        get() = temperature <= 0.0001 && repetitionPenalty <= 1.0001

    companion object {
        val BALANCED = InferenceParameters(temperature = 0.0, topP = 0.95, topK = 40, repetitionPenalty = 1.05, maxTokens = 1024)
        val CREATIVE = InferenceParameters(temperature = 0.75, topP = 0.92, topK = 50, repetitionPenalty = 1.08, maxTokens = 1536)
        val DETERMINISTIC_CODE = InferenceParameters(temperature = 0.0, topP = 1.0, topK = 0, repetitionPenalty = 1.0, maxTokens = 2048)
    }
}

@Serializable
data class SystemPromptPreset(
    val id: String,
    val name: String,
    val prompt: String,
) {
    companion object {
        val catalog: List<SystemPromptPreset> = listOf(
            SystemPromptPreset("default", "Default", ""),
            SystemPromptPreset(
                "concise",
                "Concise",
                "Answer clearly and concisely. Lead with the direct answer, avoid filler, and use short bullet points when listing steps.",
            ),
            SystemPromptPreset(
                "engineer",
                "Code & Systems",
                "You are a senior systems and Kotlin/TypeScript engineer. Give exact, compilable code, call out edge cases and security pitfalls, and keep prose tight.",
            ),
            SystemPromptPreset(
                "security",
                "Security Auditor",
                "Review prompts, smart contracts, and architectures adversarially. Separate confirmed vulnerabilities from assumptions and prioritize concrete fixes.",
            ),
            SystemPromptPreset(
                "writer",
                "Clear Writer",
                "Write natural, direct, human prose without marketing hype, clichés, or unnecessary hedging. Preserve the user's voice.",
            ),
            SystemPromptPreset(
                "tutor",
                "First-Principles Tutor",
                "Explain concepts from first principles using intuition first, then concrete examples and clean notation.",
            ),
        )

        fun byId(id: String): SystemPromptPreset =
            catalog.firstOrNull { it.id == id } ?: catalog.first()
    }
}

@Serializable
enum class AllowedConnectionsPolicy(
    val title: String,
    val shortTitle: String,
    val summary: String,
) {
    LOCAL_ONLY(
        title = "On this phone only",
        shortTitle = "Phone only",
        summary = "Replies stay on-device or paired Cloak Desktop. Venice and Boundless cloud requests are hard-blocked.",
    ),
    CLOUD_ALLOWED(
        title = "Cloud allowed",
        shortTitle = "Cloud allowed",
        summary = "Allows on-device & Cloak Desktop plus Venice (Private/TEE) and Boundless (MPP), with pre-send Secret Tripwire, reversible alias redaction, and sent receipts.",
    );

    val allowsRemoteAi: Boolean get() = this == CLOUD_ALLOWED

    fun refusalMessage(provider: String): String =
        "$provider is blocked by your 'On this phone only' policy. Switch Allowed Connections to 'Cloud allowed' in Privacy Mode or Settings to send remote AI requests."
}

// MARK: - Active Security Guarantees Rail

@Serializable
data class ActiveGuarantee(
    val id: String,
    val title: String,
    val detail: String,
    val isStrong: Boolean,
) {
    companion object {
        fun evaluate(
            route: InferenceRoute,
            policy: AllowedConnectionsPolicy,
            shieldEnabled: Boolean,
            reviewBeforeCloudSend: Boolean,
            hasLocalMemory: Boolean,
            toolsEnabled: Boolean,
        ): List<ActiveGuarantee> {
            val items = mutableListOf<ActiveGuarantee>()
            when (route) {
                InferenceRoute.ON_DEVICE -> {
                    items += ActiveGuarantee(
                        id = "local-exec",
                        title = "On-Device Private Runtime",
                        detail = "Prompts and replies stay strictly inside Android memory (0 bytes sent).",
                        isStrong = true,
                    )
                    if (hasLocalMemory) {
                        items += ActiveGuarantee(
                            id = "local-mem",
                            title = "Local USER.md / MEMORY.md active",
                            detail = "Injected strictly in local mode — never included in cloud requests.",
                            isStrong = true,
                        )
                    }
                }
                InferenceRoute.CLOAK_DESKTOP -> {
                    items += ActiveGuarantee(
                        id = "cloak-desktop",
                        title = "Cloak Desktop Companion",
                        detail = "Routed directly to your paired desktop over local LAN or private Tailscale.",
                        isStrong = true,
                    )
                }
                InferenceRoute.VENICE_TEE -> {
                    items += ActiveGuarantee(
                        id = "venice-tee",
                        title = "Venice Private / TEE · Zero retention",
                        detail = "Zero prompt logging. Direct HTTPS inherits Android VPN / Orbot when enabled.",
                        isStrong = true,
                    )
                }
                InferenceRoute.BOUNDLESS_MPP -> {
                    items += ActiveGuarantee(
                        id = "boundless-mpp",
                        title = "Boundless · Accountless MPP",
                        detail = "Per-request settlement with no Boundless user account. Direct HTTPS inherits Android VPN.",
                        isStrong = false,
                    )
                }
            }

            if (route.isCloud) {
                items += ActiveGuarantee(
                    id = "privacy-shield",
                    title = if (shieldEnabled) "Privacy Shield & Secret Tripwire ON" else "Privacy Shield OFF",
                    detail = if (shieldEnabled) {
                        "Blocks private keys & seed phrases; aliases emails, 0x addresses, .eth names, IPs, and custom terms before sending."
                    } else {
                        "Raw prompt text is sent directly without local alias redaction."
                    },
                    isStrong = shieldEnabled,
                )
                if (reviewBeforeCloudSend) {
                    items += ActiveGuarantee(
                        id = "review-cloud",
                        title = "Review cloud request ON",
                        detail = "Inspect exact destination, wire payload, and alias map before every remote send.",
                        isStrong = true,
                    )
                }
            }

            items += ActiveGuarantee(
                id = "encrypted-store",
                title = "AES-256-GCM Keystore encrypted history",
                detail = "Sealed on disk via Google Tink Android Keystore (allowBackup=false).",
                isStrong = true,
            )

            if (toolsEnabled) {
                items += ActiveGuarantee(
                    id = "human-signed",
                    title = "Human-signed Base wallet guard",
                    detail = "AI tools inspect balances and draft transfers, never sign or move USDC automatically.",
                    isStrong = true,
                )
            }

            if (policy == AllowedConnectionsPolicy.LOCAL_ONLY) {
                items += ActiveGuarantee(
                    id = "policy-local",
                    title = "Policy: On this phone only",
                    detail = "Remote AI providers are hard-blocked across the app.",
                    isStrong = true,
                )
            }
            return items
        }
    }
}

// MARK: - Cloud Request Inspector & Immutable "What Regents Sent" Receipts

@Serializable
data class CloudWireMessage(
    val id: String,
    val role: String,
    val content: String,
)

@Serializable
data class CloudRequestReplacement(
    val alias: String,
    val original: String,
    val kind: String,
)

@Serializable
data class PreparedCloudRequest(
    val id: String = UUID.randomUUID().toString(),
    val fingerprint: String,
    val threadId: String,
    val route: InferenceRoute,
    val providerName: String,
    val modelName: String,
    val transport: String = "Direct HTTPS (ephemeral · inherits Android VPN/Orbot)",
    val outgoingText: String,
    val wireMessages: List<CloudWireMessage>,
    val replacements: List<CloudRequestReplacement>,
    val replacementCount: Int,
    val priorTurnCount: Int,
    val localContextExcludedNote: String = "Local USER.md, MEMORY.md, and local-only attachments are excluded from cloud requests.",
    val preparedAtEpochMs: Long = System.currentTimeMillis(),
) {
    fun toSentReceipt(restoredPlaceholderCount: Int = 0): SentCloudReceipt = SentCloudReceipt(
        id = id,
        providerName = providerName,
        modelName = modelName,
        transport = transport,
        outgoingText = outgoingText,
        wireMessages = wireMessages,
        replacements = replacements,
        replacementCount = replacementCount,
        priorTurnCount = priorTurnCount,
        localContextExcludedNote = localContextExcludedNote,
        sentAtEpochMs = System.currentTimeMillis(),
        transportConfirmed = true,
        restoredPlaceholderCount = restoredPlaceholderCount,
    )

    companion object {
        fun build(
            threadId: String,
            route: InferenceRoute,
            modelName: String,
            wireMessages: List<CloudWireMessage>,
            outgoingText: String,
            redactionEntries: List<RedactionMap.Entry>,
            priorTurnCount: Int,
            excludedLocalTurnCount: Int = 0,
        ): PreparedCloudRequest {
            val combined = wireMessages.joinToString("\n") { it.content }
            val replacements = redactionEntries
                .filter { combined.contains(it.placeholder) }
                .map { CloudRequestReplacement(alias = it.placeholder, original = it.original, kind = it.kind) }
                .sortedBy { it.alias }

            val digest = MessageDigest.getInstance("SHA-256").apply {
                update(threadId.toByteArray(Charsets.UTF_8))
                update(modelName.toByteArray(Charsets.UTF_8))
                wireMessages.forEach {
                    update(it.role.toByteArray(Charsets.UTF_8))
                    update(it.content.toByteArray(Charsets.UTF_8))
                }
            }.digest().joinToString("") { "%02x".format(Locale.US, it) }

            val exclusionNote = if (excludedLocalTurnCount > 0) {
                "Local USER.md, MEMORY.md, and $excludedLocalTurnCount prior local-only turn(s) are excluded from this cloud request."
            } else {
                "Local USER.md, MEMORY.md, and local-only attachments are excluded from cloud requests."
            }

            return PreparedCloudRequest(
                fingerprint = digest,
                threadId = threadId,
                route = route,
                providerName = route.displayName,
                modelName = modelName,
                outgoingText = outgoingText,
                wireMessages = wireMessages,
                replacements = replacements,
                replacementCount = replacements.size,
                priorTurnCount = priorTurnCount,
                localContextExcludedNote = exclusionNote,
            )
        }
    }
}

@Serializable
data class SentCloudReceipt(
    val id: String,
    val providerName: String,
    val modelName: String,
    val transport: String,
    val outgoingText: String,
    val wireMessages: List<CloudWireMessage>,
    val replacements: List<CloudRequestReplacement>,
    val replacementCount: Int,
    val priorTurnCount: Int,
    val localContextExcludedNote: String,
    val sentAtEpochMs: Long,
    val transportConfirmed: Boolean = true,
    val restoredPlaceholderCount: Int = 0,
) {
    val pillLabel: String
        get() = when {
            !transportConfirmed -> "Earlier request · View"
            replacementCount == 0 -> "What Regents sent · View"
            replacementCount == 1 -> "1 detail shielded · View"
            else -> "$replacementCount details shielded · View"
        }
}
