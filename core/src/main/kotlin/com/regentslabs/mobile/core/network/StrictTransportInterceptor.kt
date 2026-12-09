package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.model.AllowedConnectionsPolicy
import com.regentslabs.mobile.core.model.NetworkPosture
import com.regentslabs.mobile.core.qr.LanHostValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min
import kotlin.math.pow

/**
 * Shared immutable kotlinx.serialization Json configurations to avoid per-client and per-request
 * Json instance allocations across `:core` and `:app`.
 */
object RegentsJson {
    val default: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    val omitNulls: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    val pretty: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
}

class PrivacyPolicyBlockedException(message: String) : IOException(message)

class OfflineNetworkException(
    message: String = "Offline — network connection unavailable.",
) : IOException(message)

/**
 * Bounded retry policy for strictly idempotent HTTP reads (`GET` / `HEAD`) on flaky or
 * low-bandwidth links (matching iOS Build 23 `RegentsRetryPolicy`).
 * Mutating methods (`POST`, `PUT`, `PATCH`, `DELETE`) are NEVER retried.
 */
data class RegentsRetryPolicy(
    val maxIdempotentRetries: Int = 2,
    val baseDelayMs: Long = 350L,
    val maxDelayMs: Long = 4_000L,
) {
    fun delayForAttemptMs(attempt: Int): Long {
        if (baseDelayMs <= 0L) return 0L
        val exp = baseDelayMs * 2.0.pow((attempt - 1).coerceAtLeast(0)).toLong()
        return min(exp, maxDelayMs)
    }

    companion object {
        val DEFAULT = RegentsRetryPolicy(maxIdempotentRetries = 2, baseDelayMs = 350L, maxDelayMs = 4_000L)
        val NONE = RegentsRetryPolicy(maxIdempotentRetries = 0, baseDelayMs = 0L, maxDelayMs = 0L)

        fun isIdempotentMethod(method: String?): Boolean = when (method?.trim()?.uppercase(Locale.US)) {
            "GET", "HEAD" -> true
            else -> false
        }

        fun isTransientHttpStatus(statusCode: Int): Boolean =
            statusCode == 408 || statusCode == 429 || statusCode in 502..504

        fun isTransientTransportError(error: Throwable): Boolean {
            if (error is CancellationException || error is PrivacyPolicyBlockedException || error is OfflineNetworkException) {
                return false
            }
            return error is SocketTimeoutException ||
                error is ConnectException ||
                error is UnknownHostException ||
                error is EOFException ||
                error is InterruptedIOException
        }
    }
}

/**
 * Centralized OkHttp-layer zero-network guard enforcing [AllowedConnectionsPolicy.LOCAL_ONLY].
 * When LOCAL_ONLY is active, only validated private LAN hosts and HTTPS Tailscale (`*.ts.net`)
 * companion endpoints are permitted; all public internet requests fail closed before leaving the socket.
 */
class PrivacyTransportInterceptor(
    private val policyProvider: () -> AllowedConnectionsPolicy,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (policyProvider() == AllowedConnectionsPolicy.LOCAL_ONLY) {
            val url = request.url
            val host = url.host
            val isLocalOrCompanion = LanHostValidator.isPrivateLanHost(host) ||
                (url.isHttps && LanHostValidator.hasNonEmptySubdomain(host, ".ts.net"))
            if (!isLocalOrCompanion) {
                throw PrivacyPolicyBlockedException(
                    "Blocked remote request to '$host': AllowedConnectionsPolicy is LOCAL_ONLY."
                )
            }
        }
        return chain.proceed(request)
    }
}

/**
 * Fail-closed transport guard ensuring public endpoints ALWAYS use HTTPS,
 * while permitting cleartext HTTP solely to validated local LAN / loopback hosts
 * (required for Cloak Desktop Companion on RFC1918 / `.local` and unit tests with MockWebServer).
 */
class StrictTransportInterceptor(
    private val allowLanCleartext: Boolean = false,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (!url.isHttps) {
            val isPrivate = LanHostValidator.isPrivateLanHost(url.host)
            if (!allowLanCleartext || !isPrivate) {
                throw IOException(
                    "Blocked non-HTTPS transport to host '${url.host}'. Public requests must use HTTPS."
                )
            }
        }
        return chain.proceed(request)
    }
}

object RegentsHttpFactory {

    private val globalPolicy = AtomicReference(AllowedConnectionsPolicy.CLOUD_ALLOWED)
    private val globalNetworkPosture = AtomicReference(NetworkPosture.FAST_UNMETERED)

    /**
     * Single shared zero-cache base OkHttpClient so all clients share one connection pool and dispatcher.
     */
    private val sharedBaseClient: OkHttpClient = OkHttpClient.Builder()
        .cache(null)
        .build()

    fun setGlobalConnectionsPolicy(policy: AllowedConnectionsPolicy) {
        globalPolicy.set(policy)
    }

    fun getGlobalConnectionsPolicy(): AllowedConnectionsPolicy = globalPolicy.get()

    fun setGlobalNetworkPosture(posture: NetworkPosture) {
        globalNetworkPosture.set(posture)
    }

    fun getGlobalNetworkPosture(): NetworkPosture = globalNetworkPosture.get()

    /**
     * Ephemeral zero-cache, zero-cookie, no-redirect OkHttpClient derived from [sharedBaseClient]
     * for private cloud inference (Venice TEE / Boundless MPP), Regents API, and Cloak Companion calls.
     */
    fun createEphemeralClient(
        allowLanCleartext: Boolean = false,
        connectTimeoutMs: Long = 10_000L,
        readTimeoutMs: Long = 90_000L,
        followRedirects: Boolean = false,
        policyProvider: () -> AllowedConnectionsPolicy = { globalPolicy.get() },
    ): OkHttpClient = sharedBaseClient.newBuilder()
        .cache(null)
        .followRedirects(followRedirects)
        .followSslRedirects(followRedirects)
        .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(30_000L, TimeUnit.MILLISECONDS)
        .addInterceptor(PrivacyTransportInterceptor(policyProvider))
        .addInterceptor(StrictTransportInterceptor(allowLanCleartext = allowLanCleartext))
        // Enforce HTTPS and LOCAL_ONLY on every redirect hop too (network interceptors run post-redirect).
        .addNetworkInterceptor(PrivacyTransportInterceptor(policyProvider))
        .addNetworkInterceptor(StrictTransportInterceptor(allowLanCleartext = allowLanCleartext))
        .build()
}
