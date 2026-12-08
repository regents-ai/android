package com.regentslabs.mobile.core.security

import kotlinx.serialization.Serializable

/**
 * Local secret tripwire matching Regents iOS 3.0's 9 case-insensitive secret rules.
 * Blocks accidental secret exfiltration before any cloud prompt or Cloak metadata leaves the device.
 */
object SecretTripwire {

    enum class SecretRule(val id: String, val label: String) {
        PEM_PRIVATE_KEY("pem_private_key", "PEM private key"),
        ANTHROPIC_KEY("anthropic_key", "Anthropic API key"),
        STRIPE_LIVE_KEY("stripe_live_key", "Stripe live secret key"),
        OPENAI_KEY("openai_key", "OpenAI-style API key"),
        GITHUB_TOKEN("github_token", "GitHub personal access token"),
        AWS_ACCESS_KEY("aws_access_key", "AWS access key ID"),
        HEX_PRIVATE_KEY("hex_private_key", "64-hex private key"),
        SEED_PHRASE("seed_phrase", "Recovery seed phrase"),
        JWT_BEARER("jwt_bearer", "Bearer JWT token"),
    }

    @Serializable
    data class TripwireHit(
        val ruleId: String,
        val label: String,
        val preview: String,
    )

    private val rulePatterns: List<Pair<SecretRule, Regex>> = listOf(
        SecretRule.PEM_PRIVATE_KEY to Regex(
            """-----BEGIN\s+(?:[A-Z0-9 ]+\s+)?PRIVATE\s+KEY-----""",
            RegexOption.IGNORE_CASE,
        ),
        SecretRule.ANTHROPIC_KEY to Regex(
            """\bsk-ant-[A-Za-z0-9_-]{20,}\b""",
            RegexOption.IGNORE_CASE,
        ),
        SecretRule.STRIPE_LIVE_KEY to Regex(
            """\bsk_live_[A-Za-z0-9]{16,}\b""",
            RegexOption.IGNORE_CASE,
        ),
        SecretRule.OPENAI_KEY to Regex(
            """\bsk-(?!ant-)[A-Za-z0-9_-]{20,}\b""",
            RegexOption.IGNORE_CASE,
        ),
        SecretRule.GITHUB_TOKEN to Regex(
            """\bgh[pousr]_[A-Za-z0-9]{20,}\b""",
            RegexOption.IGNORE_CASE,
        ),
        SecretRule.AWS_ACCESS_KEY to Regex(
            """\bAKIA[0-9A-Z]{16}\b""",
            RegexOption.IGNORE_CASE,
        ),
        SecretRule.HEX_PRIVATE_KEY to Regex(
            """\b(?:private[_\s-]?key|privkey|secret[_\s-]?key|signing[_\s-]?key)\s*[:=]\s*(?:0x)?[0-9a-f]{64}\b""",
            RegexOption.IGNORE_CASE,
        ),
        SecretRule.SEED_PHRASE to Regex(
            """\b(?:seed\s*phrase|recovery\s*phrase|mnemonic(?:\s+phrase)?)\s*[:=]?\s*(?:[a-z]{3,12}[\s,]+){11,23}[a-z]{3,12}\b""",
            RegexOption.IGNORE_CASE,
        ),
        SecretRule.JWT_BEARER to Regex(
            """\bBearer\s+eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\b""",
            RegexOption.IGNORE_CASE,
        ),
    )

    fun scan(text: String): List<TripwireHit> {
        if (text.isBlank()) return emptyList()
        val hits = mutableListOf<TripwireHit>()
        val seenRules = mutableSetOf<String>()
        for ((rule, regex) in rulePatterns) {
            val match = regex.find(text) ?: continue
            if (seenRules.add(rule.id)) {
                hits += TripwireHit(
                    ruleId = rule.id,
                    label = rule.label,
                    preview = maskPreview(match.value),
                )
            }
        }
        return hits
    }

    fun hasSecrets(text: String): Boolean = scan(text).isNotEmpty()

    data class ScrubResult(
        val scrubbedText: String,
        val scrubbedCount: Int,
    )

    /**
     * Replaces every detected secret match with a deterministic `[REDACTED_<RULE>]` marker
     * so users can safely scrub accidental keys/tokens before submitting feedback.
     */
    fun scrub(text: String): ScrubResult {
        if (text.isBlank()) return ScrubResult(text, 0)
        var current = text
        var count = 0
        for ((rule, regex) in rulePatterns) {
            current = regex.replace(current) {
                count += 1
                "[REDACTED_${rule.id.uppercase()}]"
            }
        }
        return ScrubResult(scrubbedText = current, scrubbedCount = count)
    }

