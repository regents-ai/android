package com.regentslabs.mobile.core.model

/**
 * The 4 first-party Regents on-device chat tools mirroring Regents iOS 3.0.
 * Tools run locally against live Regents state and return redacted, human-readable context
 * without exposing raw secrets.
 */
enum class RegentsToolKind(
    val toolName: String,
    val displayTitle: String,
    val description: String,
) {
    WALLET_BALANCE(
        toolName = "wallet_balance",
        displayTitle = "Wallet Balance",
        description = "Reads active smart account and connected vault Base USDC balances.",
    ),
    LIST_AGENTS(
        toolName = "list_agents",
        displayTitle = "Paired Agents",
        description = "Lists paired SIWA agents, trust state, and today's USDC spend.",
    ),
    PENDING_REQUESTS(
        toolName = "pending_payment_requests",
        displayTitle = "Pending Requests",
        description = "Checks pending USDC payment approvals awaiting your sign-off.",
    ),
    SPEND_POLICY(
        toolName = "spend_policy_summary",
        displayTitle = "Spend Policy",
        description = "Summarizes per-transaction, daily, and biometric USDC limits.",
    ),
}

data class RegentsToolContextSnapshot(
    val smartAccountAddress: String?,
    val smartAccountUsdc: BaseUSDC,
    val connectedVaults: List<WalletSummaryItem>,
    val agents: List<AgentRecord>,
    val pendingRequests: List<PaymentRequestRecord>,
    val spendPolicy: SpendPolicy,
    val hideBalances: Boolean = false,
)

object RegentsToolExecutor {

    /**
     * Detects relevant local Regents tools from a user prompt and produces traceable local tool summaries.
     */
    fun detectRelevantTools(prompt: String): List<RegentsToolKind> {
        val lower = prompt.lowercase()
        val matched = mutableListOf<RegentsToolKind>()
        if (listOf("balance", "usdc", "wallet", "how much", "funds", "vault").any { it in lower }) {
            matched += RegentsToolKind.WALLET_BALANCE
        }
        if (listOf("agent", "siwa", "paired", "bot").any { it in lower }) {
            matched += RegentsToolKind.LIST_AGENTS
        }
        if (listOf("request", "approve", "approval", "pending", "invoice", "pay").any { it in lower }) {
            matched += RegentsToolKind.PENDING_REQUESTS
        }
        if (listOf("limit", "policy", "spend", "cap", "budget").any { it in lower }) {
            matched += RegentsToolKind.SPEND_POLICY
        }
        return matched
    }

    fun execute(
        tool: RegentsToolKind,
        snapshot: RegentsToolContextSnapshot,
    ): ToolCallTrace {
        val start = System.currentTimeMillis()
        val summary = when (tool) {
            RegentsToolKind.WALLET_BALANCE -> {
                if (snapshot.hideBalances) {
                    "Balances hidden while Discreet/Strict privacy mode is active (${snapshot.connectedVaults.size} connected vault(s))."
                } else {
                    val primary = snapshot.smartAccountUsdc.formattedWithTicker()
                    val vaultsTotal = snapshot.connectedVaults.fold(BaseUSDC.ZERO) { acc, item -> acc + item.usdc }
                    val acct = EvmAddress.parse(snapshot.smartAccountAddress)?.shortened ?: "not provisioned"
                    "Smart account ($acct): $primary on Base. Connected vaults (${snapshot.connectedVaults.size}): ${vaultsTotal.formattedWithTicker()}."
                }
            }

            RegentsToolKind.LIST_AGENTS -> {
                if (snapshot.agents.isEmpty()) {
                    "No paired agents yet."
                } else {
                    val items = snapshot.agents.take(5).joinToString("; ") { agent ->
                        val spent = if (snapshot.hideBalances) "hidden" else agent.spentToday.formattedDollars()
                        "${agent.name} (${agent.effectiveTrustLabel}, spent today: $spent)"
                    }
                    "${snapshot.agents.size} agent(s): $items."
                }
            }

            RegentsToolKind.PENDING_REQUESTS -> {
                val pending = snapshot.pendingRequests.filter { it.isPending }
                if (pending.isEmpty()) {
                    "No pending USDC payment requests."
                } else {
                    val preview = pending.take(3).joinToString("; ") { req ->
                        val amt = if (snapshot.hideBalances) "hidden" else req.amount.formattedDollars()
                        "${req.agentName} → $amt (${req.memo.ifBlank { "no memo" }})"
                    }
                    "${pending.size} pending request(s): $preview."
                }
            }

            RegentsToolKind.SPEND_POLICY -> {
                val p = snapshot.spendPolicy
                if (!p.enabled) {
                    "Autonomous agent spending is currently paused."
                } else {
                    "Per-tx cap ${p.perTxLimit.formattedDollars()}, daily cap ${p.dailyLimit.formattedDollars()}, weekly cap ${p.weeklyLimit.formattedDollars()}, biometric required above ${p.biometricThreshold.formattedDollars()}."
                }
            }
        }
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        return ToolCallTrace(
            id = "tool_${tool.toolName}_$start",
            toolName = tool.toolName,
            argumentsSummary = "{}",
            resultSummary = summary,
            succeeded = true,
            durationMs = elapsed,
        )
    }
}
