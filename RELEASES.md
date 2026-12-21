# Regents Mobile Android — Release Log

All Android releases are built with JDK 21, Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.3.21` (`minSdk 30`, `targetSdk 36`, `arm64-v8a` R8 minified + resource shrunk) and verified with `apksigner` (APK Signature Scheme v2) and `jarsigner` (Play Store AAB).

---

## `v3.0.0-beta.11` (`versionCode 11`) — 2026-12-21

- **Commit SHA:** `1b65221` (signed tag `v3.0.0-beta.11`)
- **Rollback Target:** `v3.0.0-beta.10` (`3cf04ec`, `versionCode 10`) / pre-refactor `main` (`61e193c`)
- **GitHub Release:** `https://github.com/regents-ai/android/releases/tag/v3.0.0-beta.11`
- **Artifacts & SHA-256:**
  - `regents-android-v3.0.0-beta.11-arm64.apk` (`37 MB`): `5cb5a57e9e46b618ad46dd622881bfcf3901540c57faec2bbecd34e97bbedb23`
  - `regents-android-v3.0.0-beta.11.aab` (`25 MB`, staged locally for Play Console): `7f8fbb8cb370975fa41b3ddd0fd0a96576d8bc6aef79c6d7727337bddc8cac5c`
- **Signing Verification:**
  - `apksigner verify --verbose --print-certs`: **Verifies** (v2 scheme `true`, certificate SHA-256 `c080d0460cb88d3ff65b8119557572931603aeed522385049cf231ccc18c085a`, matching `https://regents.sh/.well-known/assetlinks.json`).
  - `jarsigner -verify`: **`jar verified.`**
- **Automated Verification Evidence:**
  - `:core:test`: `18` suites, `114` executed, `0` failed, `0` errors, `0` skipped (`CorePackageArchitectureTest` enforces `0`-cycle `:core` DAG).
  - `:app:testDebugUnitTest`: `5` suites, `42` executed, `0` failed, `0` errors, `0` skipped (`ArchitectureInvariantsTest` + bounded `PendingPaymentLedgerTest`).
  - `:app:lintDebug`: Passed with `abortOnError = true` and 7 fatal Android security lint checks (`TrustAllX509TrustManager`, `AllowBackup`, `ExportedService`, `UnsafeCryptoAlgorithm`, `HardcodedDebugMode`, `SetWorldReadable`, `SetWorldWritable`).
  - `:app:assembleRelease` & `:app:bundleRelease`: Passed with live public Privy & CDP IDs and Play upload signing.
- **Summary of Changes:**
  - Isolated `LocalModelDownloadCoordinator`, `AztecHandoffCoordinator`, and `CloakApprovalCoordinator` out of `ChatStore` and `CloakCompanionStore` without changing `RegentsAppViewModel`'s public surface.
  - Added monotonic `sessionGeneration` token in `WalletStore`, bounded `PendingPaymentLedger` (`256`), bounded `ChatStore` PII redaction maps (LRU `64`), and purged transient PII maps on sign-out and account switch.
  - Made `PreferencesRepository.preferences` strictly side-effect free (explicit startup `migrateLegacySecretsIfNeeded()`), memoized Tink-decrypted fields by ciphertext, moved `RegentAppearance` to `core.model`, and added `.distinctUntilChanged()` to `MainActivity.observeWindowSecurity()`.
  - Relocated `LanHostValidator` (`core.security`) and `RegentsJson` (`core.model`) to enforce a strict `0`-cycle `:core` package DAG.
  - Requested StrongBox backing (with TEE fallback) on Android Keystore ECDSA P-256 approval keys and updated `THREAT_MODEL.md`.
