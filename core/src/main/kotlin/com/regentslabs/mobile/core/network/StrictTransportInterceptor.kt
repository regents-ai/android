package com.regentslabs.mobile.core.network

import com.regentslabs.mobile.core.qr.LanHostValidator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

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

    /**
     * Ephemeral zero-cache, zero-cookie, no-redirect OkHttpClient for private cloud inference
     * (Venice TEE / Boundless MPP) and Cloak Companion calls.
     */
    fun createEphemeralClient(
        allowLanCleartext: Boolean = false,
        connectTimeoutMs: Long = 10_000L,
        readTimeoutMs: Long = 90_000L,
        followRedirects: Boolean = false,
    ): OkHttpClient = OkHttpClient.Builder()
        .cache(null)
        .followRedirects(followRedirects)
        .followSslRedirects(followRedirects)
        .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(30_000L, TimeUnit.MILLISECONDS)
        .addInterceptor(StrictTransportInterceptor(allowLanCleartext = allowLanCleartext))
        .build()
}
