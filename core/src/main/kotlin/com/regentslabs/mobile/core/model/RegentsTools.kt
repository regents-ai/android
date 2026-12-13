package com.regentslabs.mobile.core.model

/**
 * The 4 first-party Regents on-device chat tools mirroring Regents iOS 3.0.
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
        description = "Checks waiting USDC payment approvals awaiting your sign-off.",
    ),
    SPEND_POLICY(
        toolName = "spend_policy_summary",
        displayTitle = "Spend Policy",
        description = "Summarizes daily auto-approve and biometric USDC guardrails.",
    ),
}

data class RegentsToolContextSnapshot(
    val smartAccountAddress: String?,
    val smartAccountUsdc: BaseUSDC,
    val connectedVaults: List<WalletSummaryItem>,
    val agents: List<AgentRecord>,
    val pendingRequests: List<PaymentRequestRecord>,
    val spendPolicy: RegentSpendPolicy,
    val hideBalances: Boolean = false,
)

object RegentsToolExecutor {
    private val balanceTerms = Regex("""\b(balances?|usdc|wallets?|how\s+much|funds|vaults?)\b""")
    private val agentTerms = Regex("""\b(agents?|siwa|paired|bots?)\b""")
    private val requestTerms = Regex("""\b(requests?|approve|approvals?|pending|invoices?|pay|payments?)\b""")
    private val policyTerms = Regex("""\b(limits?|polic(?:y|ies)|spend|spending|caps?|budgets?)\b""")

    fun byToolName(name: String): RegentsToolKind? =
        RegentsToolKind.entries.firstOrNull { it.toolName.equals(name.trim(), ignoreCase = true) }

    fun executeByName(
        name: String,
        snapshot: RegentsToolContextSnapshot,
    ): ToolCallTrace {
        val kind = byToolName(name)
            ?: return ToolCallTrace(
                id = "tool_unknown_${System.currentTimeMillis()}",
                toolName = name,
                argumentsSummary = "{}",
                resultSummary = "Tool '$name' is not available on this device.",
                succeeded = false,
                durationMs = 1L,
            )
        return execute(kind, snapshot)
    }

    fun detectRelevantTools(prompt: String): List<RegentsToolKind> {
        val lower = prompt.lowercase().replace('_', ' ')
        val matched = mutableListOf<RegentsToolKind>()
        if (balanceTerms.containsMatchIn(lower)) {
            matched += RegentsToolKind.WALLET_BALANCE
        }
        if (agentTerms.containsMatchIn(lower)) {
            matched += RegentsToolKind.LIST_AGENTS
        }
        if (requestTerms.containsMatchIn(lower)) {
            matched += RegentsToolKind.PENDING_REQUESTS
        }
        if (policyTerms.containsMatchIn(lower)) {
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
                    "Balances hidden while Balance Privacy Shield is active (${snapshot.connectedVaults.size} connected vault(s))."
                } else {
                    val primary = snapshot.smartAccountUsdc.formattedWithTicker()
                    val vaultsTotal = snapshot.connectedVaults.fold(BaseUSDC.ZERO) { acc, item -> acc.saturatingPlus(item.usdc) }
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
                val waiting = snapshot.pendingRequests.filter { it.isWaiting }
                if (waiting.isEmpty()) {
                    "No waiting USDC payment requests."
                } else {
                    val preview = waiting.take(3).joinToString("; ") { req ->
                        val amt = if (snapshot.hideBalances) "hidden" else req.parsedAmount.formattedDollars()
                        "${req.agentName} → $amt (${req.effectiveNote.ifBlank { "no note" }})"
                    }
                    "${waiting.size} waiting request(s): $preview."
                }
            }

            RegentsToolKind.SPEND_POLICY -> snapshot.spendPolicy.humanRuleSummary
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
