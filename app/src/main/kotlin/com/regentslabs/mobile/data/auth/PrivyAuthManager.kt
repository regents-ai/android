package com.regentslabs.mobile.data.auth

import android.app.Activity
import android.content.Context
import com.regentslabs.mobile.BuildConfig
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.data.security.SecureVaultStore
import io.privy.auth.AuthState
import io.privy.auth.LinkedAccount
import io.privy.auth.PrivyUser
import io.privy.auth.oAuth.OAuthProvider
import io.privy.logging.PrivyLogLevel
import io.privy.sdk.Privy
import io.privy.sdk.PrivyConfig
import io.privy.wallet.ethereum.EthereumRpcRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed interface RegentsAuthStatus {
    data object Loading : RegentsAuthStatus
    data object SignedOut : RegentsAuthStatus
    data class Authenticated(
        val account: RegentsAccountSummary,
        val isPreviewSession: Boolean,
    ) : RegentsAuthStatus
}

/**
 * Wraps the native Privy Android SDK (`io.privy:privy-core:0.20.1`) for Passkey, Google OAuth,
 * Email OTP, SMS OTP, and embedded Ethereum/Base transaction signing, while gracefully supporting
 * a local-first workspace session when Privy credentials are not configured in `local.properties`.
 */
class PrivyAuthManager(
    context: Context,
    private val vaultStore: SecureVaultStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true }

    val isPrivyConfigured: Boolean =
        BuildConfig.REGENTS_PRIVY_APP_ID.isNotBlank() && BuildConfig.REGENTS_PRIVY_CLIENT_ID.isNotBlank()

    private var privy: Privy? = null

    private val _authStatus = MutableStateFlow<RegentsAuthStatus>(RegentsAuthStatus.Loading)
    val authStatus: StateFlow<RegentsAuthStatus> = _authStatus.asStateFlow()

    init {
        if (isPrivyConfigured) {
            runCatching {
                Privy.init(
                    context = context.applicationContext,
                    config = PrivyConfig(
                        appId = BuildConfig.REGENTS_PRIVY_APP_ID,
                        appClientId = BuildConfig.REGENTS_PRIVY_CLIENT_ID,
                        logLevel = if (BuildConfig.DEBUG) PrivyLogLevel.WARNING else PrivyLogLevel.NONE,
                    ),
                )
            }.onSuccess { instance ->
                privy = instance
                observePrivyAuth(instance)
            }.onFailure {
                restoreLocalSessionOrSignOut()
            }
        } else {
            restoreLocalSessionOrSignOut()
        }
    }

    private fun observePrivyAuth(instance: Privy) {
        scope.launch {
            runCatching { instance.getAuthState() }
            instance.authState.collect { state ->
                when (state) {
                    is AuthState.Authenticated -> {
                        val user = state.user
                        ensureEthereumWallet(user)
                        _authStatus.value = RegentsAuthStatus.Authenticated(
                            account = mapUserToAccount(user),
                            isPreviewSession = false,
                        )
                    }
                    else -> {
                        val savedLocal = vaultStore.getSecret(SecureVaultStore.KEY_DEMO_SESSION_USER)
                        if (savedLocal != null) {
                            val localAccount = runCatching { json.decodeFromString<RegentsAccountSummary>(savedLocal) }.getOrNull()
                            if (localAccount != null) {
                                _authStatus.value = RegentsAuthStatus.Authenticated(localAccount, isPreviewSession = true)
                                return@collect
                            }
                        }
                        _authStatus.value = RegentsAuthStatus.SignedOut
                    }
                }
            }
        }
    }

    private fun restoreLocalSessionOrSignOut() {
        scope.launch {
            val saved = vaultStore.getSecret(SecureVaultStore.KEY_DEMO_SESSION_USER)
            val parsed = saved?.let { runCatching { json.decodeFromString<RegentsAccountSummary>(it) }.getOrNull() }
            _authStatus.value = if (parsed != null) {
                RegentsAuthStatus.Authenticated(parsed, isPreviewSession = true)
            } else {
                RegentsAuthStatus.SignedOut
            }
        }
    }

    suspend fun getAccessToken(): String? {
        val user = privy?.getUser() ?: return null
        return runCatching { user.getAccessToken().getOrNull() }.getOrNull()
    }

    suspend fun getIdentityToken(): String? = privy?.getUser()?.identityToken

    suspend fun loginWithPasskey(activity: Activity?): Result<Unit> {
        val sdk = privy ?: return Result.failure(
            IllegalStateException("Privy App ID is not set in local.properties. Use 'Get started' for local workspace mode.")
        )
        if (activity == null) {
            return Result.failure(IllegalStateException("Activity context required for passkey prompt."))
        }
        return sdk.passkey.login("https://regents.sh", activity)
            .map { user ->
                ensureEthereumWallet(user)
                _authStatus.value = RegentsAuthStatus.Authenticated(mapUserToAccount(user), isPreviewSession = false)
            }
    }

    suspend fun loginWithGoogle(): Result<Unit> {
        val sdk = privy ?: return Result.failure(
            IllegalStateException("Privy App ID is not set in local.properties. Use 'Get started' for local workspace mode.")
        )
        return sdk.oAuth.login(oAuthProvider = OAuthProvider.Google, appUrlScheme = "regentsmobile")
            .map { user ->
                ensureEthereumWallet(user)
                _authStatus.value = RegentsAuthStatus.Authenticated(mapUserToAccount(user), isPreviewSession = false)
            }
    }

    suspend fun sendEmailOtp(email: String): Result<Unit> {
        val sdk = privy ?: return Result.failure(
            IllegalStateException("Privy App ID is not set in local.properties.")
        )
        return sdk.email.sendCode(email = email)
    }

    suspend fun verifyEmailOtp(email: String, code: String): Result<Unit> {
        val sdk = privy ?: return Result.failure(
            IllegalStateException("Privy App ID is not set in local.properties.")
        )
        return sdk.email.loginWithCode(code = code, email = email)
            .map { user ->
                ensureEthereumWallet(user)
                _authStatus.value = RegentsAuthStatus.Authenticated(mapUserToAccount(user), isPreviewSession = false)
            }
    }

    suspend fun sendSmsOtp(phoneNumber: String): Result<Unit> {
        val sdk = privy ?: return Result.failure(
            IllegalStateException("Privy App ID is not set in local.properties.")
        )
        return sdk.sms.sendCode(phoneNumber = phoneNumber)
    }

    suspend fun verifySmsOtp(phoneNumber: String, code: String): Result<Unit> {
        val sdk = privy ?: return Result.failure(
            IllegalStateException("Privy App ID is not set in local.properties.")
        )
        return sdk.sms.loginWithCode(code = code, phoneNumber = phoneNumber)
            .map { user ->
                ensureEthereumWallet(user)
                _authStatus.value = RegentsAuthStatus.Authenticated(mapUserToAccount(user), isPreviewSession = false)
            }
    }

    /**
     * Launches a persistent local-first workspace session when Privy credentials are not bundled yet,
     * keeping Cloak Desktop LAN/Tailscale, On-Device AI, Venice/Boundless, and QR tools 100% usable.
     */
    suspend fun startLocalWorkspaceSession() {
        val localAccount = RegentsAccountSummary(
            userId = "local_android_workspace",
            handle = "regent",
            email = "local@regents.sh",
            smartAccountAddress = LOCAL_PREVIEW_SMART_ACCOUNT,
            embeddedWalletAddress = LOCAL_PREVIEW_SMART_ACCOUNT,
            passkeyCount = 1,
        )
        vaultStore.putSecret(SecureVaultStore.KEY_DEMO_SESSION_USER, json.encodeToString(localAccount))
        _authStatus.value = RegentsAuthStatus.Authenticated(localAccount, isPreviewSession = true)
    }

    /**
     * Executes a validated Base Mainnet ERC-20 USDC transaction via Privy's embedded Ethereum wallet provider.
     */
    suspend fun sendEthereumTransaction(
        to: String,
        data: String,
        valueHex: String = "0x0",
    ): Result<String> {
        val user = privy?.getUser()
            ?: return Result.failure(IllegalStateException("Live Privy wallet session required to sign on-chain Base transactions."))
        val wallet = user.embeddedEthereumWallets.firstOrNull()
            ?: user.createEthereumWallet(allowAdditional = false).getOrNull()
            ?: return Result.failure(IllegalStateException("No Privy embedded wallet available."))

        val txParamsJson = """{"from":"${wallet.address}","to":"$to","value":"$valueHex","data":"$data","chainId":"0x${BaseChain.CHAIN_ID.toString(16)}"}"""
        val rpc = EthereumRpcRequest(method = "eth_sendTransaction", params = listOf(txParamsJson))
        return wallet.provider.request(rpc).map { it.data }
    }

    suspend fun signOut() {
        runCatching { privy?.logout() }
        vaultStore.removeSecret(SecureVaultStore.KEY_DEMO_SESSION_USER)
        _authStatus.value = RegentsAuthStatus.SignedOut
    }

    private suspend fun ensureEthereumWallet(user: PrivyUser) {
        if (user.embeddedEthereumWallets.isEmpty()) {
            runCatching { user.createEthereumWallet(allowAdditional = false) }
        }
    }

    private fun mapUserToAccount(user: PrivyUser): RegentsAccountSummary {
        var email: String? = null
        var phone: String? = null
        var passkeyCount = 0
        for (linked in user.linkedAccounts) {
            when (linked) {
                is LinkedAccount.EmailAccount -> email = linked.emailAddress
                is LinkedAccount.PhoneAccount -> phone = linked.phoneNumber
                is LinkedAccount.PasskeyAccount -> passkeyCount++
                else -> Unit
            }
        }
        val evmAddress = user.embeddedEthereumWallets.firstOrNull()?.address
        return RegentsAccountSummary(
            userId = user.id,
            email = email,
            phone = phone,
            smartAccountAddress = evmAddress,
            embeddedWalletAddress = evmAddress,
            passkeyCount = passkeyCount,
        )
    }

    companion object {
        const val LOCAL_PREVIEW_SMART_ACCOUNT = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F"
    }
}
