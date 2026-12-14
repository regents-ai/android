package com.regentslabs.mobile.data.auth

import android.app.Activity
import android.content.Context
import com.regentslabs.mobile.BuildConfig
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.RegentsAccountSummary
import com.regentslabs.mobile.core.model.RegentsLinkedWallet
import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.core.network.VeniceWalletSigner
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
internal data class EthSendTransactionParams(
    val from: String,
    val to: String,
    val value: String,
    val data: String,
    val chainId: String,
)

sealed interface RegentsAuthStatus {
    data object Loading : RegentsAuthStatus
    data object SignedOut : RegentsAuthStatus
    data class Authenticated(
        val account: RegentsAccountSummary,
        val isPreviewSession: Boolean,
    ) : RegentsAuthStatus
}

/**
 * Native Privy Android SDK (`io.privy:privy-core:0.20.1`) manager providing:
 * - Passkey, Google OAuth, Email OTP, and SMS OTP authentication
 * - Embedded Ethereum/Base transaction execution (`eth_sendTransaction`)
 * - Real `personal_sign` (EIP-191 SIWX) and `eth_signTypedData_v4` (EIP-3009 Base USDC x402)
 * - Graceful local-first workspace mode when Privy credentials aren't configured in `local.properties`
 */
class PrivyAuthManager(
    context: Context,
    private val vaultStore: SecureVaultStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json: Json = RegentsJson.default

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
                // Fail closed when Privy is configured: never fall back to a demo preview session.
                _authStatus.value = RegentsAuthStatus.SignedOut
            }
        } else if (BuildConfig.DEBUG) {
            restoreLocalSessionOrSignOut()
        } else {
            _authStatus.value = RegentsAuthStatus.SignedOut
        }
    }

    private fun observePrivyAuth(instance: Privy) {
        scope.launch {
            runCatching { instance.getAuthState() }
            instance.authState.collect { state ->
                when (state) {
                    is AuthState.NotReady -> {
                        // Keep Loading while Privy SDK initializes and checks its stored session.
                        _authStatus.value = RegentsAuthStatus.Loading
                    }
                    is AuthState.Authenticated -> {
                        val user = state.user
                        val ensuredAddress = ensureEthereumWallet(user)
                        _authStatus.value = RegentsAuthStatus.Authenticated(
                            account = mapUserToAccount(user, fallbackWalletAddress = ensuredAddress),
                            isPreviewSession = false,
                        )
                    }
                    is AuthState.Unauthenticated,
                    is AuthState.AuthenticatedUnverified,
                    -> {
                        // When Privy is configured, never fall back to demo preview sessions.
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

    suspend fun getEmbeddedWalletAddress(): String? =
        privy?.getUser()?.embeddedEthereumWallets?.firstOrNull()?.address

    /** Returns the actual Base EVM signer address controlled by this Android device's Privy embedded wallet. */
    suspend fun embeddedWalletAddress(): EvmAddress? {
        val raw = privy?.getUser()?.embeddedEthereumWallets?.firstOrNull()?.address ?: return null
        return EvmAddress.parse(raw)
    }

    suspend fun loginWithPasskey(activity: Activity?): Result<Unit> {
        val sdk = privy ?: return Result.failure(
            IllegalStateException("Wallet sign-in is unavailable in this build.")
        )
        if (activity == null) {
            return Result.failure(IllegalStateException("Activity context required for passkey prompt."))
        }
        return sdk.passkey.login("https://regents.sh", activity)
            .map { user ->
                val ensuredAddress = ensureEthereumWallet(user)
                _authStatus.value = RegentsAuthStatus.Authenticated(
                    mapUserToAccount(user, fallbackWalletAddress = ensuredAddress),
                    isPreviewSession = false,
                )
            }
    }

    suspend fun loginWithGoogle(): Result<Unit> {
        val sdk = privy ?: return Result.failure(
            IllegalStateException("Wallet sign-in is unavailable in this build.")
        )
        return sdk.oAuth.login(oAuthProvider = OAuthProvider.Google, appUrlScheme = "regentsmobile")
            .map { user ->
                val ensuredAddress = ensureEthereumWallet(user)
                _authStatus.value = RegentsAuthStatus.Authenticated(
                    mapUserToAccount(user, fallbackWalletAddress = ensuredAddress),
                    isPreviewSession = false,
                )
            }
    }

    suspend fun sendEmailOtp(email: String): Result<Unit> {
        val sdk = privy ?: return Result.failure(IllegalStateException("Wallet sign-in is unavailable in this build."))
        return sdk.email.sendCode(email = email)
    }

    suspend fun verifyEmailOtp(email: String, code: String): Result<Unit> {
        val sdk = privy ?: return Result.failure(IllegalStateException("Wallet sign-in is unavailable in this build."))
        return sdk.email.loginWithCode(code = code, email = email)
            .map { user ->
                val ensuredAddress = ensureEthereumWallet(user)
                _authStatus.value = RegentsAuthStatus.Authenticated(
                    mapUserToAccount(user, fallbackWalletAddress = ensuredAddress),
                    isPreviewSession = false,
                )
            }
    }

    suspend fun sendSmsOtp(phoneNumber: String): Result<Unit> {
        val sdk = privy ?: return Result.failure(IllegalStateException("Wallet sign-in is unavailable in this build."))
        return sdk.sms.sendCode(phoneNumber = phoneNumber)
    }

    suspend fun verifySmsOtp(phoneNumber: String, code: String): Result<Unit> {
        val sdk = privy ?: return Result.failure(IllegalStateException("Wallet sign-in is unavailable in this build."))
        return sdk.sms.loginWithCode(code = code, phoneNumber = phoneNumber)
            .map { user ->
                val ensuredAddress = ensureEthereumWallet(user)
                _authStatus.value = RegentsAuthStatus.Authenticated(
                    mapUserToAccount(user, fallbackWalletAddress = ensuredAddress),
                    isPreviewSession = false,
                )
            }
    }

    suspend fun startLocalWorkspaceSession() {
        // Demo preview sessions are strictly disabled when Privy is configured or in release builds.
        if (isPrivyConfigured || !BuildConfig.DEBUG) return
        val localAccount = RegentsAccountSummary(
            handle = "regent",
            displayName = "Local Workspace",
            privyUserId = "local_android_workspace",
            email = "local@regents.sh",
            primarySmartAccount = LOCAL_PREVIEW_SMART_ACCOUNT,
            activeSignerAddress = LOCAL_PREVIEW_SMART_ACCOUNT,
            linkedWallets = listOf(
                RegentsLinkedWallet(
                    address = LOCAL_PREVIEW_SMART_ACCOUNT,
                    label = "Android Embedded Wallet",
                    kind = "embedded",
                    isPrimary = true,
                    surface = "android",
                )
            ),
            source = "local_fallback",
        )
        vaultStore.putSecret(SecureVaultStore.KEY_DEMO_SESSION_USER, json.encodeToString(localAccount))
        _authStatus.value = RegentsAuthStatus.Authenticated(localAccount, isPreviewSession = true)
    }

    suspend fun sendEthereumTransaction(
        to: String,
        data: String,
        valueHex: String = "0x0",
    ): Result<String> {
        val wallet = requireEmbeddedWallet().getOrElse { return Result.failure(it) }
        val txParamsJson = encodeEthSendTransactionParams(
            from = wallet.address,
            to = to,
            valueHex = valueHex,
            data = data,
            chainId = BaseChain.CHAIN_ID,
        )
        val rpc = EthereumRpcRequest(method = "eth_sendTransaction", params = listOf(txParamsJson))
        return wallet.provider.request(rpc).map { it.data }
    }

    suspend fun signPersonalMessage(message: String): Result<String> {
        val wallet = requireEmbeddedWallet().getOrElse { return Result.failure(it) }
        val hexMsg = "0x" + message.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(Locale.US, it) }
        val rpc = EthereumRpcRequest(method = "personal_sign", params = listOf(hexMsg, wallet.address))
        return wallet.provider.request(rpc).map { it.data }
    }

    suspend fun signTypedDataV4(typedDataJson: String): Result<String> {
        val wallet = requireEmbeddedWallet().getOrElse { return Result.failure(it) }
        val rpc = EthereumRpcRequest(method = "eth_signTypedData_v4", params = listOf(wallet.address, typedDataJson))
        return wallet.provider.request(rpc).map { it.data }
    }

    /**
     * Constructs a real cryptographic [VeniceWalletSigner] backed by Privy's embedded Ethereum wallet
     * for accountless SIWX Venice chat and EIP-3009 Base USDC x402 top-ups.
     */
    suspend fun buildVeniceWalletSigner(): VeniceWalletSigner? {
        val wallet = requireEmbeddedWallet().getOrNull() ?: return null
        val address = EvmAddress.parse(wallet.address) ?: return null
        return VeniceWalletSigner(
            address = address,
            signPersonalMessage = { msg -> signPersonalMessage(msg).getOrThrow() },
            signTypedData = { typed -> signTypedDataV4(typed).getOrThrow() },
        )
    }

    suspend fun signOut() {
        runCatching { privy?.logout() }
        vaultStore.removeSecret(SecureVaultStore.KEY_DEMO_SESSION_USER)
        _authStatus.value = RegentsAuthStatus.SignedOut
    }

    private suspend fun requireEmbeddedWallet() = runCatching {
        val user = privy?.getUser()
            ?: throw IllegalStateException("Live Privy wallet session required to sign on-chain Base requests.")
        user.embeddedEthereumWallets.firstOrNull()
            ?: user.createEthereumWallet(allowAdditional = false).getOrThrow()
    }

    private suspend fun ensureEthereumWallet(user: PrivyUser): String? {
        user.embeddedEthereumWallets.firstOrNull()?.address?.let { return it }
        val created = runCatching { user.createEthereumWallet(allowAdditional = false).getOrNull() }.getOrNull()
        return created?.address ?: privy?.getUser()?.embeddedEthereumWallets?.firstOrNull()?.address
    }

    private fun mapUserToAccount(
        user: PrivyUser,
        fallbackWalletAddress: String? = null,
    ): RegentsAccountSummary {
        var email: String? = null
        var phone: String? = null
        for (linked in user.linkedAccounts) {
            when (linked) {
                is LinkedAccount.EmailAccount -> email = linked.emailAddress
                is LinkedAccount.PhoneAccount -> phone = linked.phoneNumber
                else -> Unit
            }
        }
        val evmAddress = user.embeddedEthereumWallets.firstOrNull()?.address ?: fallbackWalletAddress
        return RegentsAccountSummary(
            handle = email?.substringBefore('@') ?: "regent",
            displayName = email ?: phone,
            privyUserId = user.id,
            email = email,
            phone = phone,
            primarySmartAccount = evmAddress,
            activeSignerAddress = evmAddress,
            linkedWallets = listOfNotNull(
                evmAddress?.let {
                    RegentsLinkedWallet(
                        address = it,
                        label = "Android Embedded Wallet",
                        kind = "embedded",
                        isPrimary = true,
                        surface = "android",
                    )
                }
            ),
            source = "local_fallback",
        )
    }

    companion object {
        const val LOCAL_PREVIEW_SMART_ACCOUNT = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F"

        internal fun encodeEthSendTransactionParams(
            from: String,
            to: String,
            valueHex: String,
            data: String,
            chainId: Long,
        ): String = RegentsJson.default.encodeToString(
            EthSendTransactionParams(
                from = from,
                to = to,
                value = valueHex,
                data = data,
                chainId = "0x${chainId.toString(16)}",
            )
        )
    }
}
