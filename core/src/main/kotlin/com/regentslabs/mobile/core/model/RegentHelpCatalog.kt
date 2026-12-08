package com.regentslabs.mobile.core.model

/**
 * Contextual per-screen help catalog for Regents Android (paired 1:1 with iOS).
 * Each screen opens the Help & Feedback sheet pre-populated for the active view
 * and tags outbound feedback submissions with [activeViewTag] (<= 80 chars).
 */
data class HelpTip(
    val title: String,
    val detail: String,
)

enum class RegentHelpTopic(
    val screenTitle: String,
    val activeViewTag: String,
    val summary: String,
    val privacyNote: String,
    val tips: List<HelpTip>,
) {
    CHAT(
        screenTitle = "Chat",
        activeViewTag = "Android · Chat",
        summary = "Private AI chat across on-device Gemma 3 (offline), paired Cloak Desktop mesh models, Venice Private/TEE, and Boundless MPP.",
        privacyNote = "On-device chats send 0 bytes off your phone. Cloud chats run Secret Tripwire and Privacy Shield redaction before anything leaves.",
        tips = listOf(
            HelpTip("Switch models anytime", "Tap the top pill to swap between Offline On-Device, Cloak Desktop LAN/Tailscale, Venice, and Boundless."),
            HelpTip("Offline resilience", "Prompts sent with no signal queue safely in the offline outbox — run them locally right away or send when back online."),
            HelpTip("Attach docs & inspect sends", "Attach PDFs/text/images locally, review outbound cloud prompts before sending, and inspect exact receipts."),
            HelpTip("Cloak Control Deck", "Open the ⋯ menu to manage your paired desktop, pull transcripts, or tune sampling and system prompts."),
        ),
    ),
    WALLET(
        screenTitle = "Base Wallet",
        activeViewTag = "Android · Base Wallet",
        summary = "Your gasless Base Smart Account USDC vault, connected Venice/Cloak balances, deposits, cash outs, and transaction activity.",
        privacyNote = "Every transfer and top-up requires explicit biometric Slide-to-Sign confirmation. Keys remain hardware-backed in Keystore & Privy TEE.",
        tips = listOf(
            HelpTip("Send, Receive & Fund", "Use the action discs to send Base USDC, share your receive QR, or fund/cash out with Coinbase."),
            HelpTip("Balance Shield", "Tap the eye icon at the top right to mask balances across the wallet, activity rows, and home-screen widget."),
            HelpTip("Connected Vaults", "Expand Connected Vaults to inspect Boundless Tempo, Surplus Base, Venice DIEM, and paired Cloak Desktop balances."),
            HelpTip("Universal QR Scanner", "Tap the top-left QR icon to pay a Base 0x address, approve a regents.sh sign-in, or pair Cloak Desktop."),
        ),
    ),
    AGENTS(
        screenTitle = "Agents",
        activeViewTag = "Android · Agents",
        summary = "Manage SIWA-paired AI agents, enforce daily USDC spend guardrails, pause spending, and launch Cloak/Techtree agent tools.",
        privacyNote = "Paired agents use scoped SIWA keys and can never move your funds without matching your per-agent guardrail or biometric approval.",
        tips = listOf(
            HelpTip("Pair a new agent", "Tap + at the top right to enter a SIWA pairing code or scan a pairing QR from your agent CLI or regents.sh."),
            HelpTip("Spend guardrails", "Tap any agent to set daily auto-approve caps, biometric thresholds, or pause an agent immediately."),
            HelpTip("Cloak Screenshot Search", "Search local screenshots on your paired Cloak Desktop over LAN or Tailscale without uploading them to any cloud."),
            HelpTip("Tweet Writer", "Start or check Techtree tweet-writer-v5 writing model training orders linked to your Regents account."),
        ),
    ),
    REQUESTS(
        screenTitle = "Requests",
        activeViewTag = "Android · Requests",
        summary = "Your biometric approval queue for pending agent USDC payment requests and Cloak Desktop remote signing prompts.",
        privacyNote = "Nothing settles automatically above your guardrail — every queued request shows exact recipient, amount, and policy status before you slide to sign.",
        tips = listOf(
            HelpTip("Review before sliding", "Tap any pending request to inspect the merchant/agent, amount, and spend-policy check before approving or declining."),
            HelpTip("Cloak remote approvals", "When paired with Cloak Desktop, high-trust desktop approvals surface here so you can approve or deny from your phone."),
            HelpTip("Pull latest queue", "Tap the refresh icon at the top right to fetch newly arrived requests when moving off low-signal networks."),
        ),
    ),
    SETTINGS(
        screenTitle = "Settings & Privacy",
        activeViewTag = "Android · Settings & Privacy",
        summary = "Control Universal Privacy Mode, custom redaction terms, local encrypted memory, offline models, Quick Settings tiles, and device health.",
        privacyNote = "All settings, API keys, and USER.md / MEMORY.md files are encrypted locally with Android Keystore AES-256-GCM.",
        tips = listOf(
            HelpTip("Master Privacy Mode", "Toggle Master Privacy Mode to engage all 4 shields at once — turning it off restores your previous custom baseline."),
            HelpTip("Local offline models", "Download Gemma 3 4B weights over Wi-Fi (with automatic metered-cellular warnings) for 100% airplane-mode inference."),
            HelpTip("Quick Settings tiles", "Pin Instant Private Chat and Privacy Lock tiles right into Android's notification shade for 1-tap access."),
            HelpTip("Local memory docs", "Edit USER.md and MEMORY.md locally so your assistant remembers preferences without storing them in the cloud."),
        ),
    ),
    UNIFIED_ACTIVITY(
        screenTitle = "Unified Activity",
        activeViewTag = "Android · Unified Activity",
        summary = "Merged ledger of deposits, cash outs, agent USDC payments, and Cloak refills with instant filters and portable exports.",
        privacyNote = "CSV and JSON exports are generated on-device with formula-injection neutralization and shared only where you choose.",
        tips = listOf(
            HelpTip("Filter by type", "Use the filter pills to isolate Deposits, Cash Outs, Agent payments, or Cloak refills."),
            HelpTip("Export records", "Tap CSV or JSON in the header to export your activity history for accounting or audits."),
            HelpTip("Verify on BaseScan", "Tap any settled on-chain entry to inspect its verified transaction hash on BaseScan."),
        ),
    ),
    SCREENSHOT_SEARCH(
        screenTitle = "Find Screenshots",
        activeViewTag = "Android · Screenshot Search",
        summary = "Privately search screenshots stored on your paired Cloak Desktop over your local network or Tailscale.",
        privacyNote = "Queries and preview thumbnails travel directly between your phone and your paired desktop — never via a third-party search index.",
        tips = listOf(
            HelpTip("Pick a folder scope", "Tap Folders to refresh authorized desktop folders, or search across all authorized screenshot folders at once."),
            HelpTip("On-demand previews", "Tap a match to fetch its preview image on demand to conserve mobile bandwidth."),
            HelpTip("Requires Cloak Desktop", "Pair Cloak Desktop from the Chat Cloak Control Deck if no desktop is connected yet."),
        ),
    ),
    WRITING_TRAINING(
        screenTitle = "Tweet Writer",
        activeViewTag = "Android · Tweet Writer",
        summary = "Create and track Techtree tweet-writer-v5 writing adapter training orders tied to your Regents identity.",
        privacyNote = "Draft orders open on your verified Techtree account page so you control which writing samples are uploaded.",
        tips = listOf(
            HelpTip("Start a draft order", "Tap Start Draft Order to initialize a new tweet-writer-v5 run, then upload samples on Techtree."),
            HelpTip("Track live status", "Tap Refresh to update order progress or tap any order row to open its full status page."),
        ),
    ),
    GUARDIAN_VAULT(
        screenTitle = "Cloak Vault Guardian",
        activeViewTag = "Android · Cloak Vault Guardian",
        summary = "Holds an HMAC-SHA256 verified, encrypted .cloakvault recovery backup from your paired Cloak Desktop sealed in Android Keystore.",
        privacyNote = "The sealed bundle stays encrypted inside Android hardware Keystore and requires biometric verification before displaying an offline recovery QR.",
        tips = listOf(
            HelpTip("Sync from desktop", "Tap Sync Now while on LAN or Tailscale with Cloak Desktop to store an encrypted recovery snapshot."),
            HelpTip("Offline QR recovery", "Verify with biometrics to display the offline .cloakvault QR if you ever need to restore your desktop vault."),
            HelpTip("Delete anytime", "Remove the local recovery backup from Android Keystore whenever you want with Delete Backup."),
        ),
    ),
}
