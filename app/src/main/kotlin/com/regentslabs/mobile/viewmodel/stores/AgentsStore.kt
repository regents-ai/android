package com.regentslabs.mobile.viewmodel.stores

import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.PairingCodeIssued
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.WritingModelOrder
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/**
 * Owns paired SIWA agents, pairing code generation/confirmation, pause/removal, and
 * Techtree writing model orders (mirroring iOS `AgentsStore.swift`).
 */
class AgentsStore(
    private val host: RegentsStoreHost,
    private val onSaveSpendPolicy: (RegentSpendPolicy) -> Unit,
) {
    fun generateAgentPairingCode(name: String, kind: AgentKind) {
        host.scope.launch {
            host.updateState { it.copy(isSubmittingAction = true) }
            val record = if (host.state.isPreviewSession) {
                val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
                val code = (1..8).map { chars.random() }.joinToString("")
                PairingCodeIssued(
                    code = "${code.take(4)}-${code.drop(4)}",
                    expiresAt = Instant.now().plusSeconds(600).toString(),
                    name = name.ifBlank { kind.displayName },
                    kind = kind.wire,
                )
            } else {
                val issued = runCatching { host.container.apiClient.createPairingCode(name, kind) }.getOrElse {
                    host.updateState { s -> s.copy(isSubmittingAction = false) }
                    host.postSnackbar("Could not create pairing code: ${it.message}")
                    return@launch
                }
                // Live server omits `name` and `kind` from POST /mobile/agents/pairing-codes — preserve user input locally.
                issued.copy(
                    name = issued.name.ifBlank { name.ifBlank { kind.displayName } },
                    kind = issued.kind.ifBlank { kind.wire },
                )
            }
            host.updateState { it.copy(isSubmittingAction = false, generatedPairingCode = record) }
        }
    }

    fun confirmAgentPairingCode(code: String) {
        host.scope.launch {
            host.updateState { it.copy(isSubmittingAction = true) }
            val agent = if (host.state.isPreviewSession) {
                AgentRecord(
                    id = "ag_${System.currentTimeMillis()}",
                    name = "Agent $code",
                    kind = "muse",
                    walletAddress = "0x5555555555555555555555555555555555555555",
                    trust = "paired",
                    addedAt = Instant.now().toString(),
                )
            } else {
                runCatching { host.container.apiClient.confirmPairing(code) }.getOrElse {
                    host.updateState { s -> s.copy(isSubmittingAction = false) }
                    host.postSnackbar("Agent pairing failed: ${it.message}")
                    return@launch
                }
            }
            host.updateState { state ->
                state.copy(
                    isSubmittingAction = false,
                    activeModal = null,
                    agents = listOf(agent) + state.agents.filterNot { it.id == agent.id },
                )
            }
            host.postSnackbar("Paired ${agent.name}")
        }
    }

    fun toggleAgentPause(agent: AgentRecord) {
        val current = host.state.agentPolicies[agent.id]
            ?: host.state.globalSpendPolicy.copy(subjectId = agent.id, subjectName = agent.name)
        onSaveSpendPolicy(current.copy(isPaused = !current.isPaused))
    }

    fun deleteAgent(agent: AgentRecord) {
        host.scope.launch {
            if (!host.state.isPreviewSession) {
                runCatching { host.container.apiClient.removeAgent(agent.id) }
            }
            host.updateState { state -> state.copy(agents = state.agents.filterNot { it.id == agent.id }) }
            host.postSnackbar("Removed ${agent.name}")
        }
    }

    fun refreshWritingOrders() {
        host.scope.launch {
            if (host.state.isPreviewSession) return@launch
            runCatching { host.container.apiClient.listWritingOrders() }
                .onSuccess { orders -> host.updateState { it.copy(writingOrders = orders) } }
                .onFailure { host.postSnackbar("Could not fetch writing orders: ${it.message}") }
        }
    }

    fun createWritingModelDraft() {
        host.scope.launch {
            host.updateState { it.copy(isSubmittingAction = true) }
            val created = if (host.state.isPreviewSession) {
                val id = UUID.randomUUID().toString()
                WritingModelOrder(
                    id = id,
                    handle = "@regent",
                    product = WritingModelOrder.TWEET_WRITER_PRODUCT,
                    stage = "needsExamples",
                    quote = WritingModelOrder.Quote(
                        totalMinor = 1500,
                        currency = "USD",
                        expiresAt = Instant.now().plusSeconds(3600).toString(),
                    ),
                    websiteURL = "https://regents.sh/techtree/account/orders/$id",
                )
            } else {
                runCatching { host.container.apiClient.createWritingOrder() }.getOrElse {
                    host.updateState { s -> s.copy(isSubmittingAction = false) }
                    host.postSnackbar("Order failed: ${it.message}")
                    return@launch
                }
            }
            host.updateState { state ->
                state.copy(isSubmittingAction = false, writingOrders = listOf(created) + state.writingOrders)
            }
            host.postSnackbar("Created Techtree writing model draft")
        }
    }
}
