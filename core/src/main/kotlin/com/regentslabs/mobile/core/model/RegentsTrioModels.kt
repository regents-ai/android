package com.regentslabs.mobile.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.util.Locale

/**
 * Decodes JSON string or numeric primitive IDs (`"uuid"` or `42`) safely into [String]
 * so Ecto integer primary keys and UUID strings never trigger a `SerializationException`.
 */
object FlexibleIdAsStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleIdAsString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder
        if (jsonDecoder != null) {
            val element = jsonDecoder.decodeJsonElement()
            if (element is JsonPrimitive) return element.content
        }
        return decoder.decodeString()
    }

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(value)
    }
}

// MARK: - Unified Privy Machine & Agent Directory (`GET /mobile/directory`, `POST /mobile/directory/machines/:id/pass`)

@Serializable
data class CloakDirectoryDesktop(
    val deviceId: String,
    val platform: String = "unknown",
    val label: String = "Cloak Desktop",
    val boxPubKeyB64Url: String? = null,
    val tailscaleOrigin: String? = null,
    val fingerprint: String? = null,
    val lastSeenAtUnix: Long = 0L,
    val activeAtKeyboard: Boolean = false,
) {
    val resolvedPlatform: CloakDesktopPlatform
        get() = CloakDesktopPlatform.parse(platform) ?: CloakDesktopPlatform.UNKNOWN
}

@Serializable
data class CloudSpriteMachine(
    @Serializable(with = FlexibleIdAsStringSerializer::class)
    val id: String,
    val spriteName: String = "",
    val url: String? = null,
    val status: String = "stopped", // "running" | "started" | "stopped" | "suspended" | ...
    val observedAt: String? = null,
    val wakeOnOpenOnly: Boolean = true,
) {
    val displayName: String
        get() = spriteName.trim().ifBlank { "Cloud Sprite $id" }

    val isRunning: Boolean
        get() = isAwakeStatus(status)

    val statusLabel: String
        get() = when (status.trim().lowercase(Locale.US)) {
            "running", "started" -> "Running"
            "starting", "waking" -> "Waking"
            "stopped", "suspended", "sleeping" -> "Asleep"
            else -> status.replace('_', ' ').replaceFirstChar { it.uppercase() }.ifBlank { "Asleep" }
        }

    companion object {
        fun isAwakeStatus(raw: String?): Boolean {
            val norm = raw?.trim()?.lowercase(Locale.US).orEmpty()
            return norm == "running" || norm == "started"
        }
    }
}

@Serializable
data class DirectorySiwaAgent(
    @Serializable(with = FlexibleIdAsStringSerializer::class)
    val id: String = "",
    val name: String = "Agent",
    val harness: String = "other",
    val wallet: String = "",
    val lastContactAt: String? = null,
) {
    val stableId: String
        get() = id.trim().ifBlank { wallet.trim().lowercase(Locale.US) }
}

@Serializable
data class RegentsMachineDirectory(
    val privyUserId: String = "",
    val desktopActiveAtKeyboard: Boolean = false,
    val cloakDesktops: List<CloakDirectoryDesktop> = emptyList(),
    val cloudSprites: List<CloudSpriteMachine> = emptyList(),
    val siwaAgents: List<DirectorySiwaAgent> = emptyList(),
)

@Serializable
data class MachinePassRequest(
    val targetKind: String, // "cloak_desktop" | "cloud_sprite"
    val backgroundPoll: Boolean = false,
)

@Serializable
data class MachinePassResponse(
    val passToken: String,
    val machineId: String,
    val targetKind: String,
    val endpointUrl: String? = null,
    val status: String = "running",
    val expiresAtUnix: Long = 0L,
    val ttlSeconds: Int = 300,
)

/**
 * Enforces the Trio never-wake rule for Fly Sprites (`CloudRuntime`):
 * background refreshes MUST NEVER request a `/pass` on a sleeping Cloud Sprite (`status != "running"`).
 * Only an explicit user tap (`backgroundPoll = false`) is permitted to wake a sleeping sprite.
 */
object MachineDirectoryPolicy {
    const val TARGET_CLOAK_DESKTOP = "cloak_desktop"
    const val TARGET_CLOUD_SPRITE = "cloud_sprite"

    fun canRequestPass(
        targetKind: String,
        currentStatus: String?,
        backgroundPoll: Boolean,
    ): Boolean {
        if (!backgroundPoll) return true
        if (targetKind.equals(TARGET_CLOUD_SPRITE, ignoreCase = true)) {
            return CloudSpriteMachine.isAwakeStatus(currentStatus)
        }
        return true
    }
}

// MARK: - Unified Trio Inbox (`GET /mobile/inbox`, `POST /mobile/inbox/:id/ack`)

@Serializable
data class UnifiedInboxItem(
    @Serializable(with = FlexibleIdAsStringSerializer::class)
    val id: String,
    val kind: String, // "cloak_approval" | "siwa_payment_request" | "keyfleet_routine" | "techtree_routine"
    val approvalKind: String? = null,
    val externalId: String? = null,
    val machineId: String? = null,
    val machineName: String? = null,
    val title: String,
    val summary: String = "",
    val status: String = "pending", // "pending" | "approved" | "rejected" | "acknowledged" | "expired"
    val pushSuppressedReason: String? = null,
    val createdAt: String = "",
    val expiresAt: String? = null,
    val updatedAt: String? = null,
    val desktopActiveAtKeyboard: Boolean? = null,
) {
    val isCloakApproval: Boolean
        get() = kind.equals("cloak_approval", ignoreCase = true)

    val isSiwaPaymentRequest: Boolean
        get() = kind.equals("siwa_payment_request", ignoreCase = true)

    val isKeyfleetRoutine: Boolean
        get() = kind.equals("keyfleet_routine", ignoreCase = true)

    val isTechtreeRoutine: Boolean
        get() = kind.equals("techtree_routine", ignoreCase = true)

    val isRoutine: Boolean
        get() = isKeyfleetRoutine || isTechtreeRoutine

    val resolvedApprovalKind: CloakRemoteApprovalKind?
        get() = approvalKind?.takeIf { it.isNotBlank() }?.let { CloakRemoteApprovalKind.parse(it) }

    val kindLabel: String
        get() = when {
            isCloakApproval -> resolvedApprovalKind?.label ?: "Cloak Approval"
            isSiwaPaymentRequest -> "SIWA Payment"
            isKeyfleetRoutine -> "Keyfleet Routine"
            isTechtreeRoutine -> "Techtree Routine"
            else -> kind.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }

    fun isExpired(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (status.equals("expired", ignoreCase = true)) return true
        val expMs = expiresAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return false
        return expMs <= nowEpochMs
    }

    fun isPending(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        status.equals("pending", ignoreCase = true) && !isExpired(nowEpochMs)
}

@Serializable
data class UnifiedInboxResponse(
    val desktopActiveAtKeyboard: Boolean = false,
    val items: List<UnifiedInboxItem> = emptyList(),
)

@Serializable
data class UnifiedInboxAckRequest(
    val status: String, // "approved" | "rejected" | "acknowledged"
)

@Serializable
data class UnifiedInboxAckResponse(
    val item: UnifiedInboxItem,
)

// MARK: - Unified Privy Mobile Wallet Registration (`POST /mobile/account/wallet`)

@Serializable
data class RegisterMobileWalletRequest(
    val address: String,
    val kind: String = "embedded",
    val label: String = "Android Embedded Wallet",
    val platform: String = "android",
    val chainId: Int = BaseChain.CHAIN_ID.toInt(),
)
