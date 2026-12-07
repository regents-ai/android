package com.regentslabs.mobile.core.qr

import java.net.URI
import java.util.Locale

/**
 * First-party app deep links fired by Home Screen Widgets, Ongoing Notifications,
 * Dynamic Launcher Shortcuts, and Coinbase Hosted Onramp return redirects (`regentsmobile://...`).
 */
sealed interface RegentsAppLink {
    data object OpenChat : RegentsAppLink
    data object OpenWallet : RegentsAppLink
    data object OpenScanner : RegentsAppLink
    data object OpenSendUsdc : RegentsAppLink
    data object OpenRequests : RegentsAppLink
    data object OpenSettings : RegentsAppLink
    data object OnrampReturn : RegentsAppLink
    data class ExternalOrQr(val raw: String) : RegentsAppLink

    companion object {
        fun parse(rawUri: String): RegentsAppLink {
            val trimmed = rawUri.trim()
            if (!trimmed.startsWith("regentsmobile://", ignoreCase = true)) {
                return ExternalOrQr(trimmed)
            }
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return ExternalOrQr(trimmed)
            val host = uri.host?.lowercase(Locale.US).orEmpty()
            val path = uri.path?.trim('/')?.lowercase(Locale.US).orEmpty()
            val hasQuery = !uri.rawQuery.isNullOrBlank()
            return when {
                host == "chat" && !hasQuery -> OpenChat
                host == "wallet" && !hasQuery -> OpenWallet
                host == "scan" && !hasQuery -> OpenScanner
                host == "send" && !hasQuery -> OpenSendUsdc
                host == "requests" && !hasQuery -> OpenRequests
                host == "settings" && !hasQuery -> OpenSettings
                host == "onramp-return" || path == "onramp-return" -> OnrampReturn
                else -> ExternalOrQr(trimmed)
            }
        }
    }
}
