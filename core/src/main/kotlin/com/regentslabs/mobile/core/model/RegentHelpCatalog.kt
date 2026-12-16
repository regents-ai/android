package com.regentslabs.mobile.core.model

/**
 * Contextual per-screen and per-sheet help catalog for Regents Android (1:1 parity with iOS Build 24).
 * Each screen and modal opens the Help & Feedback sheet pre-populated for the active view
 * and tags outbound Sentinel feedback submissions with [activeViewTag] (<= 80 chars).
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
    val offlineNote: String,
    val tips: List<HelpTip>,
    val exposesFinancialBalances: Boolean = false,
) {
    CHAT(
        screenTitle = "Chat",
        activeViewTag = "Android · Chat",
        summary = "Private AI conversations powered by on-device Gemma 4 (offline), paired Cloak Desktop mesh models, Venice Private/TEE, and Boundless MPP.",
        privacyNote = "On-device chats send 0 bytes off your phone. Cloud chats run Secret Tripwire and Privacy Shield redaction before anything leaves.",
        offlineNote = "Airplane Mode: On-device Gemma 4 runs with zero internet once downloaded; LAN Cloak works on local Wi-Fi without internet.",
        tips = listOf(
            HelpTip("Switch models anytime", "Tap the top pill to swap between Offline On-Device, Cloak Desktop LAN/Tailscale, Venice Private, and Boundless MPP."),
            HelpTip("Offline resilience", "Prompts sent with no signal queue safely in the offline outbox — run them locally right away or send when back online."),
            HelpTip("Attach docs & inspect sends", "Attach PDFs/text/images locally, review outbound cloud prompts before sending, and inspect exact immutable receipts."),
            HelpTip("Cloak Control Deck", "Open the ⋯ menu to manage your paired desktop, pull transcripts, or tune sampling and system prompts."),
        ),
    ),
    WALLET(
        screenTitle = "Base Wallet",
        activeViewTag = "Android · Base Wallet",
        summary = "Your Base USDC wallet, connected Venice/Cloak balances, Coinbase funding, cash outs, and transaction activity.",
        privacyNote = "Every transfer and top-up requires explicit biometric Slide-to-Sign confirmation. Keys remain hardware-backed in Keystore & Privy TEE.",
        offlineNote = "Airplane Mode: Your last synced balances, Receive QR, agents, and activity stay readable locally; reconnect to sign or send.",
        exposesFinancialBalances = true,
        tips = listOf(
            HelpTip("Base Mainnet USDC Wallet", "Sends execute directly on Base Mainnet from your active Privy wallet. Keep a small Base ETH balance for network gas unless Privy gas sponsorship is active."),
            HelpTip("Send, Receive & Fund", "Use the action discs to send Base USDC, share your receive QR, or fund/cash out with Coinbase."),
            HelpTip("Balance Privacy Shield", "Tap the eye icon at the top right to mask balances across the wallet, activity rows, and home-screen widget."),
            HelpTip("Universal QR Scanner", "Tap the top-left QR icon to pay a Base 0x address, approve a regents.sh sign-in, or pair Cloak Desktop."),
        ),
    ),
    AGENTS(
        screenTitle = "Agents",
        activeViewTag = "Android · Agents",
        summary = "Pair AI agents via one-time SIWA codes, track Base balances, enforce daily spend guardrails, and search paired desktop folders.",
        privacyNote = "Paired agents use scoped SIWA keys and can never move your funds without matching your per-agent guardrail or biometric approval.",
        offlineNote = "Airplane Mode: Saved agent lists, addresses, and cached balances stay readable locally; reconnect to pair, rename, or refresh.",
        exposesFinancialBalances = true,
        tips = listOf(
            HelpTip("Pair a new agent", "Tap + at the top right to generate or enter a one-time SIWA pairing code, or add an address-only Base wallet to watch."),
            HelpTip("Spend guardrails", "Tap any agent to set daily auto-approve caps, biometric thresholds, rename, or pause spending immediately."),
            HelpTip("Cloak Desktop & Screenshots", "Connect Cloak Desktop to run larger local models and search approved desktop folders over LAN or Tailscale."),
        ),
    ),
    REQUESTS(
        screenTitle = "Requests",
        activeViewTag = "Android · Requests",
        summary = "Every agent payment request and Cloak Desktop remote signing prompt waits here for your explicit review and biometric Slide-to-Sign.",
        privacyNote = "Nothing settles automatically above your guardrail — every queued request shows exact recipient, amount, and policy status before you sign.",
        offlineNote = "Airplane Mode: Last synced requests stay readable locally; reconnect (or join desktop Wi-Fi) to approve or decline.",
        exposesFinancialBalances = true,
        tips = listOf(
            HelpTip("Review before sliding", "Tap any pending request to inspect the merchant/agent, amount, calldata check, and spend-policy status before approving or declining."),
            HelpTip("Cloak remote approvals", "When paired with Cloak Desktop, high-trust desktop approvals surface here so you can co-sign or reject from Android."),
            HelpTip("Pull latest queue", "Tap the refresh icon at the top right to fetch newly arrived requests when moving off low-signal networks."),
        ),
    ),
    CONTROL_DECK(
        screenTitle = "Control Deck",
        activeViewTag = "Android · Control Deck",
        summary = "Inspect device RAM and thermal telemetry, switch paired Cloak Desktop models, control Cloak Incognito apps and idle earn, and hand off chat threads.",
        privacyNote = "Desktop communication runs LAN-first or over your private Tailscale tailnet with mutual HMAC authentication — never proxied through third-party clouds.",
        offlineNote = "Airplane Mode: Local device telemetry works offline; paired Cloak Desktop actions work over local Wi-Fi without internet.",
        tips = listOf(
            HelpTip("Desktop mesh models", "Refresh and pick any model installed on your Mac, Windows, or Linux Cloak Desktop directly from Android."),
            HelpTip("Remote safety controls", "Pause Cloak Incognito connected apps, stop idle earn, or lock your desktop to Local Only in one tap."),
            HelpTip("Push & pull threads", "Hand off your active mobile thread to desktop or pull desktop transcripts onto Android over encrypted LAN."),
        ),
    ),
    SETTINGS(
        screenTitle = "Settings & Privacy",
        activeViewTag = "Android · Settings & Privacy",
        summary = "Control Universal Privacy Mode, Biometric App Lock, custom redaction terms, local encrypted memory, offline models, Quick Settings tiles, and diagnostics.",
        privacyNote = "All settings, API keys, and USER.md / MEMORY.md files are encrypted locally with Android Keystore AES-256-GCM.",
        offlineNote = "Airplane Mode: Keystore recovery shards, encrypted chat histories, local memory docs, and privacy locks work 100% offline.",
        tips = listOf(
            HelpTip("Master Privacy Mode", "Toggle Master Privacy Mode to engage all 4 shields at once — turning it off restores your previous custom baseline."),
            HelpTip("Local offline models", "Download Gemma 4 E2B/E4B, MiniCPM5, or Qwen 2.5 1.5B weights over Wi-Fi (with automatic metered-cellular warnings) for 100% airplane-mode inference."),
            HelpTip("Quick Settings tiles", "Add Regents Chat to start a new chat with your current model. Add Regents Privacy to toggle Privacy Mode and see how many shields are on."),
            HelpTip("Local memory docs", "Edit USER.md and MEMORY.md locally so your assistant remembers preferences without storing them in the cloud."),
        ),
    ),
    MODEL_PICKER(
        screenTitle = "Models",
        activeViewTag = "Android · Model Picker",
        summary = "Tap a model to select it for Chat. The selected model appears first. Download saves the model without changing your selection.",
        privacyNote = "On-device models run on your phone. Cloak Desktop uses your paired computer. Venice and Boundless process requests in the cloud.",
        offlineNote = "Use Import file to install a saved .litertlm file offline. Replace from file keeps your current model until the new file passes the size and SHA-256 checks.",
        tips = listOf(
            HelpTip("On-device models", "Choose Nanbeige 4.3 3B, Gemma 4 E2B or E4B, MiniCPM5 15B-A2.5B, or Qwen 2.5 1.5B. Check the RAM tier before downloading."),
            HelpTip("Reasoning", "Models marked Think enable reasoning automatically. Tap Reasoning on a reply to see it when available."),
            HelpTip("Cloak Desktop", "Open Control Deck from the Chat menu to pair a computer over Wi-Fi or Tailscale."),
        ),
    ),
    GUARDIAN_VAULT(
        screenTitle = "Cloak Vault Guardian",
        activeViewTag = "Android · Cloak Vault Guardian",
        summary = "Holds an HMAC-SHA256 verified, encrypted .cloakvault recovery backup from your paired Cloak Desktop sealed in Android Keystore.",
        privacyNote = "The sealed bundle stays encrypted inside Android hardware Keystore and requires biometric verification before displaying an offline recovery QR.",
        offlineNote = "Airplane Mode: Revealing your sealed recovery QR from Android Keystore works 100% offline.",
        tips = listOf(
            HelpTip("Sync from desktop", "Tap Sync Now while on LAN or Tailscale with Cloak Desktop to store an encrypted recovery snapshot."),
            HelpTip("Offline QR recovery", "Verify with biometrics to display the offline .cloakvault QR if you ever need to restore your desktop vault."),
            HelpTip("Delete anytime", "Remove the local recovery backup from Android Keystore whenever you want with Delete Backup."),
        ),
    ),
    UNIFIED_ACTIVITY(
        screenTitle = "Unified Activity",
        activeViewTag = "Android · Unified Activity",
        summary = "Merged ledger of deposits, cash outs, agent USDC payments, and Cloak refills with instant filters and portable exports.",
        privacyNote = "CSV and JSON exports are generated on-device with formula-injection neutralization and shared only where you choose.",
        offlineNote = "Airplane Mode: Cached activity rows and CSV/JSON exports work offline; opening BaseScan links requires a network connection.",
        exposesFinancialBalances = true,
        tips = listOf(
            HelpTip("Filter by type", "Use the filter pills to isolate Deposits, Cash Outs, Agent payments, or Cloak refills."),
            HelpTip("Export records", "Tap CSV or JSON in the header to export your activity history for accounting or audits."),
            HelpTip("Verify on BaseScan", "Tap any settled on-chain entry to inspect its verified transaction hash on BaseScan."),
        ),
    ),
    SIGN_IN(
        screenTitle = "Sign In",
        activeViewTag = "Android · Sign In",
        summary = "Sign in with Google, Passkey, email, or SMS to open your Base Smart Account. On-device chat needs no sign-in.",
        privacyNote = "You can dismiss Sign In anytime to chat privately on-device or pair Cloak Desktop without creating a cloud account.",
        offlineNote = "Requires a network connection to authenticate; close this sheet anytime to use offline chat.",
        tips = listOf(
            HelpTip("Chat without signing in", "Close this sheet anytime to use On-Device offline chat or scan a Cloak Desktop pairing QR."),
            HelpTip("Instant Base Smart Account", "Signing in with Google, Passkey, Email, or SMS opens your gasless Base Smart Account and syncs paired agents."),
        ),
    ),
    TRANSFER(
        screenTitle = "Transfers",
        activeViewTag = "Android · Send & Pay",
        summary = "Send Base USDC, top up Venice x402, refill Cloak Desktop rails, or co-sign an agent payment request.",
        privacyNote = "Every outbound ERC-20 calldata payload is verified locally against the Base USDC contract before biometric Slide-to-Sign.",
        offlineNote = "Requires a network connection to broadcast Base transactions.",
        exposesFinancialBalances = true,
        tips = listOf(
            HelpTip("Deliberate Slide-to-Sign", "Every Base USDC transfer requires an intentional drag gesture plus biometric confirmation."),
            HelpTip("Shortfall assistance", "If your wallet balance is short, Regents calculates the exact top-up needed before sending."),
        ),
    ),
    FUNDING(
        screenTitle = "Funding",
        activeViewTag = "Android · Add or Cash Out",
        summary = "Add Base USDC or cash out to debit card or bank via Coinbase hosted checkout straight to your wallet.",
        privacyNote = "Checkout URLs are strictly pinned to https://pay.coinbase.com and off-ramp sell transfers verify destination, asset, and expiry on-device.",
        offlineNote = "Requires a network connection for live Coinbase quotes and checkout.",
        exposesFinancialBalances = true,
        tips = listOf(
            HelpTip("Coinbase Onramp & Receive QR", "Fund Base USDC via Google Pay, Debit Card, Coinbase Balance, ACH, or send directly to your Base Receive QR."),
            HelpTip("Verified Cash Out Quotes", "Review live payout quotes and explicitly co-sign sell transfers before any USDC leaves your Smart Account."),
        ),
    ),
    SPEND_POLICY(
        screenTitle = "Spend Guardrails",
        activeViewTag = "Android · Spend Guardrails",
        summary = "Bound what an agent can request with daily auto-approve caps, biometric thresholds, or an instant fail-closed spend pause.",
        privacyNote = "Spend guardrails are enforced server-side and verified on-device before signing any agent request.",
        offlineNote = "Requires a network connection to sync updated guardrails with your Regents account.",
        tips = listOf(
            HelpTip("Daily Cap & Biometric Threshold", "Keep daily auto-approve at \$0 to require your explicit biometric confirmation on every single request."),
            HelpTip("Instant Spend Pause", "Toggle Pause all spending to immediately block all new payment requests for this agent."),
        ),
    ),
    SCREENSHOT_SEARCH(
        screenTitle = "Find Screenshots",
        activeViewTag = "Android · Screenshot Search",
        summary = "Privately search screenshots stored on your paired Cloak Desktop over your local network or Tailscale.",
        privacyNote = "Queries and preview thumbnails travel directly between your phone and your paired desktop — never via a third-party search index.",
        offlineNote = "Requires local Wi-Fi or Tailscale connectivity to your paired Cloak Desktop.",
        tips = listOf(
            HelpTip("Approved folders only", "Only directories you explicitly granted in Cloak Desktop are searchable from Android."),
            HelpTip("On-demand previews", "Tap a match to fetch its preview image on demand to conserve mobile bandwidth."),
            HelpTip("Requires Cloak Desktop", "Pair Cloak Desktop from Connect Devices or Cloak Control Deck if no desktop is connected yet."),
        ),
    ),
    CONNECTED_VAULTS(
        screenTitle = "Connected Vaults",
        activeViewTag = "Android · Connected Vaults",
        summary = "Monitor your Base Smart Account alongside Venice Private Cloud credit and paired Cloak Desktop rails in one place.",
        privacyNote = "Vault balances stay local; Shielded rail notes and spending keys never leave Cloak Desktop.",
        offlineNote = "Airplane Mode: Last synced vault totals stay readable locally; reconnect or join desktop Wi-Fi to refresh or refill.",
        exposesFinancialBalances = true,
        tips = listOf(
            HelpTip("All rails in one view", "Inspect your Base Smart Account, linked vaults, and paired Cloak Surplus, Venice, Boundless, Arc, and Shielded balances."),
            HelpTip("Fast refills", "Refill your paired desktop Base rail directly from your Smart Account with gasless USDC."),
        ),
    ),
    ACCOUNT_CARD(
        screenTitle = "Account",
        activeViewTag = "Android · Regents Account",
        summary = "Inspect your unified Regents identity, Keyfleet Key verification, linked Base wallets, and authenticated devices.",
        privacyNote = "Your private keys remain hardware-backed on your device; regents.sh web sessions are approved per-challenge with biometrics.",
        offlineNote = "Airplane Mode: Your cached handle, Keyfleet status, and linked wallet addresses stay readable locally.",
        tips = listOf(
            HelpTip("Unified Regents Identity", "View your handle, Keyfleet Key fingerprint, Smart Account address, and paired devices in one card."),
            HelpTip("QR Web Sign-In", "Scan a regents.sh sign-in QR to approve desktop web sessions with biometric confirmation."),
        ),
    ),
    APPROVAL(
        screenTitle = "Approvals",
        activeViewTag = "Android · Remote Approval",
        summary = "Review and cryptographically co-sign desktop spend, private money rails, or passwordless regents.sh QR sign-in challenges.",
        privacyNote = "Fail-closed Private Money guards automatically block unverified ASP roots and clearnet Post-Quantum frames from approval.",
        offlineNote = "Requires a network connection (or local Wi-Fi for paired Cloak Desktop actions).",
        tips = listOf(
            HelpTip("Biometric hardware co-signing", "Approvals require explicit Slide-to-Sign and Android hardware biometric verification before sending."),
            HelpTip("Fail-closed Private Money guards", "Unverified Privacy Pools v2 ASP roots and clearnet PQ frames are hard-blocked before you can approve."),
        ),
    ),
    TRIO_SETUP(
        screenTitle = "Connect Devices",
        activeViewTag = "Android · Connect Devices",
        summary = "Connect your Android phone, Cloak Desktop (Mac, Windows, or Linux), and regents.sh web app at your own pace.",
        privacyNote = "Every connection is 100% optional and reversible. You can run Regents Mobile standalone or offline anytime.",
        offlineNote = "Requires local Wi-Fi for Cloak Desktop discovery/pairing or internet for regents.sh Web sign-in.",
        tips = listOf(
            HelpTip("Pair Cloak Desktop over Wi-Fi or Tailscale", "Open Cloak on Mac, Windows, or Linux, click Pair Mobile to show a 5-minute QR, then scan it from Regents Mobile."),
            HelpTip("Passwordless regents.sh Web Sign-In", "Open regents.sh/account in your browser, choose Sign in with Mobile QR, and approve with biometrics — your keys never leave your phone."),
            HelpTip("Completely optional", "Skip or hide the onboarding card anytime, and reopen this guide from Control Deck, Settings, or ? Help."),
        ),
    ),
    WRITING_TRAINING(
        screenTitle = "Tweet Writer",
        activeViewTag = "Android · Tweet Writer",
        summary = "Personal writing model training on Techtree (coming soon) that downloads to Inkling & Cloak so your local AI writes in your voice on-device.",
        privacyNote = "Writing adapters run privately on-device once downloaded; payments are not live yet.",
        offlineNote = "Once available and downloaded, local writing adapters run 100% offline.",
        tips = listOf(
            HelpTip("Coming Soon", "Payments for Techtree Tweet Writer training aren't live yet. Your local AI chat and Cloak Desktop features work today."),
            HelpTip("On-device voice privacy", "Once available, trained adapters download directly to Inkling & Cloak so drafts stay private on your hardware."),
        ),
    ),
    AZTEC_ZKMONEY(
        screenTitle = "Aztec / zk.money",
        activeViewTag = "Android · Aztec zk.money",
        summary = "Preview-only Revolut zkTLS private funding and shielded balance handoff paired with your Cloak Desktop Aztec rail (Sandbox and Testnet Alpha only).",
        privacyNote = "Raw banking credentials, IBANs, payment card numbers, cookies, and bank statements are blocked locally and never leave your phone. Only redacted cryptographic commitments are sent to your paired desktop over authenticated LAN/Tailscale.",
        offlineNote = "Local Sandbox walkthrough verification works offline on-device. Live desktop sync requires local Wi-Fi or Tailscale and is blocked in Local-Only mode.",
        exposesFinancialBalances = true,
        tips = listOf(
            HelpTip("Preview safety lock", "Aztec Mainnet is locked until audited. Only Aztec Local Sandbox and Aztec Testnet Alpha are enabled, with a $5,000 policy limit ($2,500 early-launch guidance)."),
            HelpTip("Local zkTLS verification", "Every proof payload is scanned on Android for banking PII and checked against its exact SHA-256 commitment before reaching Cloak Desktop."),
            HelpTip("Biometric ApprovalBindingV3", "Shielded funding and claim actions require explicit preview risk acknowledgement plus Android hardware biometrics and ECDSA P-256 signing."),
        ),
    ),
}
