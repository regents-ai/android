package com.regentslabs.mobile.viewmodel.stores

import android.app.Activity
import androidx.fragment.app.FragmentActivity
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakRefillTarget
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.OfflineWalletSnapshot
import com.regentslabs.mobile.core.model.PaymentRequestRecord
import com.regentslabs.mobile.core.model.PreparedUsdcTransfer
import com.regentslabs.mobile.core.model.RampAmountSide
import com.regentslabs.mobile.core.model.RampDirection
import com.regentslabs.mobile.core.model.RampMethod
import com.regentslabs.mobile.core.model.RampTransaction
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyMode
import com.regentslabs.mobile.core.model.SpendPolicyDecision
import com.regentslabs.mobile.core.model.UnifiedActivityExporter
import com.regentslabs.mobile.core.model.UnifiedActivityItem
import com.regentslabs.mobile.core.model.UnifiedInboxItem
import com.regentslabs.mobile.core.model.VeniceAccountBalance
import com.regentslabs.mobile.core.model.WalletSummaryItem
import com.regentslabs.mobile.data.auth.PrivyAuthManager
import com.regentslabs.mobile.data.auth.RegentsAuthStatus
import com.regentslabs.mobile.data.local.RampSubmissionEntity
import com.regentslabs.mobile.data.local.RampSubmissionPayload
import com.regentslabs.mobile.data.security.BiometricGate
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.RegentTransferMode
import com.regentslabs.mobile.viewmodel.RegentsUiEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.time.Instant
import java.util.Locale
import java.util.UUID

/**
 * Owns Privy/local auth sessions, biometric app lock, Base USDC smart account & linked vaults,
 * unified activity ledger, Coinbase hosted ramps, Venice x402 EIP-3009 top-ups, spend guardrails,
 * and agent payment request execution (mirroring iOS `WalletStore.swift`).
 */