    private fun maskPreview(raw: String): String {
        val compact = raw.replace('\n', ' ').trim()
        return if (compact.length <= 12) {
            "••••••••"
        } else {
            "${compact.take(6)}…${compact.takeLast(4)}"
        }
    }
}

/**
 * Reversible local alias redaction map matching Regents iOS 3.0's exact token order:
 * 1. `[EMAIL_n]`
 * 2. `[ETH_n]`
 * 3. `[ENS_n]`
 * 4. `[IP_n]` (excluding loopback `127.*` and `0.0.0.0`)
 * 5. `[ENTITY_n]` (custom user-defined private entities, matched longest-first)
 */
class RedactionMap {

    @Serializable
    data class Entry(
        val placeholder: String,
        val original: String,
        val kind: String,
    )

    @Serializable
    data class Result(
        val redactedText: String,
        val entries: List<Entry>,
    ) {
        val redactionCount: Int get() = entries.size
        val summary: String
            get() = when (redactionCount) {
                0 -> "No local substitutions"
                1 -> "1 private item shielded"
                else -> "$redactionCount private items shielded"
            }
    }

    private val placeholderToOriginal = LinkedHashMap<String, String>()
    private val originalLowerToPlaceholder = LinkedHashMap<String, String>()
    private val counters = mutableMapOf<String, Int>()

    fun redact(
        text: String,
        customEntities: List<String> = emptyList(),
    ): Result {
        if (text.isEmpty()) return Result(text, emptyList())
        val turnEntries = mutableListOf<Entry>()
        var current = text

        // 1. Emails
        current = EMAIL_REGEX.replace(current) { match ->
            register(match.value, "EMAIL", turnEntries)
        }

        // 2. Ethereum / Base 0x addresses
        current = ETH_ADDRESS_REGEX.replace(current) { match ->
            register(match.value, "ETH", turnEntries)
        }

        // 3. ENS names (*.eth)
        current = ENS_REGEX.replace(current) { match ->
            register(match.value, "ENS", turnEntries)
        }

        // 4. IPv4 addresses (skip 127.* and 0.0.0.0)
        current = IPV4_REGEX.replace(current) { match ->
            val ip = match.value
            if (ip.startsWith("127.") || ip == "0.0.0.0" || !isValidIpv4(ip)) {
                ip
            } else {
                register(ip, "IP", turnEntries)
            }
        }

        // 5. Custom entities (longest-first, case-insensitive)
        val sortedEntities = customEntities
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }
            .sortedByDescending { it.length }

        for (entity in sortedEntities) {
            val escaped = Regex.escape(entity)
            val boundaryPrefix = if (entity.first().isLetterOrDigit()) """\b""" else ""
            val boundarySuffix = if (entity.last().isLetterOrDigit()) """\b""" else ""
            val regex = Regex("$boundaryPrefix$escaped$boundarySuffix", RegexOption.IGNORE_CASE)
            current = regex.replace(current) { match ->
                register(match.value, "ENTITY", turnEntries)
            }
        }

