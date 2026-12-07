# Regents Mobile for Android (3.0)

Native Android companion app engineered for near-1:1 parity with **Regents iOS 3.0** (`repos/ios`).

## 2026 Native Android Stack

- **Language & Build:** Kotlin `2.3.21`, Android Gradle Plugin `9.5.3`, Gradle `9.9.3`, JDK 21 (`minSdk 28`, `compileSdk 37.2`, `targetSdk 36`).
- **UI Toolkit:** 100% declarative **Jetpack Compose + Material 3** (`compose-bom:2026.12.00`) — zero XML screen layouts.
- **Architecture & Routing:** MVVM + Kotlin `StateFlow` paired with **Jetpack Navigation 3** (`androidx.navigation3:navigation3-ui:1.2.2`, `NavDisplay`, `rememberNavBackStack`).
- **Local Data & Hardware Security:** Room `2.8.5` (KSP `2.3.15`) with Tink `1.24.0` Android Keystore AEAD payload encryption, Preferences DataStore `1.3.0`, hardware `BiometricPrompt`, biometric-gated Android Keystore AES-256-GCM key for `.cloakvault` Guardian bundles, and dynamic `FLAG_SECURE` app-switcher privacy curtain.
- **Hardware & Auth:** CameraX `1.7.0` + on-device ML Kit Barcode Scanning (`UniversalQrScannerSheet`), ZXing QR generation, `NsdManager` (`_cloak-handoff._tcp.` LAN discovery), Chrome Custom Tabs (Hosted Coinbase Onramp/Offramp), Credential Manager Passkeys & Privy Android SDK (`io.privy:privy-core:0.20.1`), offline `TextToSpeech`, and `ApplicationExitInfo` OOM diagnostics.

## Feature Parity Overview (`repos/ios` ↔ `repos/android`)

| Area | Regents Android 3.0 Implementation |
| --- | --- |
| **Visual System** | Dark-only Chapter Look (`#1C1C1C` ground, `#232323` surface, Lilac/Lime/Coral chapter accents), all 7 bundled Archivo/Geist `.ttf` fonts (`1.05x` Archivo cap-height scale), AGSL `RuntimeShader` concentric ripple backdrop on API 33+ (Canvas fallback on API 28–32), tactile haptic `RegentSlideToSignControl`, 16-spark `RegentSettlementBurst`, Reduce Motion & TalkBack compliance. |
| **Private AI Chat** | 4 routes (**Cloak Desktop LAN/Tailscale**, **On-Device**, **Venice Private TEE SSE**, **Boundless MPP SSE**), **Privacy Shield** reversible redaction (`[EMAIL_n]`, `[ETH_n]`, `[ENS_n]`, `[IP_n]`, `[ENTITY_n]`), 9-rule **Secret Tripwire** pre-send gate, 4 local **Regents Tools**, rich Markdown/code/tables/LaTeX `AnswerTextView`, SAF local attachments, Read Aloud TTS, encrypted Room thread history, `USER.md` & `MEMORY.md`. |
| **Base USDC Wallet** | Exact 6-decimal `BaseUSDC` integer math, on-device `PreparedUsdcTransfer` ERC-20 calldata validation (`0xa9059cbb`, Base `8453`, USDC `0x8335…2913`), `RegentFundingWaterfallPolicy`, Connected Vaults, Venice x402 top-up, Hosted Coinbase Onramp/Offramp via Chrome Custom Tabs (Google Pay, Debit Card, ACH, Coinbase Balance) + Coinbase Android app link, Unified Activity + CSV export. |
| **Agents & Requests** | SIWA agent pairing (QR, 8-char code, generate QR code), global & per-agent Spend Policies, Payment Requests approval queue with Slide-to-Sign + biometrics, Techtree Writing Model Training orders (`Privy-Id-Token`). |
| **Cloak Companion v2** | mDNS `_cloak-handoff._tcp.` discovery, LAN-first (3.5s) / HTTPS Tailscale (`*.ts.net`, 8s) failover, constant-time HMAC-SHA256 `X-Cloak-Signature` verification on wallet summaries & `.cloakvault` Guardian bundles, remote desktop approvals, handoff transfers, private Screenshot Search (<1.48 MB preview cap). |
| **Universal QR & Intents** | All 4 QR families (`regents.sh` / Cloak `/link?id=...`, Cloak LAN/TS pairing, SIWA agent pairing, Base/EIP-681 USDC), deep links (`regentsmobile://`, `cloak://`, HTTPS), `ACTION_SEND` share receiver, 4 dynamic launcher shortcuts. |

## Local Development & Running on a Physical Android Device

1. **Configure public build properties** (optional for live Privy backend sessions; local workspace mode works out of the box):
   ```bash
   cp local.properties.example local.properties
   ```
   Set `sdk.dir` (auto-configured by Android Studio) and optionally `regents.privyAppId`, `regents.privyClientId`, `regents.cdpProjectId`. Never commit secrets into `local.properties` or the app bundle.
2. **Open in Android Studio** (or build from CLI):
   ```bash
   ./gradlew :core:test :app:testDebugUnitTest
   ./gradlew :app:assembleDebug
   ```
3. **Test on a Real Android Phone (USB Debugging):**
   - On your Android phone, open **Settings → About phone** and tap **Build number** seven times to unlock **Developer options**.
   - Open **Settings → System → Developer options** and enable **USB debugging**.
   - Connect via USB and click **Run (▶)** in Android Studio or run:
     ```bash
     ./gradlew :app:installDebug
     ```

## Packaging & Publishing to Google Play

Google Play requires a signed **Android App Bundle (`.aab`)** for all new releases:

1. **Generate a Release Upload Keystore** (store securely outside the repository — losing it prevents future Play updates):
   ```bash
   keytool -genkeypair -v -keystore regents-upload.jks -alias regents-upload \
     -keyalg RSA -keysize 2048 -validity 10000
   ```
2. **Build & Sign the `.aab`**:
   - In Android Studio: **Build → Generate Signed App Bundle / APK → Android App Bundle**, or via CLI `./gradlew :app:bundleRelease` with signing config wired from your local keystore environment.
3. **Google Play Console Checklist**:
   - Register a Google Play Console developer account (one-time \$25 fee).
   - New personal developer accounts require a **closed test with at least 12 opted-in testers for 14 continuous days** before production access.
   - Complete Data Safety disclosures, upload dark-mode screenshots, and publish `/.well-known/assetlinks.json` on `regents.sh` with the Play App Signing SHA-256 certificate fingerprint for Passkeys & HTTPS App Links.

## Backend / Platform Follow-Ups for Production Launch

- **App Links & Passkeys:** Host Android SHA-256 certificate fingerprints at `https://regents.sh/.well-known/assetlinks.json` so Credential Manager Passkeys and HTTPS deep links verify automatically.
- **Push Notifications (FCM):** Extend `regents-mobile-server`'s `POST /push-tokens` handler to accept `platform: "android"` with Firebase Cloud Messaging (FCM) tokens once a Firebase project (`google-services.json`) is provisioned.
- **On-Device Weight Runtime:** `OnDeviceInferenceEngine` provides the hardware RAM gate (7.5 GB+), local weight store, and streaming interface ready to bind MediaPipe LiteRT-LM or `llama.cpp` JNI binaries when shipping downloadable `.gguf`/`.task` weights.