class WalletStore(
    private val host: RegentsStoreHost,
    private val onStopActiveJobsForSignOut: () -> Unit,
    private val onRefreshCloak: (CloakPairedDevice) -> Unit,
    private val onAppUnlocked: () -> Unit = {},
) {
    private var lastBackgroundTimestampMs: Long = 0L
    // Cash-out only: one run per cash-out start or sale while the server keeps one transfer per sale.
    private val inFlightActionKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val pendingPayments = PendingPaymentLedger()
    // T6: Track broadcast cash-out hashes whose server recording failed so refresh never re-offers "Sign & Send".
    private val pendingRampConfirmations = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var syncedEmbeddedWalletKey: String? = null

    // --- App Lock ---

    fun onAppBackgrounded() {
        lastBackgroundTimestampMs = System.currentTimeMillis()
    }

    fun onAppForegrounded() {
        val bgTimestamp = lastBackgroundTimestampMs
        lastBackgroundTimestampMs = 0L
        val prefs = host.state.preferences
        val lockRequired = prefs.biometricAppLockEnabled ||
            prefs.privacyState.isMasterEnabled ||
            prefs.privacyState.appSwitcherCurtain
        val canAuth = BiometricGate.isAvailable(host.container.application)
        if (!canAuth) {
            // If the user removed their device screen lock while locked, do not permanently trap them.
            if (host.state.isAppLocked) {
                host.updateState { it.copy(isAppLocked = false) }
            }
            return
        }
        if (!lockRequired || bgTimestamp == 0L) return
        val elapsed = System.currentTimeMillis() - bgTimestamp
        if (elapsed >= RegentUniversalPrivacyMode.BACKGROUND_LOCK_GRACE_MS) {
            host.updateState { it.copy(isAppLocked = true) }
        }
    }

    fun unlockAppWithBiometrics(activity: FragmentActivity?) {
        host.scope.launch {
            when (val res = BiometricGate.authenticate(activity, "Unlock Regents", "Confirm identity to continue")) {
                BiometricGate.Result.Authenticated -> {
                    lastBackgroundTimestampMs = 0L
                    host.updateState { it.copy(isAppLocked = false) }
                    onAppUnlocked()
                }
                BiometricGate.Result.Cancelled -> Unit
                is BiometricGate.Result.Unavailable -> host.postSnackbar("Device authentication unavailable: ${res.reason}")
                is BiometricGate.Result.Failed -> host.postSnackbar(res.message)
            }
        }
    }

    // --- Authentication ---

    fun signInWithPasskey(activity: Activity?) {
        host.scope.launch {
            host.updateState { it.copy(authBusy = true, authError = null) }
            host.container.authManager.loginWithPasskey(activity).onFailure { err ->
                host.updateState { it.copy(authBusy = false, authError = err.message ?: "Passkey sign-in failed.") }
            }
        }
    }

    fun signInWithGoogle() {
        host.scope.launch {
            host.updateState { it.copy(authBusy = true, authError = null) }
            host.container.authManager.loginWithGoogle().onFailure { err ->
                host.updateState { it.copy(authBusy = false, authError = err.message ?: "Google sign-in failed.") }
            }
        }
    }

    fun sendEmailOtp(email: String) {
        host.scope.launch {
            host.updateState { it.copy(authBusy = true, authError = null) }
            host.container.authManager.sendEmailOtp(email)
                .onSuccess { host.updateState { it.copy(authBusy = false, otpSentTarget = email) } }
                .onFailure { err -> host.updateState { it.copy(authBusy = false, authError = err.message) } }
        }
    }

    fun verifyEmailOtp(email: String, code: String) {
        host.scope.launch {
            host.updateState { it.copy(authBusy = true, authError = null) }
            host.container.authManager.verifyEmailOtp(email, code)
                .onSuccess { host.updateState { it.copy(otpSentTarget = null, authError = null) } }
                .onFailure { err -> host.updateState { it.copy(authBusy = false, authError = err.message) } }
        }
    }

    fun sendSmsOtp(phone: String) {
        host.scope.launch {
            host.updateState { it.copy(authBusy = true, authError = null) }
            host.container.authManager.sendSmsOtp(phone)
                .onSuccess { host.updateState { it.copy(authBusy = false, otpSentTarget = phone) } }
                .onFailure { err -> host.updateState { it.copy(authBusy = false, authError = err.message) } }
        }
    }

    fun verifySmsOtp(phone: String, code: String) {
        host.scope.launch {
            host.updateState { it.copy(authBusy = true, authError = null) }
            host.container.authManager.verifySmsOtp(phone, code)
                .onSuccess { host.updateState { it.copy(otpSentTarget = null, authError = null) } }
                .onFailure { err -> host.updateState { it.copy(authBusy = false, authError = err.message) } }
        }
    }

    fun resetOtpFlow() {
        host.updateState { it.copy(otpSentTarget = null, authError = null) }
    }

    fun startLocalWorkspaceSession() {
        host.scope.launch { host.container.authManager.startLocalWorkspaceSession() }
    }

    fun signOut() {
        host.scope.launch {
            onStopActiveJobsForSignOut()
            syncedEmbeddedWalletKey = null
            host.container.speechController.stop()
            host.container.secureVaultStore.removeSecret(SecureVaultStore.KEY_OFFLINE_WALLET_SNAPSHOT)
            host.container.authManager.signOut()
            host.updateState {
                it.copy(
                    activeModal = null,
                    isAppLocked = false,
                    otpSentTarget = null,
                    authError = null,
                    smartAccountAddress = null,
                    smartAccountUsdc = BaseUSDC.ZERO,
                    connectedVaults = emptyList(),
                    serverAccount = null,
                    walletSnapshotCachedAtMs = null,
                    agents = emptyList(),
                    paymentRequests = emptyList(),
                    activityFeed = emptyList(),
                    rampSessions = emptyList(),
                    veniceBalance = null,
                    globalSpendPolicy = null,
                    agentPolicies = emptyMap(),
                    machineDirectory = null,
                    wakingMachineId = null,
                    unifiedInbox = emptyList(),
                    inboxDesktopActiveAtKeyboard = false,
                )
            }
            host.syncHomeScreenWidget()
        }
    }

    suspend fun hydrateOfflineSnapshot() {
        if (host.state.isPreviewSession) return
        val raw = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_OFFLINE_WALLET_SNAPSHOT) ?: return
        val snapshot = withContext(Dispatchers.Default) {
            runCatching { host.json.decodeFromString<OfflineWalletSnapshot>(raw) }.getOrNull()
        } ?: return
        host.updateState { state ->
            if (state.smartAccountUsdc.isPositive || state.activityFeed.isNotEmpty() || state.agents.isNotEmpty()) {
                state.copy(walletSnapshotCachedAtMs = state.walletSnapshotCachedAtMs ?: snapshot.cachedAtEpochMs)
            } else {
                state.copy(
                    smartAccountAddress = state.smartAccountAddress ?: snapshot.smartAccountAddress,
                    smartAccountUsdc = snapshot.smartAccountUsdc,
                    connectedVaults = snapshot.connectedVaults,
                    agents = snapshot.agents,
                    paymentRequests = snapshot.paymentRequests,
                    activityFeed = snapshot.activityFeed,
                    veniceBalance = state.veniceBalance ?: snapshot.veniceBalance,
                    walletSnapshotCachedAtMs = snapshot.cachedAtEpochMs,
                )
            }
        }
    }

    private suspend fun persistOfflineSnapshot() {
        val state = host.state
        if (state.isPreviewSession || !state.isSignedIn) return
        val now = System.currentTimeMillis()
        val snapshot = OfflineWalletSnapshot(
            smartAccountAddress = state.smartAccountAddress,
            smartAccountUsdcMicroUnits = state.smartAccountUsdc.microUnits,
            connectedVaults = state.connectedVaults,
            agents = state.agents,
            paymentRequests = state.paymentRequests,
            activityFeed = state.activityFeed.take(40),
            veniceBalance = state.veniceBalance,
            cachedAtEpochMs = now,
        )
        val encoded = withContext(Dispatchers.Default) {
            runCatching { host.json.encodeToString(snapshot) }.getOrNull()
        } ?: return
        runCatching {
            host.container.secureVaultStore.putSecret(SecureVaultStore.KEY_OFFLINE_WALLET_SNAPSHOT, encoded)
            host.updateState { it.copy(walletSnapshotCachedAtMs = now) }
        }
    }

    // --- Workspace Preview & Live Synchronization ---

    fun seedLocalPreviewStateIfEmpty() {
        host.updateState { state ->
            if (state.agents.isNotEmpty() || state.smartAccountUsdc.isPositive) return@updateState state
            val smartAcct = state.smartAccountAddress ?: PrivyAuthManager.LOCAL_PREVIEW_SMART_ACCOUNT
            state.copy(
                smartAccountAddress = smartAcct,
                smartAccountUsdc = BaseUSDC(125_500_000L),
                connectedVaults = listOf(
                    WalletSummaryItem(
                        address = "0x24b45721C7E26F539A2A0047a7401B5f6d89A120",
                        label = "Operating Vault",
                        kind = "external",
                        usdcMicroUnits = 480_000_000L,
                        isConnectedVault = true,
                        source = "external",
                    ),
                ),
                agents = listOf(
                    AgentRecord(
                        id = "agent_muse_local",
                        name = "Muse Scout",
                        kind = "muse",
                        walletAddress = "0x9A8f214bC89E11223344556677889900AaBbCcDd",
                        trust = "paired",
                        addedAt = Instant.now().toString(),
                        usdcBalance = "18.75",
                    ),
                ),
                agentPolicies = mapOf(
                    "agent_muse_local" to RegentSpendPolicy(
                        subjectId = "agent_muse_local",
                        subjectName = "Muse Scout",
                        dailyAutoApproveLimitMicroUsdc = 25_000_000L,
                        biometricThresholdMicroUsdc = 10_000_000L,
                        spentTodayMicroUsdc = 6_250_000L,
                    )
                ),
                paymentRequests = listOf(
                    PaymentRequestRecord(
                        id = "req_preview_1",
                        agentId = "agent_muse_local",
                        agentName = "Muse Scout",
                        agentWallet = "0x9A8f214bC89E11223344556677889900AaBbCcDd",
                        to = "0x4B20993Bc481177ec7E8f571ceCaE8A9e22C02db",
                        recipientLabel = "Venice Compute Gateway",
                        amount = "12.50",
                        amountRaw = "12500000",
                        note = "Top up private TEE batch inference quota",
                        createdAt = Instant.now().toString(),
                        status = "waiting",
                    ),
                ),
                activityFeed = listOf(
                    UnifiedActivityItem(
                        id = "act_1",
                        kind = "onramp",
                        title = "Coinbase Base Deposit",
                        subtitle = "Google Pay · Instant",
                        status = "complete",
                        direction = "in",
                        amountUSDC = "150.00",
                        amountMicroUSDC = 150_000_000L,
                        timestamp = Instant.now().toString(),
                    ),
                    UnifiedActivityItem(
                        id = "act_2",
                        kind = "refill",
                        title = "Venice x402 Credits",
                        subtitle = "EIP-3009 Base USDC authorization",
                        status = "complete",
                        direction = "out",
                        amountUSDC = "10.00",
                        amountMicroUSDC = 10_000_000L,
                        timestamp = Instant.now().minusSeconds(3600).toString(),
                    ),
                ),
                veniceBalance = VeniceAccountBalance(usd = 9.42, diem = null, canSpend = true),
            )
        }
    }

    fun refreshAllLiveData() {
        if (host.state.isPreviewSession) {
            host.updateState { it.copy(telemetry = host.container.deviceTelemetry.snapshot()) }
            host.syncHomeScreenWidget()
            host.postSnackbar("Workspace balances refreshed")
            return
        }
        val netStatus = host.state.networkStatus
        if (!netStatus.isOnline) {
            host.scope.launch {
                hydrateOfflineSnapshot()
                host.updateState { it.copy(isRefreshing = false, telemetry = host.container.deviceTelemetry.snapshot()) }
                host.postSnackbar("Offline · Showing encrypted cached balances")
            }
            return
        }
        host.scope.launch {
            host.updateState { it.copy(isRefreshing = true, telemetry = host.container.deviceTelemetry.snapshot()) }
            val skipOptional = host.state.networkStatus.posture.shouldSkipOptionalBackgroundSync
            val authAccount = (host.state.authStatus as? RegentsAuthStatus.Authenticated)?.account
            // T2: Always anchor Android's active spendable address to the Privy embedded signer so the address
            // shown on Receive & balance matches the exact wallet that signs transactions.
            val embeddedAddr = host.container.authManager.embeddedWalletAddress()
                ?: EvmAddress.parse(authAccount?.activeSignerAddress)
            val currentAddr = embeddedAddr ?: EvmAddress.parse(host.state.smartAccountAddress)
            val allowRemoteCloud = host.state.preferences.privacyState.allowedConnectionsPolicy != AllowedConnectionsPolicy.LOCAL_ONLY

            // Best-effort unified Privy wallet sync: register Android's Privy Embedded EOA alongside
            // iOS's CDP Smart Account under the same privyUserId without clobbering either surface.
            if (embeddedAddr != null && allowRemoteCloud) {
                val regKey = "${authAccount?.privyUserId.orEmpty()}:${embeddedAddr.canonical}"
                if (syncedEmbeddedWalletKey != regKey) {
                    runCatching {
                        host.container.apiClient.registerMobileWallet(
                            address = embeddedAddr,
                            kind = "embedded",
                            label = "Android Embedded Wallet",
                            platform = "android",
                        )
                    }.onSuccess {
                        syncedEmbeddedWalletKey = regKey
                    }
                }
            }

            // Fan out independent backend reads in parallel (~3-4x faster on high-latency cellular links).
            coroutineScope {
                val accountAndPortfolioJob = async {
                    runCatching {
                        host.container.apiClient.fetchAccountSummary(
                            walletAddress = currentAddr,
                            walletKind = if (embeddedAddr != null) "embedded" else null,
                        )
                    }.onSuccess { account ->
                        val reconciled = account.reconcileWithAndroidSigner(
                            androidEmbeddedAddress = embeddedAddr?.value,
                            localFallback = authAccount,
                        )
                        val activeSpendable = embeddedAddr?.value ?: reconciled.resolvedSigningAddress
                        host.updateState {
                            it.copy(
                                serverAccount = reconciled,
                                // Always keep Android's active Privy Embedded EOA as signing wallet on Android.
                                smartAccountAddress = activeSpendable ?: it.smartAccountAddress,
                            )
                        }
                    }
                    val currentAccount = host.state.serverAccount ?: authAccount
                    val activeSigningAddr = embeddedAddr?.value
                        ?: currentAccount?.resolvedSigningAddress
                        ?: host.state.smartAccountAddress
                    val walletsToQuery = buildList {
                        EvmAddress.parse(activeSigningAddr)?.let { add(it) }
                        EvmAddress.parse(currentAccount?.primarySmartAccount)?.let { add(it) }
                        currentAccount?.linkedWallets?.mapNotNull { EvmAddress.parse(it.address) }?.forEach { add(it) }
                    }.distinctBy { it.canonical }

                    if (walletsToQuery.isNotEmpty()) {
                        runCatching { host.container.apiClient.fetchPortfolio(walletsToQuery) }.onSuccess { portfolio ->
                            val linkedByAddr = currentAccount?.linkedWallets.orEmpty()
                                .associateBy { it.address.trim().lowercase(Locale.US) }
                            // T2: Never promote an unrelated linked vault into the primary spendable wallet.
                            val signingHolding = activeSigningAddr?.let { target ->
                                portfolio.wallets.firstOrNull { it.walletAddress.equals(target, ignoreCase = true) }
                            } ?: if (activeSigningAddr == null) portfolio.wallets.firstOrNull() else null
                            val signingAddrCanonical = activeSigningAddr?.lowercase(Locale.US)
                                ?: signingHolding?.walletAddress?.lowercase(Locale.US)
                            val serverSmartAddr = currentAccount?.primarySmartAccount
                            val portfolioVaults = portfolio.wallets
                                .filterNot { signingAddrCanonical != null && it.walletAddress.lowercase(Locale.US) == signingAddrCanonical }
                                .map { h ->
                                    val meta = linkedByAddr[h.walletAddress.lowercase(Locale.US)]
                                    val isIosSmartAcct = serverSmartAddr != null &&
                                        h.walletAddress.equals(serverSmartAddr, ignoreCase = true) &&
                                        embeddedAddr != null &&
                                        !embeddedAddr.equalsIgnoreCase(serverSmartAddr)
                                    WalletSummaryItem(
                                        address = h.walletAddress,
                                        label = meta?.displayRoleLabel(activeSigningAddr)
                                            ?: if (isIosSmartAcct) "iOS Smart Account (CDP)" else "Linked Vault",
                                        kind = meta?.kind ?: if (isIosSmartAcct) "smart_account" else "external",
                                        usdcMicroUnits = h.usdc.microUnits,
                                        ethBalance = h.ethBalance,
                                        isPrimary = meta?.isPrimary == true,
                                        isConnectedVault = true,
                                        source = meta?.surface ?: "privy",
                                    )
                                }
                            val portfolioAddrs = portfolio.wallets.map { it.walletAddress.lowercase(Locale.US) }.toSet()
                            val extraCrossSurface = currentAccount?.linkedWallets.orEmpty()
                                .filterNot { w ->
                                    val lower = w.address.trim().lowercase(Locale.US)
                                    lower == signingAddrCanonical || lower in portfolioAddrs
                                }
                                .map { w ->
                                    WalletSummaryItem(
                                        address = w.address,
                                        label = w.displayRoleLabel(activeSigningAddr),
                                        kind = w.kind,
                                        usdcMicroUnits = 0L,
                                        isPrimary = w.isPrimary,
                                        isConnectedVault = true,
                                        source = w.surface ?: "privy",
                                    )
                                }
                            host.updateState {
                                it.copy(
                                    smartAccountAddress = activeSigningAddr ?: signingHolding?.walletAddress ?: it.smartAccountAddress,
                                    smartAccountUsdc = signingHolding?.usdc
                                        ?: if (activeSigningAddr != null) BaseUSDC.ZERO else it.smartAccountUsdc,
                                    connectedVaults = portfolioVaults + extraCrossSurface,
                                )
                            }
                        }
                    }
                }
                val directoryJob = if (allowRemoteCloud) {
                    async {
                        // Strict never-wake rule: GET /mobile/directory is read-only and NEVER wakes sleeping sprites.
                        runCatching { host.container.apiClient.fetchMachineDirectory() }.onSuccess { directory ->
                            host.updateState { it.copy(machineDirectory = directory) }
                        }
                    }
                } else null
                val inboxJob = if (allowRemoteCloud) {
                    async {
                        runCatching { host.container.apiClient.fetchUnifiedInbox(limit = 50) }.onSuccess { inbox ->
                            host.updateState {
                                it.copy(
                                    unifiedInbox = inbox.items,
                                    inboxDesktopActiveAtKeyboard = inbox.desktopActiveAtKeyboard,
                                )
                            }
                        }
                    }
                } else null
                val activityJob = async {
                    val limit = host.state.networkStatus.posture.recommendedActivityPageLimit
                    runCatching { host.container.apiClient.fetchUnifiedActivity(limit = limit) }.onSuccess { page ->
                        host.updateState { it.copy(activityFeed = page.items) }
                    }
                }
                val agentsJob = async {
                    runCatching { host.container.apiClient.listAgents() }.onSuccess { res ->
                        host.updateState { it.copy(agents = res.agents) }
                    }
                }
                val requestsJob = async {
                    // Report each of the signed-in wallet's payments the server has not taken yet, on its own,
                    // before merging the server list.
                    val payer = host.container.authManager.embeddedWalletAddress()
                    val pending = payer?.let(pendingPayments::pending).orEmpty()
                    if (pending.isNotEmpty()) {
                        val walletToken = runCatching { host.container.apiClient.createCdpToken() }.getOrNull()
                        if (!walletToken.isNullOrBlank()) {
                            pending.forEach { (txHash, reqId) ->
                                val answer = runCatching {
                                    host.container.apiClient.confirmPaymentRequestPaid(reqId, txHash, walletToken)
                                }
                                pendingPayments.settle(txHash, answer, signedIn = host.container.authManager.embeddedWalletAddress())
                            }
                        }
                    }
                    runCatching { host.container.apiClient.listPaymentRequests() }.onSuccess { reqs ->
                        val reconciled = reqs.map { r ->
                            val localHash = payer?.let { pendingPayments.newestTxHash(r.id, it) }
                            if (localHash != null && r.isWaiting) r.copy(status = "submitted", txHash = localHash) else r
                        }
                        host.updateState { it.copy(paymentRequests = reconciled) }
                    }
                }
                val policiesJob = async {
                    runCatching { host.container.apiClient.listSpendPolicies() }.onSuccess { policies ->
                        host.updateState {
                            it.copy(
                                agentPolicies = policies.associateBy { p -> p.subjectId },
                                globalSpendPolicy = policies.firstOrNull { p -> p.subjectId == "global" } ?: it.globalSpendPolicy,
                            )
                        }
                    }
                }
                val rampsJob = async {
                    // T6: Retry any pending cash-out submission hash recordings so refresh never re-offers "Sign & Send".
                    if (pendingRampConfirmations.isNotEmpty()) {
                        pendingRampConfirmations.entries.toList().forEach { (rampId, txHash) ->
                            runCatching {
                                host.container.apiClient.recordRampSubmission(rampId, txHash, txHash)
                            }.onSuccess { pendingRampConfirmations.remove(rampId) }
                        }
                    }
                    runCatching { host.container.apiClient.listRampActivity() }.onSuccess { ramps ->
                        val reconciledRamps = ramps.map { r ->
                            val localHash = pendingRampConfirmations[r.id]
                            if (localHash != null && r.transactionHash.isNullOrBlank()) {
                                r.copy(status = "submitted", userOperationHash = localHash, transactionHash = localHash)
                            } else {
                                if (!r.transactionHash.isNullOrBlank()) pendingRampConfirmations.remove(r.id)
                                r
                            }
                        }
                        host.updateState { state ->
                            val merged = if (state.activityFeed.isEmpty()) {
                                UnifiedActivityItem.mergeLocal(reconciledRamps, state.paymentRequests)
                            } else state.activityFeed
                            state.copy(rampSessions = reconciledRamps, activityFeed = merged)
                        }
                    }
                }
                val buyOptionsJob = if (!skipOptional) {
                    async {
                        runCatching { host.container.apiClient.rampOptions(RampDirection.BUY) }.onSuccess { opts ->
                            host.updateState { it.copy(buyRampOptions = opts) }
                        }
                    }
                } else null
                val sellOptionsJob = if (!skipOptional) {
                    async {
                        runCatching { host.container.apiClient.rampOptions(RampDirection.SELL) }.onSuccess { opts ->
                            host.updateState { it.copy(sellRampOptions = opts) }
                        }
                    }
                } else null

                accountAndPortfolioJob.await()
                directoryJob?.await()
                inboxJob?.await()
                activityJob.await()
                agentsJob.await()
                requestsJob.await()
                policiesJob.await()
                rampsJob.await()
                buyOptionsJob?.await()
                sellOptionsJob?.await()
            }

            refreshCloudStatus()
            host.state.preferences.pairedCloakDevice?.let { onRefreshCloak(it) }
            persistOfflineSnapshot()
            host.updateState { it.copy(isRefreshing = false) }
            host.syncHomeScreenWidget()
            val pending = host.state.pendingApprovalsCount
            // Suppress phone notifications while user is actively typing on Cloak Desktop.
            if (pending > 0 && !host.state.isDesktopActiveAtKeyboard) {
                host.container.notificationCoordinator.notifyPendingApprovals(pending, "Review pending USDC & Cloak actions.")
            }
        }
    }

    fun ackInboxItem(item: UnifiedInboxItem, status: String = "acknowledged") {
        host.scope.launch {
            val updated = if (host.state.isPreviewSession) {
                item.copy(status = status)
            } else {
                runCatching { host.container.apiClient.ackInboxItem(item.id, status) }.getOrElse { err ->
                    host.postSnackbar("Could not update inbox item: ${err.message}")
                    return@launch
                }
            }
            host.updateState { state ->
                state.copy(
                    unifiedInbox = state.unifiedInbox.map { if (it.id == item.id) updated else it },
                )
            }
            host.syncHomeScreenWidget()
            host.postSnackbar(
                when (status) {
                    "approved" -> "Approved ${item.title}"
                    "rejected" -> "Rejected ${item.title}"
                    else -> "Acknowledged ${item.title}"
                }
            )
        }
    }

    fun refreshCloudStatus() {
        if (host.state.preferences.privacyState.allowedConnectionsPolicy == AllowedConnectionsPolicy.LOCAL_ONLY) {
            return
        }
        val net = host.state.networkStatus
        if (!net.isOnline) return
        val skipOptional = net.posture.shouldSkipOptionalBackgroundSync
        host.scope.launch {
            val veniceAuth = host.resolveVeniceAuth()
            if (veniceAuth != null) {
                runCatching { host.container.veniceClient.fetchBalance(veniceAuth) }.onSuccess { bal ->
                    host.updateState { it.copy(veniceBalance = bal) }
                }
            }
            if (skipOptional) return@launch
            coroutineScope {
                val veniceModelsJob = async {
                    runCatching { host.container.veniceClient.listModels() }.onSuccess { remoteModels ->
                        if (remoteModels.isNotEmpty()) {
                            host.updateState { state ->
                                val merged = (state.availableModels.filterNot { it.route == InferenceRoute.VENICE_TEE } + remoteModels.take(14))
                                    .distinctBy { "${it.route}_${it.id}" }
                                state.copy(availableModels = merged)
                            }
                        }
                    }
                }
                val boundlessModelsJob = async {
                    runCatching { host.container.boundlessClient.listModels(host.state.preferences.boundlessGatewayUrl) }.onSuccess { boundlessModels ->
                        if (boundlessModels.isNotEmpty()) {
                            host.updateState { state ->
                                val merged = (state.availableModels.filterNot { it.route == InferenceRoute.BOUNDLESS_MPP } + boundlessModels.take(10))
                                    .distinctBy { "${it.route}_${it.id}" }
                                state.copy(availableModels = merged)
                            }
                        }
                    }
                }
                veniceModelsJob.await()
                boundlessModelsJob.await()
            }
        }
    }

    // --- Transfers, Cloak Refill, Ramps & Venice x402 ---

    fun openCloakRefill(target: CloakRefillTarget) {
        host.emitEffect(RegentsUiEffect.SwitchTab(1))
        host.openModal(ActiveModalSheet.Transfer(RegentTransferMode.CloakRefill(target)))
    }

    fun sendBaseUsdc(
        activity: FragmentActivity?,
        recipient: EvmAddress,
        amount: BaseUSDC,
        memo: String,
    ) {
        if (!host.state.isSignedIn) {
            host.postSnackbar("Sign in to your Regents account before sending Base USDC.")
            host.openModal(ActiveModalSheet.SignIn)
            return
        }
        host.scope.launch {
            host.beginAction()
            try {
                if (!amount.isPositive) {
                    host.postSnackbar("Transfer amount must be positive.")
                    return@launch
                }
                val activeSigner = if (host.state.isPreviewSession) {
                    EvmAddress.parse(host.state.smartAccountAddress)
                } else {
                    host.container.authManager.embeddedWalletAddress()
                }
                val smartAcct = activeSigner?.value
                    ?: return@launch host.postSnackbar("No active signing wallet available. Sign in again.")
                val recipientError = recipient.validateTransferRecipient(sender = activeSigner)
                if (recipientError != null) {
                    host.postSnackbar(recipientError)
                    return@launch
                }
                val policyDecision = RegentSpendPolicy.evaluateOptional(host.state.globalSpendPolicy, amount)
                if (policyDecision is SpendPolicyDecision.Deny) {
                    host.postSnackbar("Blocked by global spend guardrail (policy paused or invalid amount).")
                    return@launch
                }

                val bio = BiometricGate.authenticate(
                    activity,
                    "Confirm Base USDC Transfer",
                    "Send ${amount.formattedWithTicker()} to ${recipient.shortened}",
                )
                if (bio !is BiometricGate.Result.Authenticated) {
                    val reason = when (bio) {
                        is BiometricGate.Result.Unavailable -> "Biometric authentication unavailable: ${bio.reason}"
                        is BiometricGate.Result.Failed -> "Authentication failed: ${bio.message}"
                        else -> "Transfer cancelled"
                    }
                    host.postSnackbar(reason)
                    return@launch
                }

                val calldata = amount.encodeErc20TransferCalldata(recipient)
                val prepared = PreparedUsdcTransfer(
                    action = "pay",
                    chainId = BaseChain.CHAIN_ID,
                    to = BaseChain.USDC_CONTRACT,
                    value = "0",
                    data = calldata,
                    expectedSigner = smartAcct,
                )
                val validation = prepared.validate(smartAcct, recipient, amount)
                if (validation is PreparedUsdcTransfer.ValidationResult.Invalid) {
                    host.postSnackbar("Blocked invalid transfer: ${validation.reason}")
                    return@launch
                }

                val txResult = if (host.state.isPreviewSession) {
                    Result.success("0x${UUID.randomUUID().toString().replace("-", "").padEnd(64, 'a')}")
                } else {
                    host.container.authManager.sendEthereumTransaction(to = BaseChain.USDC_CONTRACT, data = calldata)
                }

                txResult.onSuccess { txHash ->
                    val newRecord = UnifiedActivityItem(
                        id = "tx_${System.currentTimeMillis()}",
                        kind = if (memo.startsWith("Refill", ignoreCase = true)) "refill" else "transfer",
                        title = "Submitted to ${recipient.shortened}",
                        subtitle = memo.ifBlank { "Base Mainnet USDC · Pending receipt" },
                        status = "submitted",
                        direction = "out",
                        amountUSDC = amount.toPlainDecimalString(),
                        amountMicroUSDC = amount.microUnits,
                        counterparty = recipient.shortened,
                        txHash = txHash,
                        timestamp = Instant.now().toString(),
                    )
                    host.updateState { state ->
                        state.copy(
                            activeModal = null,
                            smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(amount),
                            activityFeed = listOf(newRecord) + state.activityFeed,
                            settlementBurstKey = System.currentTimeMillis(),
                        )
                    }
                    host.syncHomeScreenWidget()
                    host.postSnackbar("Broadcast ${amount.formattedWithTicker()} on Base (pending confirmation)")
                }.onFailure { err ->
                    host.postSnackbar("Send failed: ${err.message}")
                }
            } finally {
                host.endAction()
            }
        }
    }

    fun startHostedRamp(direction: RampDirection, amount: BaseUSDC, paymentMethod: String) {
        if (!host.state.isSignedIn) {
            host.postSnackbar("Sign in to your Regents account first.")
            host.openModal(ActiveModalSheet.SignIn)
            return
        }
        val actionKey = "ramp_start:${direction.wire}:${amount.microUnits}"
        // One start per direction and amount at a time. It opens the hosted checkout and signs nothing: the wallet
        // press of a cash-out is signOfframpTransfer.
        if (!inFlightActionKeys.add(actionKey)) return
        host.scope.launch {
            host.beginAction()
            try {
                val walletAddr = if (host.state.isPreviewSession) {
                    EvmAddress.parse(host.state.smartAccountAddress)
                } else {
                    host.container.authManager.embeddedWalletAddress() ?: EvmAddress.parse(host.state.smartAccountAddress)
                } ?: return@launch host.postSnackbar("Valid Base wallet address unavailable.")

                val checkoutUrl: String?
                val tx: RampTransaction
                if (host.state.isPreviewSession) {
                    checkoutUrl = "https://pay.coinbase.com/buy/select-asset?addresses=%7B%22${walletAddr.value}%22%3A%5B%22base%22%5D%7D&assets=%5B%22USDC%22%5D"
                    tx = RampTransaction(
                        id = UUID.randomUUID().toString().lowercase(Locale.US),
                        direction = direction,
                        method = RampMethod.COINBASE,
                        status = "awaitingCheckout",
                        amount = amount.toPlainDecimalString(),
                        amountSide = if (direction == RampDirection.BUY) RampAmountSide.FIAT else RampAmountSide.CRYPTO,
                        paymentMethod = paymentMethod,
                        walletAddress = walletAddr.value,
                        createdAt = Instant.now().toString(),
                        updatedAt = Instant.now().toString(),
                        checkoutUrl = checkoutUrl,
                    )
                } else {
                    val res = runCatching {
                        val token = host.container.apiClient.createCdpToken()
                        val quoted = host.container.apiClient.quoteRamp(
                            direction = direction,
                            method = RampMethod.COINBASE,
                            amount = amount,
                            amountSide = if (direction == RampDirection.BUY) RampAmountSide.FIAT else RampAmountSide.CRYPTO,
                            paymentMethod = paymentMethod,
                            walletAccessToken = token,
                        )
                        val started = if (quoted.verifiedCheckoutUrl != null || quoted.transferForSigning(walletAddr) != null) {
                            quoted
                        } else {
                            host.container.apiClient.startRampCheckout(quoted.id)
                        }
                        val resolvedUrl = started.verifiedCheckoutUrl ?: if (direction == RampDirection.BUY) {
                            host.container.apiClient.createHostedOnrampSession(
                                partnerUserRef = host.state.currentAccount.privyUserId.ifBlank { walletAddr.canonical },
                                destinationAddress = walletAddr,
                            )
                        } else null
                        started to resolvedUrl
                    }.getOrElse { err ->
                        host.postSnackbar("Could not open Coinbase checkout: ${err.message}")
                        return@launch
                    }
                    tx = res.first
                    checkoutUrl = res.second
                }

                val awaitingSellTransfer = tx.transferForSigning(walletAddr) != null
                // T25: If neither a sell transfer nor a verified checkout link came back, do NOT silently dismiss.
                if (!awaitingSellTransfer && checkoutUrl == null) {
                    host.postSnackbar("Coinbase did not return a checkout link or sell transfer for this quote. Try another method.")
                    return@launch
                }

                runCatching { persistEncryptedRampSubmission(tx, amount.microUnits) }
                host.updateState { state ->
                    state.copy(
                        activeModal = if (awaitingSellTransfer) state.activeModal else null,
                        rampSessions = listOf(tx) + state.rampSessions.filterNot { it.id == tx.id },
                    )
                }
                if (awaitingSellTransfer) {
                    host.postSnackbar("Offramp quote ready — confirm biometric Base USDC transfer to complete cash-out.")
                } else {
                    checkoutUrl?.let { host.emitEffect(RegentsUiEffect.OpenCustomTab(it)) }
                }
            } finally {
                inFlightActionKeys.remove(actionKey)
                host.endAction()
            }
        }
    }

    /**
     * Completes a Coinbase Offramp (`SELL`) session in `transferRequired` status by strictly validating
     * [RampTransaction.transferForSigning], enforcing spend policy + fail-closed biometrics,
     * broadcasting the verified Base USDC ERC-20 transfer, and tracking confirmation against the server.
     */
    fun signOfframpTransfer(activity: FragmentActivity?, ramp: RampTransaction) {
        if (!host.state.isSignedIn) {
            host.postSnackbar("Sign in to your Regents account first.")
            host.openModal(ActiveModalSheet.SignIn)
            return
        }
        val actionKey = "ramp_sign:${ramp.id}"
        // Cash-out keeps this repeat-press guard: the server keeps one transfer per sale, and a second is an open decision.
        if (!inFlightActionKeys.add(actionKey)) return
        host.scope.launch {
            host.beginAction()
            try {
                val walletAddr = if (host.state.isPreviewSession) {
                    EvmAddress.parse(host.state.smartAccountAddress)
                } else {
                    host.container.authManager.embeddedWalletAddress()
                } ?: return@launch host.postSnackbar("No active signing wallet available. Sign in again.")
                val transfer = ramp.transferForSigning(walletAddr)
                    ?: return@launch host.postSnackbar("Offramp transfer quote is expired or does not match your signing wallet.")
                val destination = EvmAddress.parse(transfer.address)
                    ?: return@launch host.postSnackbar("Invalid offramp destination address.")
                val destErr = destination.validateTransferRecipient(sender = walletAddr)
                if (destErr != null) {
                    host.postSnackbar(destErr)
                    return@launch
                }
                val amount = BaseUSDC.parse(transfer.amount)
                    ?: return@launch host.postSnackbar("Invalid offramp transfer amount.")

                val policyDecision = RegentSpendPolicy.evaluateOptional(host.state.globalSpendPolicy, amount)
                if (policyDecision is SpendPolicyDecision.Deny) {
                    host.postSnackbar("Blocked by global spend guardrail (policy paused or invalid amount).")
                    return@launch
                }

                val bio = BiometricGate.authenticate(
                    activity,
                    "Confirm Coinbase Cash Out",
                    "Send ${amount.formattedWithTicker()} to ${destination.shortened}",
                )
                if (bio !is BiometricGate.Result.Authenticated) {
                    val reason = when (bio) {
                        is BiometricGate.Result.Unavailable -> "Biometric authentication unavailable: ${bio.reason}"
                        is BiometricGate.Result.Failed -> "Authentication failed: ${bio.message}"
                        else -> "Cash out cancelled"
                    }
                    host.postSnackbar(reason)
                    return@launch
                }

                val calldata = amount.encodeErc20TransferCalldata(destination)
                val prepared = PreparedUsdcTransfer(
                    action = "pay",
                    chainId = BaseChain.CHAIN_ID,
                    to = BaseChain.USDC_CONTRACT,
                    value = "0",
                    data = calldata,
                    expectedSigner = walletAddr.value,
                )
                val validation = prepared.validate(walletAddr.value, destination, amount)
                if (validation is PreparedUsdcTransfer.ValidationResult.Invalid) {
                    host.postSnackbar("Offramp calldata verification failed: ${validation.reason}")
                    return@launch
                }

                val txHash = if (host.state.isPreviewSession) {
                    "0x${UUID.randomUUID().toString().replace("-", "").padEnd(64, 'c')}"
                } else {
                    host.container.authManager.sendEthereumTransaction(to = BaseChain.USDC_CONTRACT, data = calldata)
                        .getOrElse { err ->
                            host.postSnackbar("Offramp signing failed: ${err.message}")
                            return@launch
                        }
                }

                // T6: Record pending submission so even if the server POST fails, refresh never re-offers "Sign & Send".
                var serverConfirmed = host.state.isPreviewSession
                val updatedRamp = if (host.state.isPreviewSession) {
                    ramp.copy(status = "submitted", userOperationHash = txHash, transactionHash = txHash)
                } else {
                    pendingRampConfirmations[ramp.id] = txHash
                    runCatching {
                        host.container.apiClient.recordRampSubmission(
                            id = ramp.id,
                            userOperationHash = txHash,
                            transactionHash = txHash,
                        )
                    }.onSuccess {
                        serverConfirmed = true
                        pendingRampConfirmations.remove(ramp.id)
                    }.getOrElse {
                        ramp.copy(status = "submitted", userOperationHash = txHash, transactionHash = txHash)
                    }
                }

                // T15: Never crash post-broadcast if local Keystore/Room persistence fails.
                runCatching { persistEncryptedRampSubmission(updatedRamp, amount.microUnits) }
                host.updateState { state ->
                    state.copy(
                        activeModal = null,
                        smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(amount),
                        rampSessions = listOf(updatedRamp) + state.rampSessions.filterNot { it.id == updatedRamp.id },
                        settlementBurstKey = System.currentTimeMillis(),
                    )
                }
                host.syncHomeScreenWidget()
                host.postSnackbar(
                    if (serverConfirmed) {
                        "Submitted ${amount.formattedWithTicker()} Coinbase cash-out on Base"
                    } else {
                        "Cash-out broadcast on Base (${txHash.take(10)}…) — retrying server confirmation automatically"
                    }
                )
            } finally {
                inFlightActionKeys.remove(actionKey)
                host.endAction()
            }
        }
    }

    private suspend fun persistEncryptedRampSubmission(tx: RampTransaction, amountMicroUnits: Long) {
        val payloadJson = withContext(Dispatchers.Default) {
            host.json.encodeToString(
                RampSubmissionPayload(
                    rampId = tx.id,
                    direction = tx.direction.wire,
                    amountMicroUnits = amountMicroUnits,
                    status = tx.status,
                    txHash = tx.transactionHash,
                )
            )
        }
        val encrypted = host.container.secureVaultStore.encryptBlob(payloadJson, "ramp:${tx.id}")
        host.container.database.rampSubmissionDao().upsert(
            RampSubmissionEntity(
                rampId = tx.id,
                encryptedPayload = encrypted,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
        )
    }

    fun openCoinbaseApp() {
        host.emitEffect(RegentsUiEffect.OpenCoinbaseApp)
    }

    fun topUpVeniceX402(activity: FragmentActivity?, amount: BaseUSDC) {
        if (!host.state.isSignedIn) {
            host.postSnackbar("Sign in to your Regents account before topping up Venice.")
            host.openModal(ActiveModalSheet.SignIn)
            return
        }
        host.scope.launch {
            host.beginAction()
            try {
                if (!amount.isPositive) {
                    host.postSnackbar("Top-up amount must be positive.")
                    return@launch
                }
                val policyDecision = RegentSpendPolicy.evaluateOptional(host.state.globalSpendPolicy, amount)
                if (policyDecision is SpendPolicyDecision.Deny) {
                    host.postSnackbar("Blocked by global spend guardrail (policy paused or invalid amount).")
                    return@launch
                }

                val bio = BiometricGate.authenticate(
                    activity,
                    "Fund Venice Private TEE",
                    "Sign EIP-3009 authorization for ${amount.formattedWithTicker()}",
                )
                if (bio !is BiometricGate.Result.Authenticated) {
                    val reason = when (bio) {
                        is BiometricGate.Result.Unavailable -> "Biometric authentication unavailable: ${bio.reason}"
                        is BiometricGate.Result.Failed -> "Authentication failed: ${bio.message}"
                        else -> "Venice top-up cancelled"
                    }
                    host.postSnackbar(reason)
                    return@launch
                }

                if (host.state.isPreviewSession) {
                    val updated = VeniceAccountBalance(
                        usd = (host.state.veniceBalance?.usd ?: 0.0) + amount.toBigDecimal().toDouble(),
                        diem = host.state.veniceBalance?.diem,
                        canSpend = true,
                    )
                    host.updateState { state ->
                        state.copy(
                            activeModal = null,
                            smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(amount),
                            veniceBalance = updated,
                            settlementBurstKey = System.currentTimeMillis(),
                        )
                    }
                    host.syncHomeScreenWidget()
                    host.postSnackbar("Added ${amount.formattedDollars()} to Venice x402 credits (workspace preview)")
                    return@launch
                }

                val signer = host.container.authManager.buildVeniceWalletSigner()
                if (signer == null) {
                    host.postSnackbar("Embedded Privy Base wallet required to sign EIP-3009 x402 authorization.")
                    return@launch
                }

                runCatching {
                    val terms = host.container.veniceClient.fetchTopUpTerms()
                    host.container.veniceClient.topUpWithBaseUsdc(amount, terms, signer)
                }.onSuccess { receipt ->
                    host.updateState { state ->
                        state.copy(
                            activeModal = null,
                            smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(amount),
                            // T11: Preserve existing DIEM balance and derive canSpend accurately.
                            veniceBalance = VeniceAccountBalance(
                                usd = receipt.newBalanceUsd,
                                diem = state.veniceBalance?.diem,
                                canSpend = receipt.newBalanceUsd > 0.0 || state.veniceBalance?.canSpend == true,
                            ),
                            settlementBurstKey = System.currentTimeMillis(),
                        )
                    }
                    host.syncHomeScreenWidget()
                    host.postSnackbar("Credited $${String.format(Locale.US, "%.2f", receipt.creditedUsd)} to Venice x402")
                }.onFailure { err ->
                    host.postSnackbar("Venice x402 top-up failed: ${err.message}")
                }
            } finally {
                host.endAction()
            }
        }
    }

    // --- Spend Policies & Agent Payment Request Settlement ---

    fun saveSpendPolicy(policy: RegentSpendPolicy) {
        host.scope.launch {
            host.beginAction()
            try {
                val saved = if (host.state.isPreviewSession) {
                    policy.copy(updatedAt = Instant.now().toString())
                } else {
                    runCatching { host.container.apiClient.upsertSpendPolicy(policy) }.getOrElse {
                        host.postSnackbar("Could not save policy: ${it.message}")
                        return@launch
                    }
                }
                host.updateState { state ->
                    if (saved.subjectId == "global") {
                        state.copy(activeModal = null, globalSpendPolicy = saved)
                    } else {
                        state.copy(
                            activeModal = null,
                            agentPolicies = state.agentPolicies + (saved.subjectId to saved),
                        )
                    }
                }
                host.postSnackbar("Spend guardrails updated")
            } finally {
                host.endAction()
            }
        }
    }

    fun approvePaymentRequest(activity: FragmentActivity?, request: PaymentRequestRecord) {
        if (!host.state.isSignedIn) {
            host.postSnackbar("Sign in to your Regents account before approving payments.")
            host.openModal(ActiveModalSheet.SignIn)
            return
        }
        host.scope.launch {
            host.beginAction()
            try {
                // Global pause & threshold always fail closed even if an agent-specific policy exists (T14).
                val globalDecision = RegentSpendPolicy.evaluateOptional(host.state.globalSpendPolicy, request.parsedAmount)
                if (globalDecision is SpendPolicyDecision.Deny) {
                    host.postSnackbar("Blocked by global spend guardrail (policy paused or invalid amount).")
                    return@launch
                }
                val policy = host.state.agentPolicies[request.agentId] ?: host.state.globalSpendPolicy
                val decision = RegentSpendPolicy.evaluateOptional(policy, request.parsedAmount)
                if (decision is SpendPolicyDecision.Deny) {
                    host.postSnackbar("Blocked by fail-closed spend guardrail (policy paused or invalid amount).")
                    return@launch
                }

                val smartAcct = if (host.state.isPreviewSession) {
                    EvmAddress.parse(host.state.smartAccountAddress)
                } else {
                    host.container.authManager.embeddedWalletAddress()
                } ?: return@launch host.postSnackbar("No active signing wallet available. Sign in again.")
                val expectedRecipient = request.recipientAddress
                    ?: return@launch host.postSnackbar("Invalid recipient address on request.")
                val recipientErr = expectedRecipient.validateTransferRecipient(sender = smartAcct)
                if (recipientErr != null) {
                    host.postSnackbar(recipientErr)
                    return@launch
                }

                // T14 + T16: Require biometric if EITHER global OR agent policy requires it, and always show recipient address.
                if (globalDecision is SpendPolicyDecision.RequireBiometric || decision is SpendPolicyDecision.RequireBiometric) {
                    val bio = BiometricGate.authenticate(
                        activity,
                        "Approve Agent Payment",
                        "${request.agentName} · ${request.parsedAmount.formattedWithTicker()} to ${expectedRecipient.shortened}",
                    )
                    if (bio !is BiometricGate.Result.Authenticated) {
                        val reason = when (bio) {
                            is BiometricGate.Result.Unavailable -> "Biometric authentication unavailable: ${bio.reason}"
                            is BiometricGate.Result.Failed -> "Authentication failed: ${bio.message}"
                            else -> "Approval cancelled"
                        }
                        host.postSnackbar(reason)
                        return@launch
                    }
                }

                val prepared = if (host.state.isPreviewSession) {
                    PreparedUsdcTransfer(
                        action = "pay",
                        chainId = BaseChain.CHAIN_ID,
                        to = BaseChain.USDC_CONTRACT,
                        value = "0",
                        data = request.parsedAmount.encodeErc20TransferCalldata(expectedRecipient),
                        expectedSigner = smartAcct.value,
                    )
                } else {
                    runCatching { host.container.apiClient.preparePaymentRequest(request.id, smartAcct) }.getOrElse {
                        host.postSnackbar("Failed to prepare transfer: ${it.message}")
                        return@launch
                    }
                }

                when (val check = prepared.validate(smartAcct.value, expectedRecipient, request.parsedAmount)) {
                    is PreparedUsdcTransfer.ValidationResult.Invalid -> {
                        host.postSnackbar("Calldata verification failed: ${check.reason}")
                        return@launch
                    }
                    is PreparedUsdcTransfer.ValidationResult.Valid -> Unit
                }

                var serverConfirmed = host.state.isPreviewSession
                val txHash = if (host.state.isPreviewSession) {
                    "0x${UUID.randomUUID().toString().replace("-", "").padEnd(64, 'b')}"
                } else {
                    val hash = host.container.authManager.sendEthereumTransaction(prepared.to, prepared.data).getOrElse { err ->
                        host.postSnackbar("Signing failed: ${err.message}")
                        return@launch
                    }
                    // Kept until the server takes or refuses this exact payment; refresh reports it again until then.
                    pendingPayments.record(txHash = hash, requestId = request.id, payer = smartAcct)
                    val walletAccessToken = runCatching { host.container.apiClient.createCdpToken() }.getOrNull()
                    if (!walletAccessToken.isNullOrBlank()) {
                        val answer = runCatching {
                            host.container.apiClient.confirmPaymentRequestPaid(request.id, hash, walletAccessToken)
                        }
                        pendingPayments.settle(hash, answer, signedIn = host.container.authManager.embeddedWalletAddress())
                        serverConfirmed = answer.isSuccess
                    }
                    hash
                }

                val spentMicro = request.parsedAmount.microUnits
                host.updateState { state ->
                    // T12: Immediately increment spentTodayMicroUsdc on both global & agent policies so sequential approvals honor daily caps.
                    val nextGlobal = state.globalSpendPolicy?.let { p ->
                        p.copy(spentTodayMicroUsdc = p.spentTodayMicroUsdc.saturatingAdd(spentMicro))
                    }
                    val nextAgentPolicies = state.agentPolicies[request.agentId]?.let { ap ->
                        state.agentPolicies + (request.agentId to ap.copy(spentTodayMicroUsdc = ap.spentTodayMicroUsdc.saturatingAdd(spentMicro)))
                    } ?: state.agentPolicies
                    state.copy(
                        smartAccountUsdc = state.smartAccountUsdc.saturatingMinus(request.parsedAmount),
                        globalSpendPolicy = nextGlobal,
                        agentPolicies = nextAgentPolicies,
                        paymentRequests = state.paymentRequests.map {
                            if (it.id == request.id) {
                                it.copy(status = if (serverConfirmed) "submitted" else "broadcast_unconfirmed", txHash = txHash)
                            } else {
                                it
                            }
                        },
                        settlementBurstKey = System.currentTimeMillis(),
                        activeModal = null,
                    )
                }
                host.syncHomeScreenWidget()
                host.postSnackbar(
                    when {
                        serverConfirmed -> "Submitted ${request.parsedAmount.formattedDollars()} on Base (pending confirmation)"
                        // Still on record, so refresh reports it again.
                        txHash in pendingPayments.pending(smartAcct) ->
                            "Broadcast on Base (${txHash.take(10)}…) — retrying server confirmation automatically"
                        // The server refused it for good (a reverted payment gets this answer too), so nothing retries.
                        else -> "Broadcast on Base (${txHash.take(10)}…)"
                    }
                )
            } finally {
                host.endAction()
            }
        }
    }

    private fun Long.saturatingAdd(other: Long): Long =
        if (Long.MAX_VALUE - this < other) Long.MAX_VALUE else this + other

    fun declinePaymentRequest(request: PaymentRequestRecord) {
        host.scope.launch {
            if (!host.state.isSignedIn) {
                host.postSnackbar("Sign in to decline payment requests.")
                return@launch
            }
            if (!host.state.isPreviewSession) {
                // T20: Report server refusal instead of falsely showing "Declined".
                runCatching { host.container.apiClient.declinePaymentRequest(request.id) }.onFailure { err ->
                    host.postSnackbar("Could not decline request: ${err.message ?: "Server rejected request"}")
                    return@launch
                }
            }
            host.updateState { state ->
                state.copy(
                    activeModal = null,
                    paymentRequests = state.paymentRequests.map {
                        if (it.id == request.id) it.copy(status = "declined") else it
                    },
                )
            }
            host.syncHomeScreenWidget()
            host.postSnackbar("Declined request from ${request.agentName}")
        }
    }

    // --- Activity Export ---

    fun exportActivityCsv() {
        host.scope.launch {
            val feed = host.state.activityFeed
            val csv = if (host.state.isPreviewSession) {
                withContext(Dispatchers.Default) { UnifiedActivityExporter.exportCsv(feed) }
            } else {
                runCatching { host.container.apiClient.fetchUnifiedActivityCsv() }
                    .getOrElse { withContext(Dispatchers.Default) { UnifiedActivityExporter.exportCsv(feed) } }
            }
            host.emitEffect(RegentsUiEffect.ShareText("Regents Activity CSV", csv))
        }
    }

    fun exportActivityJson() {
        host.scope.launch {
            val feed = host.state.activityFeed
            val jsonOut = withContext(Dispatchers.Default) { UnifiedActivityExporter.exportJson(feed) }
            host.emitEffect(RegentsUiEffect.ShareText("Regents Activity JSON", jsonOut))
        }
    }
}
