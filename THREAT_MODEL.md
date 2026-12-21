# Threat Model — Regents Mobile Android (`regents-ai/android`)

**Status:** Living document
**Scope:** Native Kotlin / Jetpack Compose Android app (`:app`) and pure Kotlin domain/transport core (`:core`), targeting Android 11+ (`minSdk 30`, `targetSdk 36`, `compileSdk 37.2`, `arm64-v8a` R8-minified releases).

This document defines the security boundaries, protected assets, threat actors, active defenses, known gaps, and hardening roadmap for `regents-ai/android`. Pull requests modifying security-sensitive paths must update this document or explicitly record `Threat-Model: reviewed` in the PR description (enforced by `.github/workflows/security-review.yml`).

---

## 1. System Architecture & Trust Boundaries

```text
+-----------------------------------------------------------------------+
| Android Device (API 30+, allowBackup=false, Zero Firebase SDKs)       |
|                                                                       |
|  :app (Jetpack Compose + Navigation 3 + 5 Stores + 3 Isolated Coordinators) |
|   |- SecureVaultStore (Android Keystore + Tink AES-256-GCM AEAD)      |
|   |- Biometric Keystore AES-256-GCM (.cloakvault Guardian sealing)    |
|   |- Android Keystore ECDSA P-256 (StrongBox preferred + TEE fallback)|
|   |- Tink-encrypted Room DB + side-effect-free PreferencesRepository  |
|   |- LiteRT-LM on-device inference (SHA-256 verified .litertlm)       |
|   |- Privy SDK (Passkey/Email/SMS) + CameraX/ML Kit Universal QR      |
|   |- CloakNsdDiscovery (mDNS hints, verified over companion API)      |
|                                                                       |
|  :core (Acyclic Pure Kotlin/JVM Security, Model, QR & Transport DAG)  |
|   |- core.security: PrivacyShield, SecretTripwire, BankingPiiGuard,   |
|   |                 LanHostValidator, RegentsModelPathGuard           |
|   |- core.model:    RegentsJson, BaseUSDC, HybridCascade, BindingV3   |
|   |- core.qr:       RegentUniversalQR, RegentsAppLink                 |
|   |- core.network:  StrictTransportInterceptor, CloakCompanionClient, |
|   |                 RegentsApiClient, ParallelRangeDownloader         |
+------------------+-----------------------------+----------------------+
                   |                             |
       LAN (RFC1918) / Tailscale (*.ts.net)  HTTPS (System Root CAs)
                   |                             |
                   v                             v
   +-------------------------------+   +--------------------------------+
   | Paired Cloak Desktop Companion|   | regents-mobile-server / Cloud  |
   |  - /v1/pair, /v1/device       |   |  - regents-mobile-server.fly   |
   |  - /v1/control/*, /v1/wallets |   |  - regents.sh (Techtree/Links) |
   |  - /v1/approvals (BindingV3)  |   |  - Privy / Coinbase CDP        |
   |  - /v1/wallets/aztec/handoffs |   |  - Venice TEE / Boundless MPP  |
   |  - .cloakvault Guardian sync  |   +--------------------------------+
   +-------------------------------+
```

### Trust Boundaries
1. **Android Keystore hardware vs. app process/storage:** Master AEAD keys, per-use biometric Guardian encryption keys, and ECDSA P-256 remote approval keys reside in `AndroidKeyStore`. Encrypted secrets, Room records, and `.cloakvault` shards are excluded from cloud backups and device-to-device transfers.
2. **Release build boundary:** `app/build.gradle.kts` rejects release builds if `REGENTS_PRIVY_APP_ID` or `REGENTS_PRIVY_CLIENT_ID` is empty, rejects unsigned release bundles/APKs unless `-Pregents.allowUnsignedRelease=true` is passed for local/CI checks, and disables `PrivyAuthManager.startLocalWorkspaceSession()` whenever `isPrivyConfigured || !BuildConfig.DEBUG`. Release signing secrets never enter the repository.
3. **Device vs. local Wi-Fi / Tailscale network:** Local Wi-Fi is treated as actively hostile (MITM, mDNS spoofing, DNS rebinding, redirect smuggling). All public endpoints require HTTPS trusted strictly by system root CAs.
4. **On-device AI & banking privacy vs. remote services:** Prompts to LiteRT-LM stay strictly on-device. When `AllowedConnectionsPolicy.LOCAL_ONLY` is active, outbound public internet calls are blocked at the OkHttp layer and remote companion/Aztec handoffs are torn down unconditionally. Raw banking PII and HTML never leave Android during Aztec / Revolut zkTLS flows.
5. **External intents, deep links & downloaded artifacts:** Universal QR codes, `regentsmobile://` and `cloak://` deep links, `ACTION_SEND` / `PROCESS_TEXT` payloads, Techtree uplift archives, and LiteRT-LM model checkpoints are untrusted until validated and integrity-checked.

