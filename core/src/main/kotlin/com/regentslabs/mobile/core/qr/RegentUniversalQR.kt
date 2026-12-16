package com.regentslabs.mobile.core.qr

import com.regentslabs.mobile.core.model.AztecHandoffAction
import com.regentslabs.mobile.core.model.AztecNetworkKind
import com.regentslabs.mobile.core.model.BaseChain
import com.regentslabs.mobile.core.model.BaseUSDC
import com.regentslabs.mobile.core.model.CloakBonjourTxtRecord
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.network.RegentsJson
import com.regentslabs.mobile.core.security.BankingPiiGuard
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Shared LAN / Tailscale host allowlist enforced identically across Universal QR parsing,
 * Cloak Companion HTTP client, and StrictTransportInterceptor.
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
        val cleaned = raw.substringBefore('%') // reject or strip zone ID? Reject zone IDs in URLs:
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

/**
 * Universal QR & deep-link parser covering all 4 Regents QR families:
 * 1. RegentsAuth (regents.sh web sign-in + Cloak Desktop `/link?id=...` device link)
 * 2. CloakPairing (v1 & v2 LAN / Tailscale Cloak Desktop Companion pairing)
 * 3. AgentPairing (SIWA agent pairing codes in JSON, URL, scheme, or bare `ABCD-EFGH`)
 * 4. BasePayment (bare 0x, regentsmobile://pay|send, base:, EIP-681 ethereum: with uint256)
 */
object RegentUniversalQR {

    private val json: Json = RegentsJson.default
    private val BARE_AGENT_CODE_REGEX = Regex("^[A-Z0-9]{4}-[A-Z0-9]{4}$")
    private val CHALLENGE_ID_REGEX = Regex("^[A-Za-z0-9._-]{6,256}$")

    internal fun isTrustedRegentsHost(host: String): Boolean {
        val low = host.trim().lowercase(Locale.US)
        return low == "regents.sh" ||
            LanHostValidator.hasNonEmptySubdomain(low, ".regents.sh") ||
            low == "regents-mobile-server.fly.dev"
    }

