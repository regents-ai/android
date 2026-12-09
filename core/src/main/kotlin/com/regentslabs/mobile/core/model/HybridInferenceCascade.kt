package com.regentslabs.mobile.core.model

import kotlinx.serialization.Serializable

/**
 * Execution tiers evaluated by the Automatic Hybrid Inference Cascade:
 * `Cloak Mesh Desktop/GPU Rig (LAN -> Tailscale) -> On-Device LiteRT-LM -> Privacy-Shielded Cloud`.
 */
@Serializable
enum class HybridRouteTier(
    val label: String,
    val inferenceRoute: InferenceRoute,
) {
    CLOAK_MESH_LAN("Cloak Mesh (LAN)", InferenceRoute.CLOAK_DESKTOP),
    CLOAK_MESH_TAILSCALE("Cloak Mesh (Tailscale)", InferenceRoute.CLOAK_DESKTOP),
    ON_DEVICE_LITERT("On-Device LiteRT-LM", InferenceRoute.ON_DEVICE),
    CLOUD_SHIELDED("Privacy-Shielded Cloud", InferenceRoute.VENICE_TEE),
}

data class HybridCascadeInput(
    val preferredRoute: InferenceRoute,
    val policy: AllowedConnectionsPolicy,
    val hasPairedCloak: Boolean,
    val cloakConfirmed: Boolean,
    val cloakHasLanEndpoint: Boolean,
    val cloakHasTailscaleEndpoint: Boolean,
    val onDeviceWeightsInstalled: Boolean,
    val onDeviceLoadGateClear: Boolean,
    val veniceConfigured: Boolean = false,
    val boundlessConfigured: Boolean = false,
    val preferredCloudRoute: InferenceRoute = InferenceRoute.VENICE_TEE,
    val allowCloudEscalation: Boolean = false,
    val isInternetOnline: Boolean = true,
    val isLocalWiFiAvailable: Boolean = true,
) {
    val canUseOnDeviceLiteRt: Boolean
        get() = onDeviceWeightsInstalled && onDeviceLoadGateClear

    val canUseCloakLan: Boolean
        get() = hasPairedCloak && cloakConfirmed && cloakHasLanEndpoint && isLocalWiFiAvailable

    val canUseCloakTailscale: Boolean
        get() = hasPairedCloak &&
            cloakConfirmed &&
            cloakHasTailscaleEndpoint &&
            isInternetOnline &&
            policy == AllowedConnectionsPolicy.CLOUD_ALLOWED
}

data class HybridCascadePlan(
    val steps: List<HybridRouteTier>,
    val allowTailscale: Boolean,
    val allowsCloud: Boolean,
    val cloudEscalationRoute: InferenceRoute?,
    val summary: String,
) {
    val primary: HybridRouteTier?
        get() = steps.firstOrNull()
}

/**
 * Pure, deterministic route planner for Regents Android 3.0 Automatic Hybrid Inference Cascade:
 * - Strictly honors [AllowedConnectionsPolicy.LOCAL_ONLY]: LAN-only Cloak Desktop + On-Device LiteRT-LM,
 *   zero Tailscale and zero cloud escalation.
 * - Honors live offline / Wi-Fi posture (matching iOS Build 23 `CloakHybridCascadePlanner`): skips LAN probes
 *   when Wi-Fi is unavailable, skips Tailscale and cloud escalation when offline.
 */
object HybridInferenceCascade {

    fun resolve(input: HybridCascadeInput): HybridCascadePlan {
        val localOnly = input.policy == AllowedConnectionsPolicy.LOCAL_ONLY
        val allowTailscale = !localOnly && input.isInternetOnline
        val allowsCloud = !localOnly && input.isInternetOnline
        val resolvedCloudRoute = if (allowsCloud) {
            when {
                input.preferredRoute.isCloud -> input.preferredRoute
                input.preferredCloudRoute.isCloud && (input.veniceConfigured || input.preferredCloudRoute == InferenceRoute.BOUNDLESS_MPP) ->
                    input.preferredCloudRoute
                input.veniceConfigured -> InferenceRoute.VENICE_TEE
                input.boundlessConfigured -> InferenceRoute.BOUNDLESS_MPP
                else -> InferenceRoute.VENICE_TEE
            }
        } else {
            null
        }

        val steps = mutableListOf<HybridRouteTier>()

        if (localOnly || !input.isInternetOnline) {
            when (input.preferredRoute) {
                InferenceRoute.ON_DEVICE -> {
                    if (input.canUseOnDeviceLiteRt) {
                        steps += HybridRouteTier.ON_DEVICE_LITERT
                        if (input.canUseCloakLan) steps += HybridRouteTier.CLOAK_MESH_LAN
                    } else {
                        if (input.canUseCloakLan) steps += HybridRouteTier.CLOAK_MESH_LAN
                        steps += HybridRouteTier.ON_DEVICE_LITERT
                    }
                }
                else -> {
                    // CLOAK_DESKTOP (or stale cloud preference offline / under LOCAL_ONLY): LAN desktop -> On-Device LiteRT-LM
                    if (input.canUseCloakLan) steps += HybridRouteTier.CLOAK_MESH_LAN
                    steps += HybridRouteTier.ON_DEVICE_LITERT
                }
            }
        } else {
            // Local routes (ON_DEVICE / CLOAK_DESKTOP) NEVER silently escalate to paid/remote cloud unless
            // the caller explicitly opts in via allowCloudEscalation = true (user-confirmed cloud hand-off).
            val canEscalateToCloud = input.allowCloudEscalation && (input.veniceConfigured || input.boundlessConfigured)
            when {
                input.preferredRoute.isCloud -> {
                    steps += HybridRouteTier.CLOUD_SHIELDED
                }
                input.preferredRoute == InferenceRoute.CLOAK_DESKTOP -> {
                    if (input.canUseCloakLan) steps += HybridRouteTier.CLOAK_MESH_LAN
                    if (input.canUseCloakTailscale) steps += HybridRouteTier.CLOAK_MESH_TAILSCALE
                    if (input.canUseOnDeviceLiteRt) {
                        steps += HybridRouteTier.ON_DEVICE_LITERT
                    } else {
                        if (canEscalateToCloud) steps += HybridRouteTier.CLOUD_SHIELDED
                        steps += HybridRouteTier.ON_DEVICE_LITERT
                    }
                }
                input.preferredRoute == InferenceRoute.ON_DEVICE -> {
                    if (input.canUseOnDeviceLiteRt) {
                        steps += HybridRouteTier.ON_DEVICE_LITERT
                        if (input.canUseCloakLan) steps += HybridRouteTier.CLOAK_MESH_LAN
                        if (input.canUseCloakTailscale) steps += HybridRouteTier.CLOAK_MESH_TAILSCALE
                    } else {
                        if (input.canUseCloakLan) steps += HybridRouteTier.CLOAK_MESH_LAN
                        if (input.canUseCloakTailscale) steps += HybridRouteTier.CLOAK_MESH_TAILSCALE
                        if (canEscalateToCloud) steps += HybridRouteTier.CLOUD_SHIELDED
                        steps += HybridRouteTier.ON_DEVICE_LITERT
                    }
                }
            }
        }

        val summary = steps.joinToString(" → ") { it.label }
        return HybridCascadePlan(
            steps = steps.distinct(),
            allowTailscale = allowTailscale,
            allowsCloud = allowsCloud,
            cloudEscalationRoute = resolvedCloudRoute,
            summary = summary,
        )
    }
}