---

## 2. Protected Assets

| Asset | Storage / Location | Protection Mechanism | Impact if Compromised |
| :--- | :--- | :--- | :--- |
| Tink AEAD master key & keyset | `AndroidKeyStore` (`regents_master_aead_v1`) + Tink `AndroidKeysetManager` | Hardware-backed Keystore wrapping AES-256-GCM keyset; `allowBackup=false` | Decryption of stored API keys, companion token, and encrypted Room blobs |
| `.cloakvault` recovery guardian shard | `noBackupFilesDir/cloak_vault_guardian.sealed` | Per-use `AUTH_BIOMETRIC_STRONG` Keystore AES-256-GCM key (`regents_cloak_guardian_bio_v2`, invalidated on new enrollment), `BiometricPrompt.CryptoObject` | Compromise of one recovery shard toward desktop vault recovery |
| Cloak remote approval ECDSA P-256 key | `AndroidKeyStore` (`regents_cloak_approval_ec_p256_v1`) | Non-exportable `secp256r1` Keystore key; signs RFC 8785 JCS `ApprovalBindingV3` | Forged approvals for paired Cloak Desktop actions |
| Cloak Companion bearer token, Venice & Boundless keys | `SecureVaultStore` (`regents_secure_vault_v1`) | Tink AES-256-GCM encrypted with key-name AAD | Unauthorized paired desktop calls or remote inference billing abuse |
| Encrypted chat threads, memories, offline snapshots & ramp records | Room DB + `SecureVaultStore` | Tink AES-256-GCM per-record encryption with domain AAD (`chat:<id>`, `mem:<k>`, `ramp:<id>`) | Exposure of private user conversations or wallet activity history |
| Revolut banking data & zkTLS proofs | Transient memory during local proof verification | `BankingPiiGuard` + HTML + `SecretTripwire` local filter before transmission | Disclosure of user IBANs, card numbers, session cookies, or financial identity |
| Play upload signing keystore | External `~/.regents-android-signing/` or CI secret (shredded in `if: always()`) | Never committed; zero `.env` or password logging | Unauthorized signed APK/AAB distribution |

---

## 3. Threat Actors Considered

- **Local Wi-Fi / LAN MITM attacker:** Attempts to intercept cleartext traffic, spoof NSD/mDNS announcements, perform DNS rebinding against `.local` hostnames, inject HTTP redirects to public hosts, or forge companion wallet/guardian responses.
- **Malicious or compromised QR code / deep link:** Attempts to coerce the app into connecting to a public IP or CGNAT (`100.64.0.0/10`) address over cleartext HTTP, initiating an Aztec Mainnet handoff, or spoofing `isLocalSimulation` on wire responses.
- **Compromised remote server or CDN:** Attempts to serve tampered Techtree uplift archives, poisoned `.litertlm` model weights, or oversized payloads via redirects.
- **Physical device thief / backup extractor / root-CA proxy:** Attempts to extract secrets via ADB/cloud backups, device-to-device transfer, or user-installed proxy CA certificates.
- **Abusive or modified client:** Attempts to replay requests against `regents-mobile-server` or bypass release authentication via debug local workspace sessions.

---

## 4. Security Controls by Subsystem

### 4.1 Android Keystore, Tink Sealed Vault & Backup Exclusion
- **Hardware-backed Tink AEAD (`app/src/main/kotlin/com/regentslabs/mobile/data/security/SecureVaultStore.kt`):**
  - Initializes `AndroidKeysetManager` with `AesGcmKeyManager.aes256GcmTemplate()` wrapped by `android-keystore://regents_master_aead_v1` (backed by Android Keystore TEE/StrongBox hardware on API 30+ devices).
  - Encrypts all sensitive SharedPreferences values (`KEY_VENICE_API_KEY`, `KEY_BOUNDLESS_API_KEY`, `KEY_CLOAK_BEARER_TOKEN`, offline wallet snapshot, offline chat outbox) and Room database blobs (`chat:<id>`, `mem:<key>`, `ramp:<id>`) with explicit associated authenticated data (AAD).
