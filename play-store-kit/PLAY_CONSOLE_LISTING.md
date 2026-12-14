# Regents Mobile — Google Play Store Listing Kit

**Package ID:** `com.regentslabs.mobile`  
**Release Artifact:** the signed release `.aab` from `./gradlew :app:bundleRelease` (`versionCode: 9` / `versionName: 3.0.0-beta.9`)  
**Upload Key SHA-256:** `C0:80:D0:46:0C:B8:8D:3F:F6:5B:81:19:55:75:72:93:16:03:AE:ED:52:23:85:04:9C:F2:31:CC:C1:8C:08:5A`  
**Digital Asset Links:** `https://regents.sh/.well-known/assetlinks.json`

---

## 1. Visual Assets Included in This Folder

Every graphic is verified as opaque 24-bit RGB PNG (no alpha channel) within Google Play size limits:

| Play Console Slot | File | Dimensions |
| --- | --- | --- |
| App icon | `play-store-kit/icon-512x512.png` | `512 × 512` px |
| Feature graphic | `play-store-kit/feature-graphic-1024x500.png` | `1024 × 500` px |
| Phone screenshot 1 (On-Device AI) | `play-store-kit/screenshots/01-private-ai-chat.png` | `1080 × 1920` px |
| Phone screenshot 2 (Base USDC Wallet) | `play-store-kit/screenshots/02-base-usdc-wallet.png` | `1080 × 1920` px |
| Phone screenshot 3 (Connect Devices) | `play-store-kit/screenshots/03-connect-devices.png` | `1080 × 1920` px |
| Phone screenshot 4 (SIWA Agents) | `play-store-kit/screenshots/04-pair-ai-agents.png` | `1080 × 1920` px |
| Phone screenshot 5 (Privacy Mode) | `play-store-kit/screenshots/05-privacy-mode.png` | `1080 × 1920` px |
| Phone screenshot 6 (Biometric Approvals) | `play-store-kit/screenshots/06-biometric-approvals.png` | `1080 × 1920` px |

---

## 2. Main Store Listing Copy

### App Name (max 30 chars)
```text
Regents
```
*(7 / 30 characters. Optional descriptive variant: `Regents: Private AI & Cloak` — 27 / 30 characters.)*

### Short Description (max 80 chars)
```text
Private offline AI, Cloak Desktop companion & gasless Base USDC smart account.
```
*(78 / 80 characters.)*

### Full Description (max 4,000 chars)
```text
Regents is the private AI assistant, Cloak Desktop companion, and self-custodial Base USDC smart account built by Regents Labs. Run open-weight AI models offline on your Android phone with zero bytes leaving your device, link your Mac/Windows/Linux Cloak Desktop over Wi-Fi or Tailscale, and co-sign AI agent requests with biometrics.

PRIVATE AI — OFFLINE FIRST
• On-Device Nanbeige 4.3 & Gemma 4: Download verified open-weight models directly to your phone and chat privately in Airplane Mode at $0.
• Cloak Desktop Mesh: Pair with Regents Cloak on macOS, Windows, or Linux to stream larger local desktop models over your LAN or Tailscale with end-to-end authentication.
• Optional Private Cloud with Privacy Shield: When you choose optional cloud models (Venice Private/TEE or Boundless), Regents' local Privacy Shield and Secret Tripwire redact emails, wallet addresses, API keys, and custom terms on-device before anything leaves your phone — and lets you inspect exact outbound payloads before sending.
• Built for Unreliable Networks: Prompts written offline queue safely in the offline outbox so you can run them locally right away or send when back online.

SELF-CUSTODIAL BASE SMART ACCOUNT (USDC)
• Non-Custodial Wallet: Regents Labs never holds your private keys, recovery phrases, or funds. Your Base Smart Account stays under your control.
• Gasless Base USDC: Send and receive USDC on Base without managing gas balances, check connected agent vaults, and export unified CSV/JSON activity logs.
• Express Funding: Optionally fund or cash out through licensed third-party Coinbase Onramp/Offramp rails.

AI AGENT GUARDRAILS & BIOMETRIC APPROVALS
• Sign-in with Agent (SIWA): Pair your AI agents using a one-time QR code with live verification.
• Daily Spend Limits: Monitor paired agent wallets on Base and enforce daily USDC guardrails.
• Human-in-the-Loop Approvals: Review waiting agent payment requests and approve or reject them with Android Biometric authentication and Slide-to-Sign.

UNIVERSAL PRIVACY MODE (4 SHIELDS IN 1 TOGGLE)
• Balance Privacy Shield: Mask USDC balances and credits on screen.
• App Switcher Curtain: Engage FLAG_SECURE screenshot blocking and biometric re-lock.
• Mask Home Screen Widgets: Replace widget figures with •••• on your home screen.
• Local-Only AI Routing: Restrict chats strictly to on-device or paired Cloak Desktop models.

ZERO ADS, ZERO TRACKERS, OPEN SOURCE
• Built with zero Firebase SDKs, zero third-party ad networks, and zero behavioral analytics.
• Every screen includes a top-left ? Help button explaining its exact privacy boundary, offline behavior, and an optional direct feedback form.
• Open-source MIT companion ecosystem: https://github.com/regents-ai/android
```
*(2,732 / 4,000 characters.)*

