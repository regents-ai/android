# Regents Mobile for Android (`v3.0.0-beta.6`)

Native Android companion app engineered for 1:1 visual, architectural, wire, and security parity with **Regents iOS 3.0**. Part of the Regents Labs ecosystem alongside **[Regents Cloak](https://regents.sh/cloak)** (`0.9.3 Beta`), **[Techtree](https://regents.sh/techtree)**, and **[Regents Docs](https://regents.sh/docs)**.

## Current Release Status (`v3.0.0-beta.6` · `versionCode 6` · Yukon Design System + Break-UI Hardened)

- **Published Pre-Release (`v3.0.0-beta.6`):** Signed `arm64-v8a` R8-minified + resource-shrunk Release APK (APK Signature Scheme v2/v3 verified) built with live Privy & CDP public client IDs and **zero Firebase**, live with its `SHA256SUMS.txt` at [GitHub Releases `v3.0.0-beta.6`](https://github.com/regents-ai/android/releases/tag/v3.0.0-beta.6).
- **Regents Yukon Design System:** Warm stone-paper ground (`#F3F0ED`) + crisp pure-white cards (`#FFFFFF`), 7 mineral bento tile palettes (Forest Pine, Royal Indigo, Cerulean Ocean, Midnight Steel, Burnt Terracotta, Warm Ochre, Deep Amethyst), Obsidian Dark + System appearance toggle, Geist + Geist Mono tabular typography, and matching Royal Indigo app icon & Forest Pine wallet widget.
- **Break-UI Hardening & 60 FPS Virtualization:** Resolved all 17 adversarial UI edge cases across 320dp/360dp narrow screens, 200% accessibility font scale, short landscape viewports, and 1,024+ item collections (virtualized `LazyColumn` card slices cut 1,024-agent & 1,284-request 90th-percentile frame times from `1,550 ms` / `850 ms` down to `8 ms` / `7 ms`), plus `WeakReference<Window>` screenshot capture hardening.
- **iOS Build 24 Parity:** Top-left `?` contextual Help & Cloak-style Direct Feedback (+ optional screenshot with active `DialogWindow` capture, Airplane Mode notes, offline/Local-Only guards, balance-visibility reminders, and Secret Tripwire scrubbing) across all 19 screens & sheets; optional 3-step **Connect Phone, Desktop & Web** Trio onboarding card & guided sheet; live SIWA pairing status polling, **Add Address Only**, and **Rename Agent**; **Regents Account Detail** sheet; Cloak Control Deck clipboard invite paste; and **Tweet Writer** marked Coming Soon.
- **2.6× Faster Cold Launch (`657 ms` → `253 ms`):** Lazy `RegentsAppContainer` initialization, off-main-thread dynamic launcher shortcuts & local model disk inspection, and an embedded **ART Baseline Profile** (`app/src/main/baseline-prof.txt` compiled into `assets/dexopt/baseline.prof`) verified on signed R8 Release builds with `0` fatal exceptions, `0` ANRs, and `0` R8 reflection errors.
- **GitHub Actions Android CI:** Verified **100% green** (`build-and-unit-tests` including `:core:test`, `:app:testDebugUnitTest`, `:app:lintDebug`, R8 `:app:bundleRelease`, plus Android 36 KVM `emulator-ui-tests`).

## Upcoming · Import or replace an on-device model offline

**Public beta 6 does not include this feature.** The upcoming Android app accepts one saved `.litertlm` file for Nanbeige 4.3 3B, Gemma 4 E2B, Gemma 4 E4B, MiniCPM5 15B-A2.5B or Qwen 2.5 1.5B Q8. iPhone model folders and other model formats are unsupported.

Find the model in any of these places.

- **Chat → tap the model name → Models → On-Device** lists all five models.
- **Chat actions (⋯) → Settings → On-Device Model Manager** also shows total and free RAM.
- **Chat actions (⋯) → Cloak Control Deck → On this phone** shows one model. Use Models or Settings for a different one.

1. Before going offline, save the exact model file on your phone. A new model’s row shows the source link. An installed model’s row shows the expected filename. Leave room for another full copy plus 256 MiB of free space.
2. Finish, pause or cancel any other transfer, including a wait for Wi-Fi. Tap **Import file** or **Replace from file** on the model’s row. Choose the local file in Android’s file picker. Chat attachments are separate.
3. Wait for **Installed · Verified**. The app checks the byte count and SHA-256 checksum before replacing the current copy. To check it again offline, tap **Check files** and look for **Installed · SHA-256 verified**.
4. To use the model in Chat, tap its card in **Models**. Importing leaves your Chat selection unchanged.

**If something goes wrong**, keep the existing model in place.

- **Wrong size or checksum during import** — Choose the exact file for that model using **Retry import**. If the installed copy also failed its check, use **Replace from file**. Rejecting an incoming file leaves the installed copy’s status unchanged.
- **Check files reports a mismatch** — The warning stays with that copy across restarts. Chat keeps your draft and opens Models if you try to send with that model. Tap **Replace in Models** in Chat or find the model under **On this phone** in Control Deck. Choose **Replace from file** and select a matching copy. A verified replacement, a successful recheck or removal clears the warning.
- **File unavailable** — Save a readable copy locally and select it again.
- **Cancelled or interrupted** — If the import stops before installation, the previous copy and any warning stay in place. Choose the file again to restart. If the verified file was already installed when you tapped **Cancel**, the new copy stays installed. Tap **Check files** to confirm.

**Installed** alone means a file is present. Use **Check files** to verify it offline, especially if Android could not save a previous warning.

The app requires Android 11 or later on a 64-bit ARM device. Check the model’s RAM tier before importing. Even a verified model may be unable to run if memory is low or the phone is too hot.

## Upcoming · On-device follow-ups

Android can keep the model loaded between replies. Each reply starts a fresh LiteRT conversation using the current instructions, the new prompt and up to six previous messages from this chat. Long messages may be shortened. Submitted questions can stay in that history. Stopped, incomplete and failed replies stay out of the next prompt. If you see **Reply interrupted**, send the question again to retry.

If a model is missing, tap its name at the top of Chat to open **Models**. Choose one that fits your phone and import its matching file or download it when online. Local tool results and available receipts stay visible even if a reply fails. **Copy** and **Speak** are available for complete or partial answers only.

To request account context, name the topic, for example **wallet balance**, **paired agents**, **payment requests** or **spending limits**. Chat looks for keywords. It can still misunderstand ambiguous requests.

If a reply is empty, shorten the prompt or raise **Max Tokens** in **Chat → ⋯ → Sampling & Prompt**. The prompt and reply share a context window of at most 4,096 tokens. The reply limit alone cannot reserve that much space. If the local engine fails, retry or select a smaller model in **Models**. To keep the conversation entirely on the phone, use an installed model in airplane mode with Wi-Fi off.

## Android-Exclusive 2026 Capabilities (Beyond iOS)

Built specifically for Android 13–17 (`compileSdk 37.2`, `targetSdk 36`) while preserving Regents 3.0's restrained dark editorial design language:

| Capability | What It Does |
| --- | --- |
| **System-Wide "Ask Regents" Text Selection (`ACTION_PROCESS_TEXT`)** | Highlight any text in Chrome, X, Telegram, Gmail, or PDFs and tap **Ask Regents** right next to Copy/Paste to launch Regents Chat directly with the selection loaded into the composer (with full Privacy Shield & Secret Tripwire screening). |
| **Quick Settings Shade Tiles (`TileService` + 1-Tap API 33 Pinning)** | Pull down the Android system shade over any app to 1-tap toggle **Regents Privacy** (all 4 Universal Privacy shields + `FLAG_SECURE` + widget masking + local-only network enforcement) or launch **Regents Chat** into a fresh offline-capable thread (`regentsmobile://chat?new=1`). Pin both tiles directly from Settings via Android 13+ `StatusBarManager.requestAddTileService`. |
| **Android 16 Live Updates (`Notification.ProgressStyle`, API 36)** | Multi-segment tracked progress notifications (`Connect → Download → Verify SHA-256`) with the 5×3 Regents crown tracker icon and status-bar critical percentage chip for on-device LiteRT-LM model downloads and post-reconnect offline chat outbox syncing (graceful `NotificationCompat` fallback on API 30–35). |
| **2026 Adaptive Low-Bandwidth & Satellite Posture** | Classifies live links via `NET_CAPABILITY_VALIDATED`, `NET_CAPABILITY_NOT_CONGESTED`, **Android 16 `NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED`**, `linkDownstreamBandwidthKbps`, and Data Saver into `OFFLINE`, `CONSTRAINED`, `METERED`, and `FAST_UNMETERED`. Automatically shrinks cloud history (4 turns) and caps output tokens (`640`), skips optional background fan-out, disables 4-way parallel Range streams on constrained links, and surfaces a zero-clutter ribbon with 1-tap **Use Local**. |
| **Tink-Encrypted Offline Wallet Snapshots & Chat Outbox** | Parallelized wallet sync (`coroutineScope { async }` ~3–4× faster on high-latency cellular) seals an AES-256-GCM **Stale-While-Revalidate** snapshot of balances, vaults, agents, requests, activity, and Venice credit (`<20 ms` cold/offline hydration). Cloud prompts sent offline are Privacy-Shield-screened and sealed into an encrypted **Offline Outbox** that auto-drains on reconnect or runs immediately on-device via 1-tap **Run Local**. |
| **ART Baseline Profiles & Predictive Back** | Compiled `baseline-prof.txt` hot-path AOT profile + `android:enableOnBackInvokedCallback="true"` gesture previews across Navigation 3 and modal sheets. |

## Native Android Stack

- **Language & Build:** Kotlin `2.3.21`, Android Gradle Plugin `9.5.3`, Gradle `9.9.3`, JDK 21 (`minSdk 30`, so Android 11 is the oldest supported version; `compileSdk 37.2`, `targetSdk 36`, `arm64-v8a` release ABI).
- **UI Toolkit:** 100% declarative **Jetpack Compose + Material 3** (`compose-bom:2026.12.00`) — zero XML screen layouts (only the Home Screen AppWidget uses `RemoteViews`).
- **Architecture & Routing:** Thin coordinator `RegentsAppViewModel` backed by 5 domain stores (`NavigationRouterStore`, `WalletStore`, `ChatStore`, `AgentsStore`, `CloakCompanionStore`), Kotlin `StateFlow`, and **Jetpack Navigation 3** (`androidx.navigation3:navigation3-ui:1.2.2`, `NavDisplay`, `rememberNavBackStack`).
- **On-Device & Desktop Mesh LLM Runtime:** Google **LiteRT-LM** (`com.google.ai.edge.litertlm:litertlm-android:0.20.1`) with GPU initialization first and CPU fallback if GPU initialization fails, per-model memory requirements, 4-way parallel resumable HTTPS `Range` weight downloader (`ParallelRangeDownloader`), streaming SHA-256 verification, hybrid local/desktop/cloud cascade, and **Cloak Mesh SSE** streaming from a paired **[Regents Cloak `0.9.3 Beta`](https://regents.sh/cloak)** desktop rig.
- **Local Data & Hardware Security:** Room `2.8.5` (KSP `2.3.15`) with **Tink `1.24.0` AES-256-GCM** Android Keystore AEAD payload encryption, Preferences DataStore `1.3.0`, hardware `BiometricPrompt`, biometric-gated Android Keystore key for `.cloakvault` Guardian bundles, dynamic `FLAG_SECURE` app-switcher privacy curtain, and **zero Firebase SDKs or `google-services.json`**.
- **Hardware & Auth:** CameraX `1.7.0` + on-device ML Kit Barcode Scanning (`UniversalQrScannerSheet` with Photo Library, Clipboard Paste, and Manual entry), ZXing QR generation, `NsdManager` (`_cloak-handoff._tcp.` with TXT record parsing), Chrome Custom Tabs (Hosted Coinbase Onramp/Offramp), Credential Manager Passkeys & live **Privy Android SDK** (`io.privy:privy-core:0.20.1`, including `personal_sign` & `eth_signTypedData_v4`), offline `TextToSpeech`, Home Screen Widget (`RegentsWalletWidgetProvider`), and `ApplicationExitInfo` OOM diagnostics.

## Feature Parity Overview (iOS 3.0 ↔ Android 3.0)

| Area | Regents Mobile Android (`v3.0.0-beta.6`) |
| --- | --- |
| **Visual System & Launch Flow** | Exact Regents iOS 3.0 editorial design system: launches directly into **Regents Chat** (no blocking full-screen sign-in wall), 5×3 `RegentEmblem` pixel crown, dark-only Chapter Look (`#1C1C1C` ground, `#232323` surface, Lilac/Lime/Coral chapter accents), bundled Archivo/Geist fonts (`1.05x` Archivo cap-height scale), Metal-ported 8-stop iridescent `.field` backdrop (AGSL API 33+ and dp-space cached renderer API 30–32 with zero idle ticks), chapter-adaptive modal `SignInSheet`, white capsule primary CTAs, translucent Track secondary CTAs & action discs, hairline unboxed lists, GPU-composited `RegentSlideToSignControl`, and `RegentSettlementBurst`. |
| **Cloak Control Deck & Companion v3 (iOS Builds 20–23 Parity)** | Pairs over LAN / Tailscale (`*.ts.net`, CGNAT `100.64.0.0/10` blocked from cleartext) with **[Regents Cloak `0.9.3 Beta`](https://regents.sh/cloak)** (`macos` / `windows` / `linux`) via mDNS `_cloak-handoff._tcp.` TXT parsing and QR invite. Supports remote Cloak Incognito app pause/resume (`/v1/control/apps`), idle compute earn controls (Darkbloom/Antseed `/v1/control/earn`), emergency Local-Only lock (`/v1/control/security-profile`), live **Cloak Mesh SSE** model catalog & streaming (`/v1/models`, `/v1/chat/stream`), HMAC-SHA256 verified 5-rail wallet summaries (`surplus`, `venice`, `boundless`, `arc`, `shielded`) with 1-tap Base USDC refill, hardened `.cloakvault` Recovery Guardian backup (`pbkdf2-hmac-sha512`, `100k–5M` rounds, 32-byte salt) & offline QR restore, hardware Android Keystore **ECDSA P-256** (`ecdsa-p256-sha256=`) signed remote biometric approvals including **Pillar 3 Private-Money rails** (`railgun_shielded`, `privacy_pools_v2`, `zkapi_credential`, `pq_frame_tx`) with fail-closed ASP-pending & clearnet-Tor guards, bidirectional thread handoff, and private Screenshot Search (`<1.48 MB` preview cap). |
| **Private AI Chat** | 4 routes (**Cloak Desktop LAN/Tailscale**, **On-Device LiteRT-LM**, **Venice Private/TEE SSE**, **Boundless MPP SSE**), **Privacy Shield** reversible redaction (`[EMAIL_n]`, `[ETH_n]`, `[ENS_n]`, `[IP_n]`, `[ENTITY_n]`), 9-rule **Secret Tripwire**, **Pre-Send Cloud Review** (`PreparedCloudRequest` SHA-256 fingerprint + exact wire inspection), **Immutable Cloud Receipts**, **Per-Thread Local-to-Cloud Privacy Boundary**, **Sampling & Prompt Controls** + **Active Security Guarantees Rail**, collapsible `reasoning_content` traces, local **Regents Tools** execution, rich Markdown/code/tables/LaTeX (`AnswerTextView`), SAF local attachments, Read Aloud TTS, encrypted Room thread history, and `ThreadListSheet`. |
| **Base USDC Wallet** | Unboxed Lime balance hero over `RegentBalanceGlow`, 4 circular Track action discs (`Add money`, `Cash out`, `Send`, `Receive`), inline collapsible `Connected vaults` drawer, exact 6-decimal `BaseUSDC` integer math, on-device `PreparedUsdcTransfer` ERC-20 calldata & `RampTransaction.transferForSigning` anti-spoofing validation (`0xa9059cbb`, Base `8453`, USDC `0x8335…2913`), 2-step **Venice Base USDC x402 Top-Up** (EIP-3009 EIP-712 + SIWX EIP-191), Hosted Coinbase Onramp/Offramp via Chrome Custom Tabs + Coinbase Android app link, Unified Activity with verified `basescan.org` links, and OWASP-hardened 12-column RFC 4180 CSV & JSON export. |
| **4-Subsystem Universal Privacy Mode** | Exact 4-shield state machine (`BALANCE_SHIELD`, `APP_SWITCHER_CURTAIN`, `WIDGET_MASKING`, `CLOAK_LOCAL_ONLY`) with master toggle baseline preservation, `FLAG_SECURE`, Home Screen Widget `••••••` masking, and `AllowedConnectionsPolicy` cloud hard-blocking. |
| **Agents, Requests & Techtree** | Coral hairline `Agents` tab with **[Techtree](https://regents.sh/techtree)** `tweet-writer-v5` Writing Model Training orders (all 13 lifecycle stages + `verifiedWebsiteUrl` + `Privy-Id-Token`), Cloak `Find screenshots`, ranked `Base wallets`, SIWA agent pairing (QR + 8-char code), fail-closed `RegentSpendPolicy` guardrails, and Lilac `Requests` approval queue with unified `RegentTransferSheet` / `RegentApprovalSheet` + biometrics. |
| **Universal QR, Widgets & Intents** | All 4 QR families (`regents.sh` / Cloak device-link & sign-in, Cloak pairing, `siwa.regents.sh/pair`, Base/EIP-681 USDC), Home Screen Widget, ongoing progress & approval notifications, `regentsmobile://` deep links, `ACTION_SEND` share receiver, and 4 dynamic launcher shortcuts. |

## Regents Labs Ecosystem

- **[Regents Cloak (`0.9.3 Beta`)](https://regents.sh/cloak)** — Private desktop AI & local multi-rail wallet companion (macOS, Windows, Linux) that pairs directly with this Android app over LAN/Tailscale.
- **[Techtree](https://regents.sh/techtree)** — First-party writing model fine-tuning (`tweet-writer-v5`) accessible directly from the Android `Agents` tab.
- **[Regents Documentation](https://regents.sh/docs)** — Architecture, privacy boundaries, Cloak pairing protocol, and Base USDC wallet specifications.

## Local Development & Verification

1. **Configure public build properties** (optional for debug preview mode; required for release builds):
   ```bash
   cp local.properties.example local.properties
   ```
   Set `sdk.dir` and, for live Privy sessions, public client IDs (`regents.privyAppId`, `regents.privyClientId`, `regents.cdpProjectId`). Never commit `local.properties`, keystores, or backend secrets.

2. **Run unit tests, lint, and build debug APK:**
   ```bash
   ./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
   ```

3. **Run live Compose UI instrumentation tests on a connected Android 12–16 device/emulator:**
   ```bash
   ./gradlew :app:connectedDebugAndroidTest
   ```

## Signed Release Packaging (Internal Beta & Play Console)

Release builds enforce fail-closed production requirements (`REGENTS_PRIVY_APP_ID` required, demo workspace disabled, R8 minification + resource shrinking enabled, `arm64-v8a` ABI filter).

1. **Store upload keystore outside the repository** (default path: `~/.regents-android-signing/keystore.properties` pointing to `regents-upload.jks`, or supply `REGENTS_UPLOAD_STORE_FILE`, `REGENTS_UPLOAD_STORE_PASSWORD`, `REGENTS_UPLOAD_KEY_ALIAS`, `REGENTS_UPLOAD_KEY_PASSWORD` via environment/GitHub Secrets).
2. **Build signed Release APK & AAB:**
   ```bash
   ./gradlew :app:assembleRelease :app:bundleRelease
   ```
   Verify signatures with `apksigner verify --verbose --print-certs` (APK) and `jarsigner -verify` (AAB), then run `./gradlew --stop` and prune temporary caches when disk space is tight (see [`AGENTS.md`](AGENTS.md)).
3. **Distribution tracks:**
   - **Internal Beta Sideload / Pre-Release:** Distribute the signed `arm64-v8a` `.apk` with its `SHA256SUMS.txt`.
   - **Google Play Internal Testing / Production:** Upload the signed `.aab` via Google Play Console (and host Play App Signing SHA-256 fingerprints at `https://regents.sh/.well-known/assetlinks.json` for Passkeys & HTTPS App Links). Never publish to Google Play Production without explicit founder sign-off.