- **Biometric-sealed `.cloakvault` Guardian shard (`SecureVaultStore.kt`):**
  - Uses a dedicated `AndroidKeyStore` AES-256-GCM key (`regents_cloak_guardian_bio_v2`) configured with `setUserAuthenticationRequired(true)`, `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)` (per-operation `BiometricPrompt.CryptoObject` unlock), and `setInvalidatedByBiometricEnrollment(true)`.
  - Stores sealed ciphertext in `context.noBackupFilesDir/cloak_vault_guardian.sealed` (`bio-v1:<iv>:<ciphertext>` with AAD `"regents-cloak-guardian-v1"`). Refuses plaintext/Tink reads on `bio-v1:` files so biometric authentication cannot be bypassed. On devices without enrolled Strong Biometrics, falls back to Tink AEAD (`tink-v1:`) gated by device-credential authentication at the caller.
- **ECDSA P-256 approval co-signing key (`SecureVaultStore.kt`):**
  - Generates a non-exportable `secp256r1` key pair (`regents_cloak_approval_ec_p256_v1`) in `AndroidKeyStore`, attempting `setIsStrongBoxBacked(true)` first on API 30+ with automatic TEE fallback on `StrongBoxUnavailableException` / `ProviderException`. Exports its SPKI Base64 public key during `POST /v1/pair`, and signs canonical `ApprovalBindingV3` (`v3|<decision>|<jcs>`), v2, and v1 payloads with `SHA256withECDSA` (`p256-der-base64:`).
- **Session-generation isolation & bounded PII memory (`WalletStore.kt`, `ChatStore.kt`, `PreferencesRepository.kt`):**
  - `WalletStore` stamps every live refresh and offline snapshot persist with a monotonic `sessionGeneration` token bumped on sign-out and account switches, preventing late in-flight responses from re-populating a signed-out user's balances.
  - `ChatStore` bounds `threadRedactionMaps` (LRU max 64 threads), `deletedThreadIds` (max 256), and `PendingPaymentLedger` (max 256), and purges all transient PII alias maps and pending prompts on sign-out or thread deletion.
  - `PreferencesRepository.preferences` is strictly side-effect free (one-shot legacy plaintext migration runs explicitly at startup) and memoizes Tink-decrypted fields keyed by ciphertext (cleared on sign-out).
- **Complete backup & transfer exclusion (`AndroidManifest.xml`, `data_extraction_rules.xml`, `backup_rules.xml`):**
  - `android:allowBackup="false"` is set on `<application>`.
  - Both `data_extraction_rules.xml` (`<cloud-backup>` and `<device-transfer>`) and `backup_rules.xml` explicitly exclude `root`, `file`, `database`, `sharedpref`, and `external`.
- **Zero Firebase posture:** No Firebase SDKs, `google-services` plugins, or analytics trackers are bundled.

### 4.2 Network Security Policy & Transport Interceptors
- **System-CA-only trust & HTTPS domain locks (`app/src/main/res/xml/network_security_config.xml`):**
  - `<trust-anchors>` trusts strictly `<certificates src="system" />`—user-installed MITM proxy CAs are rejected in release builds.
  - Explicitly forbids cleartext traffic (`cleartextTrafficPermitted="false"`) for `regents.sh`, `regents-mobile-server.fly.dev`, `api.venice.ai`, `api.inference.boundless.network`, `api.privy.io`, `api.cdp.coinbase.com`, `pay.coinbase.com`, `basescan.org`, and `ts.net` (including all subdomains).
- **`StrictTransportInterceptor` & `LanHostValidator` (`core/.../StrictTransportInterceptor.kt`, `core/.../RegentUniversalQR.kt`):**
  - `RegentsHttpFactory.createEphemeralClient` creates zero-cache, zero-cookie, redirect-disabled (`followRedirects = false`, `followSslRedirects = false`) OkHttp clients with both `PrivacyTransportInterceptor` and `StrictTransportInterceptor` installed as **both** application interceptors and network interceptors (protecting every hop even if redirects are opted in).
  - Non-HTTPS requests are rejected with `IOException` unless `allowLanCleartext == true` **and** `LanHostValidator.isPrivateLanHost(host)` returns `true`.
  - `LanHostValidator.isPrivateLanHost` permits solely `localhost`, non-empty `*.local`, RFC 4291 numeric IPv6 loopback / link-local (`fe80::/10`) / ULA (`fc00::/7`) parsed without DNS calls, and IPv4 RFC 1918 (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), loopback (`127.0.0.0/8`), and link-local (`169.254.0.0/16`).
  - **CGNAT `100.64.0.0/10` is explicitly blocked from cleartext HTTP**—Tailscale companion endpoints must use CA-validated HTTPS `*.ts.net` URLs (`LanHostValidator.isTailscaleHttpsUrl`).
  - `LanHostValidator.isResolvedPrivateLanAddress` guards `.local` and hostname LAN endpoints against DNS rebinding at resolution time.