    internal fun validateRegentsOriginHost(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val host: String = if (trimmed.contains("://")) {
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.rawUserInfo != null) return null
            if (uri.port != -1 && uri.port != 443) return null
            if (uri.rawQuery != null || uri.rawFragment != null) return null
            val path = uri.rawPath.orEmpty()
            if (path.isNotEmpty() && path != "/") return null
            uri.host?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
        } else {
            if (trimmed.any { it in "@/?#:" || it.isWhitespace() }) return null
            trimmed.lowercase(Locale.US)
        }
        return if (isTrustedRegentsHost(host)) host else null
    }

    @Serializable
    sealed interface Payload {

        @Serializable
        data class RegentsAuth(
            val challengeId: String,
            val sourceHost: String? = null,
            val isCloakDeviceLink: Boolean = false,
            val rawPayload: String,
        ) : Payload

        @Serializable
        data class CloakPairing(
            val pairingCode: String,
            val host: String,
            val port: Int = 17654,
            val endpointUrl: String,
            val tailscaleUrl: String? = null,
            val deviceName: String? = null,
            val fingerprint: String? = null,
            val platform: String? = null,
            val protocolVersion: Int = 2,
            val rawPayload: String,
        ) : Payload

        @Serializable
        data class AgentPairing(
            val code: String,
            val label: String? = null,
            val rawPayload: String,
        ) : Payload

        @Serializable
        data class BasePayment(
            val recipient: EvmAddress,
            val amount: BaseUSDC? = null,
            val memo: String? = null,
            val chainId: Long = BaseChain.CHAIN_ID,
            val rawPayload: String,
        ) : Payload

        @Serializable
        data class AztecHandoff(
            val sessionId: String,
            val action: String = "fund",
            val network: String = "aztec-sandbox",
            val fingerprint: String? = null,
            val expiresAt: String? = null,
            val rawPayload: String,
        ) : Payload

        @Serializable
        data class Unsupported(
            val reason: String,
            val rawPayload: String,
        ) : Payload
    }

    fun parse(rawInput: String): Payload {
        val raw = rawInput.trim()
        if (raw.isEmpty()) {
            return Payload.Unsupported("Empty QR payload.", raw)
        }

        // 1. JSON payloads (Cloak pairing, Agent pairing, Regents Auth)
        if (raw.startsWith("{") && raw.endsWith("}")) {
            // Nested values can be valid JSON without being valid QR fields.
            runCatching { parseJson(raw) }.getOrNull()?.let { return it }
        }

        // 2. Bare EVM 0x address
        EvmAddress.parse(raw)?.let { address ->
            return Payload.BasePayment(recipient = address, rawPayload = raw)
        }

        // 3. Bare 8-char SIWA agent code (e.g. ABCD-EFGH)
        val upper = raw.uppercase(Locale.US)
        if (BARE_AGENT_CODE_REGEX.matches(upper)) {
            return Payload.AgentPairing(code = upper, rawPayload = raw)
        }

        // 4. EIP-681 (`ethereum:[pay-]0x...[@chainId][/transfer?address=...&uint256=...]`)
        if (raw.startsWith("ethereum:", ignoreCase = true)) {
            return parseEip681(raw)
        }

        // 5. `base:` payment URI
        if (raw.startsWith("base:", ignoreCase = true)) {
            return parseBaseScheme(raw)
        }

        // 6. `siwa:` or `regent-pair:` agent pairing schemes
        if (raw.startsWith("siwa:", ignoreCase = true) || raw.startsWith("regent-pair:", ignoreCase = true)) {
            return parseAgentScheme(raw)
        }

        // 7. URI-based payloads (`regentsmobile://`, `cloak://`, `https://regents.sh/...`)
        val uri = runCatching { URI(raw) }.getOrNull()
        if (uri != null && uri.scheme != null) {
            return parseUri(uri, raw)
        }

        return Payload.Unsupported("Unrecognized QR format.", raw)
    }

    private fun parseJson(raw: String): Payload? {
        val obj = json.decodeFromString<JsonObject>(raw)
        val type = obj.str("type")?.lowercase(Locale.US)

        // Aztec / zk.money Revolut zkTLS handoff JSON (`aztec_handoff`, `aztec-handoff`, `cloak_aztec_handoff`)
        if (type == "aztec_handoff" || type == "aztec-handoff" || type == "cloak_aztec_handoff") {
            return buildAztecHandoff(
                sessionId = obj.str("sessionId") ?: obj.str("session_id") ?: obj.str("handoffId") ?: obj.str("id"),
                action = obj.str("action") ?: "fund",
                network = obj.str("network") ?: "aztec-sandbox",
                fingerprint = obj.str("fp") ?: obj.str("fingerprint"),
                expiresAt = obj.str("expiresAt") ?: obj.str("expires_at"),
                raw = raw,
            )
        }

        // Cloak pairing JSON (supports exact iOS v2 keys `invite`, `lan`, `server`, `bonjour`, `fp` + aliases)
        val pairingCode = obj.str("invite") ?: obj.str("pairingCode") ?: obj.str("pairing_code") ?: obj.str("token")
        val endpoint = obj.str("lan") ?: obj.str("endpoint") ?: obj.str("endpointUrl") ?: obj.str("url")
        val tailscale = obj.str("server") ?: obj.str("tailscaleUrl") ?: obj.str("tailscale") ?: obj.str("ts")
        val host = obj.str("host")
        if (type == "cloak-pair" || type == "cloak_pair" || (pairingCode != null && (endpoint != null || tailscale != null || host != null))) {
            return buildCloakPairing(
                code = pairingCode,
                endpoint = endpoint,
                host = host,
                port = obj["port"]?.jsonPrimitive?.intOrNull ?: 17654,
                tailscale = tailscale,
                deviceName = obj.str("deviceName") ?: obj.str("name") ?: obj.str("hostName"),
                fingerprint = obj.str("fingerprint") ?: obj.str("fp"),
                platform = obj.str("platform") ?: obj.str("os"),
                version = obj["v"]?.jsonPrimitive?.intOrNull ?: obj["version"]?.jsonPrimitive?.intOrNull ?: 2,
                raw = raw,
            )
        }

        // Regents QR Auth JSON
        val challengeId = obj.str("challengeId") ?: obj.str("challenge_id") ?: obj.str("challenge")
        if (type == "qr-auth" || type == "regents-auth" || type == "regents_qr_auth" || type == "qr_auth" || challengeId != null) {
            if (challengeId.isNullOrBlank() || !CHALLENGE_ID_REGEX.matches(challengeId)) {
                return Payload.Unsupported("Missing or malformed Regents sign-in challenge ID.", raw)
            }
            val originRaw = obj.str("origin") ?: obj.str("originHost") ?: obj.str("host") ?: "regents.sh"
            val validatedHost = validateRegentsOriginHost(originRaw)
                ?: return Payload.Unsupported("Refused sign-in QR from untrusted origin ($originRaw).", raw)
            return Payload.RegentsAuth(
                challengeId = challengeId,
                sourceHost = validatedHost,
                isCloakDeviceLink = obj.str("product")?.equals("cloak", ignoreCase = true) == true ||
                    obj.str("action")?.contains("link", ignoreCase = true) == true,
                rawPayload = raw,
            )
        }

        // SIWA Agent Pairing JSON
        val code = obj.str("code") ?: obj.str("pairingCode")
        if (type == "agent-pair" || type == "siwa" || code != null) {
            val normalized = normalizeAgentCode(code)
            if (normalized != null) {
                return Payload.AgentPairing(
                    code = normalized,
                    label = obj.str("label") ?: obj.str("name"),
                    rawPayload = raw,
                )
            }
        }
        return null
    }

    private fun parseUri(uri: URI, raw: String): Payload {
        val scheme = uri.scheme.lowercase(Locale.US)
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        val path = uri.path.orEmpty().lowercase(Locale.US)
        val params = parseQueryParams(uri.rawQuery)

        // Aztec / zk.money handoff via `regentsmobile://aztec-handoff?...`, `cloak://aztec-handoff?...`,
        // or `https://regents.sh/mobile/aztec-handoff?...`
        val isAztecUri = ((scheme == "regentsmobile" || scheme == "cloak") &&
            (host == "aztec-handoff" || path == "/aztec-handoff" || path.startsWith("/aztec-handoff/"))) ||
            (scheme == "https" && uri.rawUserInfo == null && (uri.port == -1 || uri.port == 443) &&
                isTrustedRegentsHost(host) && (path == "/mobile/aztec-handoff" || path.startsWith("/mobile/aztec-handoff/")))
        if (isAztecUri) {
            return buildAztecHandoff(
                sessionId = params["sessionId"] ?: params["session_id"] ?: params["id"]
                    ?: uri.path?.substringAfter("/aztec-handoff/", "")?.substringBefore('/')?.takeIf { it.isNotBlank() },
                action = params["action"] ?: "fund",
                network = params["network"] ?: "aztec-sandbox",
                fingerprint = params["fp"] ?: params["fingerprint"],
                expiresAt = params["expiresAt"] ?: params["expires_at"],
                raw = raw,
            )
        }

        // Cloak pairing via `regentsmobile://cloak-pair?invite=...&lan=...&server=...` or `cloak://pair?...`
        if ((scheme == "cloak" && (host == "pair" || path.startsWith("/pair"))) ||
            (scheme == "regentsmobile" && (host == "cloak-pair" || path.startsWith("/cloak-pair")))
        ) {
            return buildCloakPairing(
                code = params["invite"] ?: params["code"] ?: params["pairingCode"] ?: params["token"],
                endpoint = params["lan"] ?: params["endpoint"] ?: params["url"],
                host = params["host"] ?: params["ip"],
                port = params["port"]?.toIntOrNull() ?: 17654,
                tailscale = params["server"] ?: params["ts"] ?: params["tailscale"] ?: params["tailscaleUrl"],
                deviceName = params["name"] ?: params["deviceName"] ?: params["device"],
                fingerprint = params["fp"] ?: params["fingerprint"],
                platform = params["platform"] ?: params["os"],
                version = params["v"]?.toIntOrNull() ?: 2,
                raw = raw,
            )
        }

        // Agent pairing via `regentsmobile://pair-agent`, `https://regents.sh/mobile/pair-agent`, or `https://siwa.regents.sh/pair`
        if ((scheme == "regentsmobile" && (host == "pair-agent" || path.startsWith("/pair-agent"))) ||
            (scheme == "https" && uri.rawUserInfo == null && (uri.port == -1 || uri.port == 443) &&
                isTrustedRegentsHost(host) && (path.startsWith("/mobile/pair-agent") || (host == "siwa.regents.sh" && path.startsWith("/pair"))))
        ) {
            val code = normalizeAgentCode(params["code"] ?: uri.path?.substringAfterLast('/'))
                ?: return Payload.Unsupported("Invalid agent pairing code.", raw)
            return Payload.AgentPairing(
                code = code,
                label = params["label"] ?: params["name"],
                rawPayload = raw,
            )
        }

        // Base USDC payment via `regentsmobile://pay?...` or `regentsmobile://send?...`
        if (scheme == "regentsmobile" && (host == "pay" || host == "send")) {
            val toRaw = params["to"] ?: params["address"] ?: params["recipient"] ?: uri.path?.trim('/')
            val recipient = EvmAddress.parse(toRaw)
                ?: return Payload.Unsupported("Invalid Base recipient address.", raw)
            val amountParam = params["amount"]
            val microParam = params["microUnits"]
            val amount = when {
                amountParam != null -> BaseUSDC.parse(amountParam)
                    ?: return Payload.Unsupported("Invalid USDC amount in payment link.", raw)
                microParam != null -> BaseUSDC.fromAtomicString(microParam)
                    ?: return Payload.Unsupported("Invalid microUnits amount in payment link.", raw)
                else -> null
            }
            if (amount != null && amount.isZero) {
                return Payload.Unsupported("Invalid USDC amount in payment link.", raw)
            }
            val chainId = params["chainId"]?.toLongOrNull() ?: BaseChain.CHAIN_ID
            if (chainId != BaseChain.CHAIN_ID) {
                return Payload.Unsupported("Only Base mainnet (${BaseChain.CHAIN_ID}) payments are supported.", raw)
            }
            return Payload.BasePayment(
                recipient = recipient,
                amount = amount,
                memo = params["memo"] ?: params["note"],
                chainId = chainId,
                rawPayload = raw,
            )
        }

        // Regents web sign-in & Cloak desktop device link:
        // Supports `challengeId`, `challenge_id`, `challenge`, AND Cloak Desktop's `/link?id=...`
        if (scheme == "regentsmobile" && (host == "qr-auth" || host == "auth" || host == "link" || host == "device-link")) {
            val challenge = params["challengeId"] ?: params["challenge_id"] ?: params["challenge"] ?: params["id"]
                ?: uri.path?.trim('/')?.takeIf { it.isNotEmpty() }
            if (challenge.isNullOrBlank() || !CHALLENGE_ID_REGEX.matches(challenge)) {
                return Payload.Unsupported("Missing or malformed sign-in challenge ID.", raw)
            }
            val originRaw = params["origin"] ?: params["host"] ?: "regents.sh"
            val validatedHost = validateRegentsOriginHost(originRaw)
                ?: return Payload.Unsupported("Refused sign-in QR from untrusted origin ($originRaw).", raw)
            return Payload.RegentsAuth(
                challengeId = challenge,
                sourceHost = validatedHost,
                isCloakDeviceLink = host == "link" || host == "device-link" || params["product"].equals("cloak", ignoreCase = true),
                rawPayload = raw,
            )
        }

        if (scheme == "https") {
            if (uri.rawUserInfo != null || (uri.port != -1 && uri.port != 443)) {
                return Payload.Unsupported("Refused sign-in QR with untrusted URL authority.", raw)
            }
            if (isTrustedRegentsHost(host)) {
                val isLinkPath = path == "/link" || path.startsWith("/link/") || path.startsWith("/device-link") || path.startsWith("/mobile/device-link")
                val isAuthPath = path.contains("qr-auth") || path.contains("mobile/auth") || path.startsWith("/auth/qr") || isLinkPath
                val challenge = params["challengeId"]
                    ?: params["challenge_id"]
                    ?: params["challenge"]
                    ?: (if (isLinkPath) params["id"] else null)
                    ?: path.substringAfter("/qr-auth/", "").substringBefore('/').takeIf { it.isNotBlank() }
                    ?: path.substringAfter("/device-link/", "").substringBefore('/').takeIf { it.isNotBlank() }
                    ?: path.substringAfter("/link/", "").substringBefore('/').takeIf { it.isNotBlank() }

                if (isAuthPath && !challenge.isNullOrBlank() && CHALLENGE_ID_REGEX.matches(challenge)) {
                    val originRaw = params["origin"] ?: host
                    val validatedHost = validateRegentsOriginHost(originRaw)
                        ?: return Payload.Unsupported("Refused sign-in QR from untrusted origin ($originRaw).", raw)
                    return Payload.RegentsAuth(
                        challengeId = challenge,
                        sourceHost = validatedHost,
                        isCloakDeviceLink = isLinkPath || host.startsWith("cloak."),
                        rawPayload = raw,
                    )
                }
            }
        }

        return Payload.Unsupported("Unsupported URI: ${uri.scheme}://${uri.host.orEmpty()}", raw)
    }

    private fun buildAztecHandoff(
        sessionId: String?,
        action: String,
        network: String,
        fingerprint: String?,
        expiresAt: String?,
        raw: String,
    ): Payload {
        if (!BankingPiiGuard.isClean(raw)) {
            return Payload.Unsupported("Blocked Aztec handoff QR containing sensitive banking or secret data.", raw)
        }
        val cleanSessionId = sessionId?.trim().orEmpty()
        if (cleanSessionId.isEmpty() || !CHALLENGE_ID_REGEX.matches(cleanSessionId) || cleanSessionId.contains("..")) {
            return Payload.Unsupported("Invalid or missing Aztec handoff sessionId.", raw)
        }
        val resolvedAction = AztecHandoffAction.parse(action)
            ?: return Payload.Unsupported("Unsupported Aztec handoff action '$action'.", raw)
        val resolvedNetwork = AztecNetworkKind.parse(network)
        if (!resolvedNetwork.isPreview || AztecNetworkKind.isBlockedMainnetName(network)) {
            return Payload.Unsupported("Only Aztec Sandbox and Aztec Testnet preview handoffs are supported.", raw)
        }
        val cleanFp = fingerprint?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanFp != null && !CloakBonjourTxtRecord.isValidFingerprint(cleanFp)) {
            return Payload.Unsupported("Invalid desktop fingerprint in Aztec handoff QR.", raw)
        }
        val cleanExpires = expiresAt?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanExpires != null && runCatching { java.time.Instant.parse(cleanExpires) }.isFailure) {
            return Payload.Unsupported("Invalid RFC 3339 expiresAt timestamp in Aztec handoff QR.", raw)
        }
        return Payload.AztecHandoff(
            sessionId = cleanSessionId,
            action = resolvedAction.wire,
            network = resolvedNetwork.wire,
            fingerprint = cleanFp?.lowercase(Locale.US),
            expiresAt = cleanExpires,
            rawPayload = raw,
        )
    }

    private fun parseBaseScheme(raw: String): Payload {
        val body = raw.substringAfter(':').removePrefix("//")
        val targetPart = body.substringBefore('?').trim('/')
        val queryPart = body.substringAfter('?', "")
        val params = parseQueryParams(queryPart)

        val recipient = EvmAddress.parse(targetPart) ?: EvmAddress.parse(params["address"] ?: params["to"])
            ?: return Payload.Unsupported("Invalid Base address in base: QR.", raw)
        val amountParam = params["amount"]
        val uintParam = params["uint256"]
        val amount = when {
            amountParam != null -> BaseUSDC.parse(amountParam)
                ?: return Payload.Unsupported("Invalid amount in base: QR.", raw)
            uintParam != null -> BaseUSDC.fromAtomicString(uintParam)
                ?: return Payload.Unsupported("Invalid uint256 amount in base: QR.", raw)
            else -> null
        }
        if (amount != null && !amount.isPositive) {
            return Payload.Unsupported("Invalid amount in base: QR.", raw)
        }
        return Payload.BasePayment(
            recipient = recipient,
            amount = amount,
            memo = params["memo"],
            chainId = BaseChain.CHAIN_ID,
            rawPayload = raw,
        )
    }

    private fun parseAgentScheme(raw: String): Payload {
        val body = raw.substringAfter(':').removePrefix("//")
        val targetPart = body.substringBefore('?').trim('/')
        val params = parseQueryParams(body.substringAfter('?', ""))
        val code = normalizeAgentCode(params["code"] ?: targetPart)
            ?: return Payload.Unsupported("Invalid SIWA agent pairing code.", raw)
        return Payload.AgentPairing(
            code = code,
            label = params["label"] ?: params["name"],
            rawPayload = raw,
        )
    }

    /**
     * Parses EIP-681 `ethereum:[pay-]target[@chainId][/functionName][?params]`.
     * Supports direct address transfers AND Base USDC `/transfer?address=<to>&uint256=<microUnits>`.
     */
    private fun parseEip681(raw: String): Payload {
        val body = raw.substringAfter(':').removePrefix("pay-").removePrefix("PAY-")
        val pathAndTarget = body.substringBefore('?')
        val query = body.substringAfter('?', "")
        val params = parseQueryParams(query)

        val functionPart = pathAndTarget.substringAfter('/', "")
        val targetAndChain = pathAndTarget.substringBefore('/')
        val targetRaw = targetAndChain.substringBefore('@')
        val chainRaw = targetAndChain.substringAfter('@', "")

        val chainId = if (chainRaw.isNotEmpty()) {
            chainRaw.toLongOrNull() ?: return Payload.Unsupported("Invalid EIP-681 chainId '$chainRaw'.", raw)
        } else {
            BaseChain.CHAIN_ID
        }
        if (chainId != BaseChain.CHAIN_ID) {
            return Payload.Unsupported("Unsupported chainId $chainId; Regents supports Base mainnet (8453).", raw)
        }

        val targetAddress = EvmAddress.parse(targetRaw)
            ?: return Payload.Unsupported("Invalid EIP-681 target address.", raw)

        return if (functionPart.equals("transfer", ignoreCase = true)) {
            if (!targetAddress.equalsIgnoreCase(BaseChain.USDC_CONTRACT)) {
                return Payload.Unsupported(
                    "Unsupported ERC-20 contract ${targetAddress.shortened}; only Base USDC is supported.",
                    raw,
                )
            }
            val recipient = EvmAddress.parse(params["address"])
                ?: return Payload.Unsupported("Missing recipient address in EIP-681 USDC transfer.", raw)
            val amount = params["uint256"]?.let { BaseUSDC.fromAtomicString(it) }
            if (params["uint256"] != null && (amount == null || !amount.isPositive)) {
                return Payload.Unsupported("Invalid uint256 amount in EIP-681 USDC transfer.", raw)
            }
            Payload.BasePayment(
                recipient = recipient,
                amount = amount,
                memo = params["memo"],
                chainId = chainId,
                rawPayload = raw,
            )
        } else if (functionPart.isNotEmpty()) {
            Payload.Unsupported(
                "Unsupported EIP-681 contract call '/$functionPart'; only Base USDC transfers are supported.",
                raw,
            )
        } else if (params["value"] != null) {
            // EIP-681 `value=` on a bare address is native ETH in wei, NEVER Base USDC micro-units.
            Payload.Unsupported(
                "Native ETH payment request (value in wei) is not a Base USDC transfer.",
                raw,
            )
        } else {
            val amountParam = params["amount"]
            val amount = if (amountParam != null) {
                BaseUSDC.parse(amountParam)
                    ?: return Payload.Unsupported("Invalid amount in EIP-681 payment URL.", raw)
            } else {
                null
            }
            if (amount != null && !amount.isPositive) {
                return Payload.Unsupported("Invalid amount in EIP-681 payment URL.", raw)
            }
            Payload.BasePayment(
                recipient = targetAddress,
                amount = amount,
                memo = params["memo"],
                chainId = chainId,
                rawPayload = raw,
            )
        }
    }

    private fun buildCloakPairing(
        code: String?,
        endpoint: String?,
        host: String?,
        port: Int,
        tailscale: String?,
        deviceName: String?,
        fingerprint: String?,
        platform: String?,
        version: Int,
        raw: String,
    ): Payload {
        val cleanCode = code?.trim().orEmpty()
        if (cleanCode.length < 4) {
            return Payload.Unsupported("Missing or malformed Cloak pairing code.", raw)
        }
        val cleanPort = if (port in 1..65535) port else 17654
        val resolvedEndpoint = endpoint?.trim()?.takeIf { it.isNotEmpty() }
            ?: host?.trim()?.takeIf { it.isNotEmpty() }?.let { "http://$it:$cleanPort" }
            ?: tailscale?.trim()?.takeIf { it.isNotEmpty() }
            ?: return Payload.Unsupported("Cloak pairing QR is missing a LAN or Tailscale endpoint.", raw)

        if (!LanHostValidator.isAllowedCloakEndpoint(resolvedEndpoint)) {
            return Payload.Unsupported(
                "Blocked non-private Cloak endpoint. Only local LAN or HTTPS Tailscale (*.ts.net) endpoints are allowed.",
                raw,
            )
        }

        val validTailscale = tailscale?.trim()?.takeIf { it.isNotEmpty() }?.also { tsUrl ->
            if (!LanHostValidator.isTailscaleHttpsUrl(tsUrl)) {
                return Payload.Unsupported("Tailscale endpoint must use HTTPS on *.ts.net.", raw)
            }
        }

        val uri = URI(resolvedEndpoint)
        return Payload.CloakPairing(
            pairingCode = cleanCode,
            host = uri.host ?: host.orEmpty(),
            port = if (uri.port > 0) uri.port else cleanPort,
            endpointUrl = resolvedEndpoint.trimEnd('/'),
            tailscaleUrl = validTailscale?.trimEnd('/'),
            deviceName = deviceName?.trim()?.takeIf { it.isNotEmpty() },
            fingerprint = fingerprint?.trim()?.takeIf { it.isNotEmpty() },
            platform = platform?.trim()?.takeIf { it.isNotEmpty() },
            protocolVersion = version,
            rawPayload = raw,
        )
    }

    fun normalizeAgentCode(raw: String?): String? {
        val cleaned = raw?.trim()?.uppercase(Locale.US)?.replace(" ", "") ?: return null
        if (BARE_AGENT_CODE_REGEX.matches(cleaned)) return cleaned
        val stripped = cleaned.replace("-", "")
        if (stripped.length == 8 && stripped.all { it in 'A'..'Z' || it in '0'..'9' }) {
            return "${stripped.substring(0, 4)}-${stripped.substring(4, 8)}"
        }
        return null
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            val decodedKey = urlDecode(key)
            val decodedValue = urlDecode(value)
            if (decodedKey.isNotEmpty()) {
                result[decodedKey] = decodedValue
            }
        }
        return result
    }

    private fun urlDecode(s: String): String =
        runCatching { URLDecoder.decode(s, StandardCharsets.UTF_8.name()) }.getOrDefault(s)

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}
