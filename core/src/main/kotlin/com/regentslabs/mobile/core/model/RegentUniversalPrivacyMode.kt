package com.regentslabs.mobile.core.model

import kotlinx.serialization.Serializable

/**
 * Universal Privacy Mode mirroring Regents iOS 3.0's privacy posture controls.
 *
 * - [STANDARD]: Normal operation; Privacy Shield available for cloud chat routes.
 * - [DISCREET]: Masks balances in UI and enables Android FLAG_SECURE app-switcher curtain.
 * - [STRICT]: Forces FLAG_SECURE, requires biometric re-auth after 30s backgrounding,
 *   forces Privacy Shield on all cloud routes, and blocks cloud fallback unless explicitly approved.
 */
@Serializable
enum class RegentUniversalPrivacyMode(
    val title: String,
    val summary: String,
) {
    STANDARD(
        title = "Standard",
        summary = "Full balance display with optional Privacy Shield on cloud routes.",
    ),
    DISCREET(
        title = "Discreet",
        summary = "Hides balances on screen and blanks screenshots & app-switcher previews.",
    ),
    STRICT(
        title = "Strict",
        summary = "App-switcher curtain, biometric lock on resume, Privacy Shield locked on, and local-first routing.",
    );

    val hidesBalances: Boolean
        get() = this == DISCREET || this == STRICT

    val requiresSecureWindow: Boolean
        get() = this == DISCREET || this == STRICT

    val forcesPrivacyShield: Boolean
        get() = this == STRICT

    val prefersLocalOnly: Boolean
        get() = this == STRICT

    companion object {
        const val BACKGROUND_LOCK_GRACE_MS: Long = 30_000L
    }
}