- **`PrivacyTransportInterceptor` (`LOCAL_ONLY` zero-network guard):**
  - When `AllowedConnectionsPolicy == LOCAL_ONLY`, every outbound request targeting a public host throws `PrivacyPolicyBlockedException` before leaving the socket.
- **Cloak Companion response authentication (`CloakCompanionClient.kt`):**
  - Verifies constant-time HMAC-SHA256 signatures (`X-Cloak-Signature: hmac-sha256=<64-hex>`) derived from `SHA256("cloak-companion-sig-v1:" + hex(SHA256(bearerToken)))` on sensitive desktop responses (`/v1/wallets/summary`, `/v1/vault/guardian-bundle`, OpenFace/Aztec responses), enforces strict `CloakTranscript` validation on `/v1/transfers`, and enforces a `1.48 MB` ceiling on screenshot results.

### 4.3 Aztec / zk.money + Revolut zkTLS Handoff Security
- **Local banking PII, HTML & secret scrubbing (`PrivacyShield.kt`, `CloakAztecModels.kt`):**
  - `BankingPiiGuard` and `AztecLocalProofVerifier.verify()` scan every handoff field, public signal, and Base64-decoded proof payload locally on Android before any proof can leave the device.
  - Rejects IBANs, payment card PANs, Revolut session cookies/tokens/passcodes/device headers, raw HTML documents (`<!doctype`, `<html`, `<head`, `<body`, `<script`, `<form`), secret material detected by `SecretTripwire`, and truncated addresses exceeding 16 characters.
  - Bounds decoded proof payloads to `192 KiB` (`256 KiB` Base64 JSON body) and restricts Revolut payment URLs strictly to `https://revolut.me/` and `https://pay.revolut.com/`.
- **Cryptographic commitment & anti-replay checks (`CloakAztecModels.kt`):**
  - Requires `sha256:<64-lower-hex>` on `intentHash`, `recipientCommitment`, `proofCommitment`, `nullifierHash`, and `noteCommitment` (rejecting bare `0x` hex).
  - Verifies `sha256(decodedProofBytes) == proofCommitment` and `proofCommitment != nullifierHash`, binds `publicSignals` to exact fiat currency/amount (`1.00`–`5,000.00` USD/EUR/GBP), and quantizes `timestampBucket` to 5-minute UTC buckets to prevent exact-second timing correlation.
- **Mainnet wire guard & anti-spoofing (`CloakAztecModels.kt`):**
  - `AztecNetworkKind` allows only preview networks (`aztec-sandbox`, `aztec-testnet`). `isBlockedMainnetName` and `isPreviewSafe` block mainnet, `prod`, `production`, or unknown networks on both handoff creation and deserialization.
  - `AztecZkTlsHandoffSession.isLocalSimulation` is marked `@kotlinx.serialization.Transient` so untrusted wire JSON from desktop or a network attacker can never spoof a local sandbox simulation session.
- **Biometric `ApprovalBindingV3` ECDSA P-256 co-signing (`SecureVaultStore.kt`, `CloakAztecModels.kt`):**
  - Funding (`aztec_zktls_fund`) and claim (`aztec_zktls_claim`) approvals bind exact execution parameters via canonical RFC 8785 JCS `artifactOrArgsSha256` (`sha256(JCS({action, intentHash, network, nullifierHash, proofCommitment, sessionId, targetAsset}))`) and require explicit preview risk confirmation plus Android hardware biometrics and ECDSA P-256 signing.
- **Unconditional `LOCAL_ONLY` teardown (`CloakCompanionStore.kt`):**
  - Transitioning to `AllowedConnectionsPolicy.LOCAL_ONLY` invokes `teardownForLocalOnly()`, which cancels all in-flight remote companion, OpenFace, and Aztec coroutines, clears remote pending Aztec approvals and non-simulation handoff state, blocks new remote Aztec/OpenFace operations, and disables Tailscale fallback (`allowTailscale = false`).