        return Result(
            redactedText = current,
            entries = turnEntries.distinctBy { it.placeholder },
        )
    }

    val isEmpty: Boolean
        get() = placeholderToOriginal.isEmpty()

    /**
     * Restores all `[KIND_n]` placeholders in an assistant reply back to their original local text.
     */
    fun restore(text: String): String {
        if (placeholderToOriginal.isEmpty() || text.isEmpty()) return text
        var restored = text
        // Longest placeholder keys first to prevent prefix collisions like [ETH_1] vs [ETH_10].
        for ((placeholder, original) in placeholderToOriginal.entries.sortedByDescending { it.key.length }) {
            restored = restored.replace(placeholder, original)
        }
        return restored
    }

    /**
     * Creates an O(N) incremental streaming restorer so SSE chunks do not re-scan the entire
     * accumulated string on every token while still handling placeholders split across chunk boundaries.
     */
    fun createStreamingRestorer(): StreamingRestorer = StreamingRestorer(this)

    class StreamingRestorer(private val map: RedactionMap) {
        private val committed = StringBuilder()
        private var pendingTail: String = ""

        fun append(chunk: String): String {
            if (chunk.isEmpty()) return currentText()
            if (map.isEmpty) {
                committed.append(chunk)
                return committed.toString()
            }
            val combined = pendingTail + chunk
            val restored = map.restore(combined)
            val openBracketIdx = restored.lastIndexOf('[')
            if (openBracketIdx >= 0 && restored.indexOf(']', openBracketIdx) < 0 &&
                (restored.length - openBracketIdx) <= MAX_PLACEHOLDER_HOLD_LEN
            ) {
                committed.append(restored, 0, openBracketIdx)
                pendingTail = restored.substring(openBracketIdx)
            } else {
                committed.append(restored)
                pendingTail = ""
            }
            return currentText()
        }

        fun finish(): String {
            if (pendingTail.isNotEmpty()) {
                committed.append(map.restore(pendingTail))
                pendingTail = ""
            }
            return committed.toString()
        }

        fun currentText(): String = if (pendingTail.isEmpty()) committed.toString() else committed.toString() + pendingTail

        companion object {
            private const val MAX_PLACEHOLDER_HOLD_LEN = 20
        }
    }

    fun snapshot(): List<Entry> = placeholderToOriginal.map { (placeholder, original) ->
        val kind = placeholder.removePrefix("[").substringBefore("_")
        Entry(placeholder = placeholder, original = original, kind = kind)
    }

    fun clear() {
        placeholderToOriginal.clear()
        originalLowerToPlaceholder.clear()
        counters.clear()
    }

    private fun register(original: String, kind: String, turnEntries: MutableList<Entry>): String {
        val key = "$kind:${original.lowercase()}"
        val existing = originalLowerToPlaceholder[key]
        if (existing != null) {
            turnEntries += Entry(placeholder = existing, original = placeholderToOriginal.getValue(existing), kind = kind)
            return existing
        }
        val next = (counters[kind] ?: 0) + 1
        counters[kind] = next
        val placeholder = "[${kind}_$next]"
        placeholderToOriginal[placeholder] = original
        originalLowerToPlaceholder[key] = placeholder
        turnEntries += Entry(placeholder = placeholder, original = original, kind = kind)
        return placeholder
    }

    companion object {
        private val EMAIL_REGEX = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
        private val ETH_ADDRESS_REGEX = Regex("""\b0x[0-9a-fA-F]{40}\b""")
        private val ENS_REGEX = Regex("""\b[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.eth\b""")
        private val IPV4_REGEX = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")

        private fun isValidIpv4(ip: String): Boolean {
            val parts = ip.split('.')
            if (parts.size != 4) return false
            return parts.all { part ->
                val n = part.toIntOrNull()
                n != null && n in 0..255
            }
        }
    }
}

/**
 * Policy gate evaluating outbound chat turns against SecretTripwire and reversible RedactionMap.
 */
object PrivacyShieldPolicy {

    sealed interface OutboundDecision {
        data class Ready(
            val outboundText: String,
            val redactionCount: Int,
            val redactions: List<RedactionMap.Entry>,
            val bypassedTripwire: Boolean = false,
        ) : OutboundDecision

        data class BlockedByTripwire(
            val hits: List<SecretTripwire.TripwireHit>,
        ) : OutboundDecision
    }

    fun prepareOutbound(
        rawText: String,
        redactionMap: RedactionMap,
        isCloudRoute: Boolean,
        privacyShieldEnabled: Boolean,
        customEntities: List<String> = emptyList(),
        allowTripwireOverride: Boolean = false,
    ): OutboundDecision {
        if (!isCloudRoute) {
            // Local on-device and local Cloak Desktop LAN routes never require cloud redaction.
            return OutboundDecision.Ready(
                outboundText = rawText,
                redactionCount = 0,
                redactions = emptyList(),
            )
        }
        val hits = SecretTripwire.scan(rawText)
        if (hits.isNotEmpty() && !allowTripwireOverride) {
            return OutboundDecision.BlockedByTripwire(hits)
        }
        if (!privacyShieldEnabled) {
            return OutboundDecision.Ready(
                outboundText = rawText,
                redactionCount = 0,
                redactions = emptyList(),
                bypassedTripwire = hits.isNotEmpty(),
            )
        }
        val result = redactionMap.redact(rawText, customEntities)
        return OutboundDecision.Ready(
            outboundText = result.redactedText,
            redactionCount = result.redactionCount,
            redactions = result.entries,
            bypassedTripwire = hits.isNotEmpty(),
        )
    }
}

/**
 * Rejects host-path leaks and secrets inside Cloak Desktop payloads and `.cloakvault` Guardian metadata.
 */
object CloakRedactionGuard {

    private val FORBIDDEN_PATH_TOKENS = listOf(
        "/Users/",
        "/var/",
        "C:\\Users\\",
        "\\AppData\\",
        "/home/",
        "file://",
    )

    fun findViolations(text: String): List<String> {
        val violations = mutableListOf<String>()
        for (token in FORBIDDEN_PATH_TOKENS) {
            if (text.contains(token, ignoreCase = true)) {
                violations += "Forbidden host path prefix detected: $token"
            }
        }
        for (hit in SecretTripwire.scan(text)) {
            violations += "Secret material detected: ${hit.label}"
        }
        return violations
    }

    fun isClean(text: String): Boolean = findViolations(text).isEmpty()
}