### Store Settings & Contact Details
- **What's New in 3.0.0-beta.9 (Play Console Release Notes, max 500 chars):**
```text
• Hardened Cloak Desktop Companion: ApprovalBindingV3 cryptographic signing, pre-biometric validation, ERC-7730 / Safe v1.4.1 clear-sign details & policy-epoch drift protection
• OpenFace Desktop Browse & Review-First Staging: Inspect verified desktop models, hardware fit & provenance directly from Android (nothing downloads to your phone)
• Improved Cloak LAN/Tailscale pairing, pending HMAC verification & delivery-tracked Local-Only lockdown
```
- **App category:** Productivity *(alternate: Tools)*
- **Tags:** Artificial Intelligence, Privacy, Productivity
- **Developer / Support Email:** `build@regents.sh`
- **Privacy Email:** `privacy@regents.sh`
- **Website:** `https://regents.sh`
- **Privacy Policy URL:** `https://regents.sh/privacy`
- **Account & Data Deletion URL:** `https://regents.sh/privacy/delete-account`

---

## 3. App Content Declarations (Play Console → Policy → App Content)

### A. Financial Features & Cryptocurrency Declaration
- **Question:** Does your app provide any financial features?
  - **Select:** **Cryptocurrency / Blockchain** → **Cryptocurrency wallet (non-custodial / self-custodial software wallet)**
  - **Do NOT select:** Cryptocurrency exchange, custodial wallet, lending, credit, banking, or investment brokerage.
- **Explanation / Justification (if Play prompts for details):**
```text
Regents Mobile includes a self-custodial (non-custodial) Base blockchain smart account interface for USDC. Regents Labs, Inc. never holds, custodies, or has access to user private keys, recovery phrases, or funds. All wallet signing is controlled directly by the user via hardware-backed Android Biometrics / passkey authentication and Privy non-custodial embedded wallet infrastructure. The app does not operate a cryptocurrency exchange, swap brokerage, custodial wallet, or lending/yield product. Optional fiat-to-USDC funding ("Add money" / "Cash out") opens licensed third-party Coinbase Onramp/Offramp outside of Regents Labs' custody.
```

### B. Data Safety Form (Exact Answers)

| Prompt | Exact Answer |
| --- | --- |
| Does your app collect or share any of the required user data types? | **Yes** |
| Is all of the user data collected by your app encrypted in transit? | **Yes** (HTTPS / TLS 1.3; local Cloak LAN uses authenticated encrypted pairing) |
| Do you provide a way for users to request that their data is deleted? | **Yes** |
| Delete account URL | `https://regents.sh/privacy/delete-account` |
| Committed to Play Families Policy? | **No** (Target audience is **18+**) |
| Independent security review badge? | **No** (leave unchecked until formal third-party MASVS audit completes) |

**Data Types Collected (select ONLY the items below — leave Location, Contacts, Calendar, Audio, Health, Device/Ad IDs, and Crash/Analytics UNCHECKED):**

1. **Personal info → Email address**
   - Collected: **Yes** · Shared: **No** (processed by authentication service provider Privy under DPA)
   - Required or optional: **Optional** (users can run offline AI Chat, Connect Devices, and Settings without creating an account; required only if signing in with email)
   - Purpose: **Account management**, **App functionality**
2. **Personal info → User IDs** *(Privy user ID / Regents handle / linked public wallet identifier)*
   - Collected: **Yes** · Shared: **No**
   - Required or optional: **Optional** (only when signed in)
   - Purpose: **Account management**, **App functionality**, **Fraud prevention, security, and compliance**
3. **Messages / App interactions → Other user-generated content** *(In-app Feedback & Bug Reports + optional user-attached screenshot)*
   - Collected: **Yes** · Shared: **No**
   - Required or optional: **Optional** (only when the user explicitly opens `? Help & Feedback` and taps `Send Feedback`)
   - Purpose: **App functionality**, **Developer communications**
4. **Photos and videos → Photos** *(ONLY if user explicitly attaches a screenshot in `? Help & Feedback` or attaches an image in an optional cloud chat)*
   - Collected: **Yes** · Shared: **No** · Processed ephemerally / optional
   - Required or optional: **Optional**
   - Purpose: **App functionality**