### 4.4 SHA-256 Verified Downloads (Techtree Uplifts & LiteRT-LM Models)
- **Techtree uplift downloads (`core/.../RegentsApiClient.kt`):**
  - Uses a redirect-disabled client (`followRedirects(false)`, `followSslRedirects(false)`), explicitly rejecting 3xx responses.
  - Validates order identifiers (`[A-Za-z0-9-]`, `<= 64` chars), enforces a `32 MiB` streaming download ceiling (`HTTP 413` on overflow), and sanitizes `Content-Disposition` filenames against path traversal.
  - Computes `SHA-256` over the downloaded bytes and rejects the artifact (`HTTP 502`, never saving to disk) if it mismatches either the `X-Package-SHA256` response header or the `expectedSha256` from the authenticated order record.
- **On-device LiteRT-LM checkpoints (`core/.../ChatModels.kt`, `ParallelRangeDownloader.kt`):**
  - Model catalog entries pin exact SHA-256 digests; local `.litertlm` imports and replacements retain the existing verified checkpoint until the candidate file passes both size and SHA-256 checks.

### 4.5 Android Manifest & IPC Surface (`AndroidManifest.xml`)
- Exported entry points are intentionally minimized:
  - `MainActivity`: launcher, `regentsmobile://` custom scheme, `cloak://pair|cloak-pair|aztec-handoff`, `autoVerify="true"` HTTPS App Links (`regents.sh/{mobile,link,techtree}`, `regents-mobile-server.fly.dev/onramp-return`), and `ACTION_SEND` (`text/plain`, `application/pdf`, `image/*`).
  - `AskRegentsProcessTextActivity`: `ACTION_PROCESS_TEXT` (`text/plain`).
  - `RegentsPrivacyTileService` & `RegentsQuickChatTileService`: guarded by `android.permission.BIND_QUICK_SETTINGS_TILE`.
  - `RegentsWalletWidgetProvider`: explicitly `android:exported="false"`.
- Inbound URLs and QR payloads are validated strictly through `RegentUniversalQR` and `LanHostValidator` before updating state or making requests.

---

## 5. Known Gaps & Hardening Roadmap

| Priority | Area | Current Posture | Planned Hardening |
| :--- | :--- | :--- | :--- |
| High | Play Integrity attestation | Not yet wired into Android client or backend verification | Integrate Google Play Integrity API (`StandardIntegrityManager`) with server-issued challenges on account, QR auth, spend-policy, push-token, and checkout mutations |
| High | Cloak Companion LAN TLS & PQC | RFC1918 LAN allows HTTP + HMAC-SHA256 verification; Tailscale uses CA HTTPS | Add constant-time X.509 SPKI-pinned TLS 1.3 (matching iOS `CloakSPKIPinVerifier`), retire cleartext LAN HTTP fallback, and upgrade pairing + LAN TLS 1.3 to hybrid `X25519+ML-KEM-768` forward-secret key exchange |
| Medium | Per-use CryptoObject ECDSA signing | `regents_cloak_approval_ec_p256_v1` requests StrongBox with TEE fallback; UI enforces Class-3 `BiometricPrompt` before signing | Bind `setUserAuthenticationRequired(true)` (`AUTH_BIOMETRIC_STRONG`, timeout `0`) directly on a new ECDSA P-256 key alias via `BiometricPrompt.CryptoObject` (with seamless re-pair migration) |
| Low | Transitive Gradle dependency auditing | Dependabot alerts enabled; Android Lint `abortOnError = true` enforces fatal security rules (`TrustAllX509TrustManager`, `AllowBackup`, `ExportedService`, `UnsafeCryptoAlgorithm`, `HardcodedDebugMode`, `SetWorldReadable`, `SetWorldWritable`) | Add Gradle dependency verification (`verification-metadata.xml` or SBOM / OSV scan in CI) |

---

## 6. Maintenance & Pull Request Policy

Every PR modifying any of the following security-sensitive paths **must** either update `THREAT_MODEL.md` in the same PR or include `Threat-Model: reviewed` (with a brief rationale) in the PR description:

- `app/src/main/kotlin/com/regentslabs/mobile/data/security/`
- `core/src/main/kotlin/com/regentslabs/mobile/core/network/`
- `core/src/main/kotlin/com/regentslabs/mobile/core/security/`
- `app/src/main/kotlin/com/regentslabs/mobile/ui/features/wallet/`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/res/xml/network_security_config.xml`, `data_extraction_rules.xml`, `backup_rules.xml`
- Signing / release build configurations (`app/build.gradle.kts`, `.github/workflows/android-release.yml`)

This policy is enforced automatically by `.github/workflows/security-review.yml`.
