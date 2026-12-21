package com.regentslabs.mobile.core.model

/**
 * Appearance selector matching Regents iOS Yukon Design System:
 * - [YUKON_PAPER]: Default warm architectural stone paper (`#F3F0ED`) with pure `#FFFFFF` editorial cards.
 * - [OBSIDIAN]: Optional high-contrast obsidian dark mode (`#121214`).
 * - [SYSTEM]: Follows the Android system dark-theme toggle.
 *
 * Lives in `core.model` so `data.local.PreferencesRepository` never imports Compose `ui.theme`.
 */
enum class RegentAppearance(val label: String) {
    YUKON_PAPER("Yukon Paper"),
    OBSIDIAN("Obsidian"),
    SYSTEM("System"),
}
