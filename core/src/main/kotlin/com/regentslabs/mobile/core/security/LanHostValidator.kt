package com.regentslabs.mobile.core.security

import java.net.InetAddress
import java.net.URI
import java.util.Locale

/**
 * Shared LAN / Tailscale host allowlist enforced identically across Universal QR parsing,
 * Cloak Companion HTTP client, and StrictTransportInterceptor.
 *
 * Lives in pure leaf package `core.security` so `core.model`, `core.qr`, and `core.network`
 * form a strict acyclic dependency DAG.
 */
object LanHostValidator {

    private val IPV4_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
    private val HOST_CHARS_REGEX = Regex("""^[a-z0-9.-]+$""")

    fun hasNonEmptySubdomain(host: String, suffix: String): Boolean {
        val lower = host.trim().lowercase(Locale.US)
        if (!lower.endsWith(suffix) || lower.length <= suffix.length) return false
        val prefix = lower.dropLast(suffix.length)
        if (prefix.isEmpty() || prefix.startsWith(".") || prefix.endsWith(".") || prefix.contains("..")) return false
        return HOST_CHARS_REGEX.matches(lower)
    }

    fun isTailscaleHttpsUrl(url: String): Boolean {
        val uri = parseCleanOriginUri(url) ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return hasNonEmptySubdomain(host, ".ts.net")
    }

    fun isPrivateLanHost(rawHost: String?): Boolean {
        val host = rawHost?.trim()?.lowercase(Locale.US)?.removeSurrounding("[", "]") ?: return false
        if (host.isEmpty()) return false
        if (host == "localhost") return true
        if (hasNonEmptySubdomain(host, ".local")) return true

        // Strict IPv6 literal check (no DNS lookup, never prefix-matches DNS names like fc.evil.com or fdic.gov)
        if (host.contains(':')) {
            val bytes = parseIpv6Bytes(host) ?: return false
            val isLoopback = (0 until 15).all { bytes[it].toInt() == 0 } && (bytes[15].toInt() and 0xFF) == 1
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val isLinkLocal = b0 == 0xFE && (b1 and 0xC0) == 0x80
            val isUla = (b0 and 0xFE) == 0xFC
            return isLoopback || isLinkLocal || isUla
        }

        // Strict IPv4 literal check
        val ipv4 = IPV4_REGEX.matchEntire(host) ?: return false
        val a = ipv4.groupValues[1].toIntOrNull() ?: return false
        val b = ipv4.groupValues[2].toIntOrNull() ?: return false
        val c = ipv4.groupValues[3].toIntOrNull() ?: return false
        val d = ipv4.groupValues[4].toIntOrNull() ?: return false
        if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
        return when {
            a == 10 -> true                           // RFC 1918 10.0.0.0/8
            a == 127 -> true                          // Loopback 127.0.0.0/8
            a == 169 && b == 254 -> true              // Link-local 169.254.0.0/16
            a == 172 && b in 16..31 -> true           // RFC 1918 172.16.0.0/12
            a == 192 && b == 168 -> true              // RFC 1918 192.168.0.0/16
            else -> false                             // CGNAT 100.64.0.0/10 blocked from cleartext (Tailscale must use HTTPS *.ts.net)
        }
    }

    fun isAllowedCloakEndpoint(url: String): Boolean {
        val uri = parseCleanOriginUri(url) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        val host = uri.host ?: return false
        return when (scheme) {
            "https" -> hasNonEmptySubdomain(host, ".ts.net") || isPrivateLanHost(host)
            "http" -> isPrivateLanHost(host)
            else -> false
        }
    }

    /**
     * Runtime DNS-rebinding guard for `.local` and hostname-based LAN endpoints:
     * verifies that every resolved [InetAddress] actually belongs to a private LAN / loopback / link-local range.
     */
    fun isResolvedPrivateLanAddress(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress) return true
        val bytes = address.address
        if (bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            // IPv6 Unique Local Address fc00::/7
            if ((b0 and 0xFE) == 0xFC) return true
        }
        return false
    }

    private fun parseCleanOriginUri(raw: String): URI? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val path = uri.rawPath.orEmpty()
        if (path.isNotEmpty() && path != "/") return null
        if (uri.host.isNullOrBlank()) return null
        return uri
    }

    /**
     * Pure RFC 4291 numeric IPv6 parser (zero DNS calls). Supports `::` compression
     * and embedded IPv4 tails (e.g. `::ffff:192.168.1.1`). Rejects any non-IPv6 hostname.
     */
    internal fun parseIpv6Bytes(raw: String): ByteArray? {
        val cleaned = raw.substringBefore('%')
        if (cleaned != raw || cleaned.isEmpty()) return null
        val doubleColonIdx = cleaned.indexOf("::")
        if (doubleColonIdx != -1 && cleaned.indexOf("::", doubleColonIdx + 2) != -1) return null

        val headGroups = mutableListOf<Int>()
        val tailGroups = mutableListOf<Int>()

        fun parseSegmentList(part: String, dest: MutableList<Int>): Boolean {
            if (part.isEmpty()) return true
            val segments = part.split(':')
            for (i in segments.indices) {
                val seg = segments[i]
                if (seg.isEmpty()) return false
                if (seg.contains('.')) {
                    if (i != segments.lastIndex) return false
                    val m = IPV4_REGEX.matchEntire(seg) ?: return false
                    val octets = (1..4).map { m.groupValues[it].toIntOrNull() ?: return false }
                    if (octets.any { it !in 0..255 }) return false
                    dest += (octets[0] shl 8) or octets[1]
                    dest += (octets[2] shl 8) or octets[3]
                } else {
                    if (seg.length > 4 || !seg.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return false
                    dest += seg.toInt(16)
                }
            }
            return true
        }

        if (doubleColonIdx == -1) {
            if (!parseSegmentList(cleaned, headGroups)) return null
            if (headGroups.size != 8) return null
        } else {
            val left = cleaned.substring(0, doubleColonIdx)
            val right = cleaned.substring(doubleColonIdx + 2)
            if (!parseSegmentList(left, headGroups)) return null
            if (!parseSegmentList(right, tailGroups)) return null
            if (headGroups.size + tailGroups.size >= 8) return null
        }

        val full = IntArray(8)
        for (i in headGroups.indices) full[i] = headGroups[i]
        val tailStart = 8 - tailGroups.size
        for (i in tailGroups.indices) full[tailStart + i] = tailGroups[i]

        val out = ByteArray(16)
        for (i in 0 until 8) {
            out[i * 2] = ((full[i] ushr 8) and 0xFF).toByte()
            out[i * 2 + 1] = (full[i] and 0xFF).toByte()
        }
        return out
    }
}