> **Zero hidden SDKs:** Regents Mobile contains **no Firebase SDKs**, **no Google Analytics / Crashlytics**, **no Advertising ID (`AD_ID`) permission**, and **no third-party ad SDKs**. Local AI conversations and downloaded on-device model weights stay strictly on-device and are never uploaded to Regents Labs.

### C. AI-Generated Content Policy
- **Does your app include AI-generated content features?** **Yes**
- **In-app reporting / flagging mechanism:** Available on every screen via the top-left `?` Help button → **Direct Feedback & Bug Report** (users can flag any AI output or bug with optional screenshot directly to `build@regents.sh` / Regents Labs feedback API).
- **Content safeguards:** On-device Nanbeige 4.3 and Gemma 4 use instruction-tuned open weights; optional cloud providers (Venice/Boundless) enforce standard safety filters; local Privacy Shield redacts sensitive PII before optional cloud calls.

### D. Other Content Declarations
- **Ads:** **No, my app does not contain ads.**
- **Target audience & content:** **18 and over** (non-custodial crypto smart account & developer/AI tools; Privacy Policy Section 17 states Services are not directed to people under 18).
- **Content rating (IARC):** Complete questionnaire honestly → Finance/Utility/AI chat with user-generated text input, no violence/gambling/adult media → expected **Teen / PEGI 12** or **Everyone / PEGI 3** depending on AI prompt interaction answers.
- **News / Government / COVID-19 / Health apps:** **No** to all.

---

## 4. App Access / Reviewer Instructions (Play Console → Policy → App Content → App Access)

- **Select:** **All or some functionality in my app is restricted**
- **Instruction name:** `Full App Walkthrough (No-Login Offline AI + Sign-In Account)`
- **Exact text to paste into Play Console Reviewer Notes:**

```text
Regents Mobile has two tiers of functionality:

1. IMMEDIATE ACCESS (NO SIGN-IN REQUIRED):
- Launch the app to open Regents Chat immediately without signing in.
- Tap the model selector pill at the top ("Nanbeige 4.3 3B" or "Gemma 4 E2B") to inspect or download on-device offline AI models.
- Tap the top-left "?" button on any screen to open contextual Help, Privacy Boundaries, Airplane Mode details, and Direct Feedback.
- Tap "Pair Cloak Desktop" on the onboarding card to inspect the 3-step Connect Phone, Desktop & Web guide (pairing is completely optional).
- Open Settings (gear icon from Wallet or Chat drawer) to test Universal Privacy Mode (4-shield toggle), Biometric App Lock, and Privacy Shield redaction.

2. SIGNED-IN FEATURES (WALLET, AGENTS, REQUESTS):
- Wallet (Base USDC Smart Account), Agents (SIWA QR pairing & spend guardrails), and Requests (biometric payment approvals) use passwordless email OTP or passkey authentication via Privy.
- To test signed-in flows, tap Sign In on the Wallet, Agents, or Requests tab and enter any valid test email address to receive a one-time 6-digit login code (no payment, subscription, or real cryptocurrency deposit is required to explore the full UI).
- If you prefer a dedicated pre-provisioned reviewer mailbox or live walkthrough video, contact build@regents.sh.

PRIVACY & CUSTODY NOTE:
- Regents Mobile is a non-custodial wallet interface (Regents Labs never holds user keys or funds) and includes zero Firebase, analytics, or advertising SDKs.
```

> **Tip for Sean:** If Google Play's form strictly requires filling a static Username + Password box, set up a simple reviewer email alias (e.g., `play-review@regents.sh` forwarding OTP codes, or Privy's static test account feature in Privy Dashboard → **User management → Test accounts**, which gives a fixed test email + fixed 6-digit OTP code like `000000` specifically designed for Apple & Google reviewers!). Put that static Privy test email + fixed OTP code right in the Reviewer Credentials fields!

---

## 5. One-Time Post-Upload Checklist (Right After Uploading Your First AAB to Internal Testing)

As soon as you upload the signed release `.aab` and Play Console enrolls you in **Play App Signing**:

1. In Google Play Console, go to **Test and release → Setup → App signing** and copy the **App signing key certificate → SHA-256 certificate fingerprint**.
2. Add it to `regents.sh` so `https://regents.sh/.well-known/assetlinks.json` serves both Play's signing key and your upload key (no code change required):
   ```bash
   fly secrets set ANDROID_PLAY_SIGNING_SHA256="<PASTE_PLAY_APP_SIGNING_SHA256_HERE>"
   ```
3. Verify it live:
   ```bash
   curl -s https://regents.sh/.well-known/assetlinks.json | jq .
   ```
4. Add the same Play App Signing SHA-256 fingerprint in **Privy Dashboard → App Settings → Clients → Android (`com.regentslabs.mobile`)** so Privy OAuth / Passkeys work for Play-installed builds.
