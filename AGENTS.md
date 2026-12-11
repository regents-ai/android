# AGENTS.md — Regents Mobile Android (`regents-ai/android`)

Operating rules and engineering guardrails for coding agents working in this repository.

## 1. Repository Architecture & Parity Targets

- **Modules:**
  - `:core` — Pure Kotlin/JVM domain models, Base USDC exact integer math (`BaseUSDC`, `PreparedUsdcTransfer`), Privacy Shield / Secret Tripwire / Cloak Redaction Guard, strict LAN/Tailscale host validators, Markdown/LaTeX parser, and OkHttp/SSE/Cloak Companion v3 clients (fast JVM JUnit tests via `:core:test`).
  - `:app` — 100% Jetpack Compose + Material 3 + Jetpack Navigation 3 UI, `RegentsAppViewModel` delegating to 5 stores (`NavigationRouterStore`, `WalletStore`, `ChatStore`, `AgentsStore`, `CloakCompanionStore`), Tink AES-256-GCM encrypted Room DB, LiteRT-LM on-device runtime, Privy SDK, CameraX/ML Kit Universal QR Scanner, and NSD mDNS discovery.
- **Design Parity:** Visual design, typography (`Archivo` `1.05x` cap scale + `Geist`), 5×3 `RegentEmblem` crown, Metal-ported `.field` / `.glows` / `.plain` backdrops, launch-straight-into-Chat flow, modal `SignInSheet`, and unboxed hairline lists must stay aligned with **Regents iOS 3.0**.
- **Ecosystem Cross-Links:** Flagship companion surfaces are **[Regents Cloak](https://regents.sh/cloak)** (`0.9.3 Beta` desktop companion) and **[Techtree](https://regents.sh/techtree)**, documented at **[regents.sh/docs](https://regents.sh/docs)**.

## 2. Hard Security & Platform Constraints

- **Zero Firebase:** Never add Firebase SDKs (`firebase-*`), `google-services` Gradle plugin, `google-services.json`, or Firebase Test Lab. Push token registration uses direct server-side delivery without bundling Firebase into Android unless explicitly instructed otherwise.
- **Zero `.env` Reads & Zero Secret Leaks:** Never read `.env` files, print keystore passwords, dump `keystore.properties`, or commit `local.properties` / `.jks` / credentials. Release signing reads strictly from external `~/.regents-android-signing/keystore.properties` or CI secrets.
- **Fail-Closed Release Auth Guard:** `app/build.gradle.kts` rejects any `:app:*Release*` build when `REGENTS_PRIVY_APP_ID` is blank, and `PrivyAuthManager.startLocalWorkspaceSession()` is strictly disabled whenever `isPrivyConfigured || !BuildConfig.DEBUG`. Never weaken or bypass either guard.
- **Never Publish to Google Play Production Without Explicit Founder Go:** Agents may build, sign, cryptographically verify, and stage internal beta `.apk` / `.aab` artifacts locally (e.g., `~/.regents-android-signing/releases/<version>/`) with `SHA256SUMS.txt` and `RELEASE_NOTES.md`, but must never upload to Play Store Production or publish public store listings without explicit founder authorization.

## 3. Build, Signing & R8 Rules

- **Toolchain:** JDK 21, Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.3.21`, `minSdk 30` (Android 11 is the oldest supported version), `compileSdk 37.2`, `targetSdk 36`.
- **Standard Verification Commands:**
  ```bash
  ./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
  ```
- **Release Builds (`arm64-v8a`, R8 Minified + Resource Shrunk):**
  - Keep `abiFilters += "arm64-v8a"` on `release` (prevents 32-bit LiteRT-LM `UnsatisfiedLinkError` and keeps AAB ~24 MB / APK ~37 MB).
  - Always separate debug instrumentation runs (which rely on preview mode when `REGENTS_PRIVY_APP_ID` is unset) from production-configured `:app:assembleRelease` / `:app:bundleRelease` runs (which require live `REGENTS_PRIVY_APP_ID` and `REGENTS_PRIVY_CLIENT_ID`).
  - After building release artifacts, verify signing with `apksigner verify --verbose --print-certs` (APK) and `jarsigner -verify` (AAB), and test cold launch + local Room/Tink/Serialization flows on a live `arm64-v8a` Android emulator to catch R8 keep-rule regressions early.

## 4. Emulator UI Tests & GitHub Actions CI Hygiene

- **CI Workflows:**
  - `.github/workflows/android-ci.yml` runs `build-and-unit-tests` (unit tests, Debug APK, R8 Release AAB verification with CI placeholder `REGENTS_PRIVY_APP_ID`, Android Lint) followed by `emulator-ui-tests` on a KVM-accelerated Android 36 (`pixel_6`) AVD.
  - `.github/workflows/android-release.yml` (`workflow_dispatch`) builds and verifies a signed Play Store Release AAB and shreds the temporary keystore in `if: always()`.
- **Compose Instrumentation Synchronization Rules (`RegentsAppInstrumentedTest.kt`):**
  - Always `waitUntil` expected state after tab switches (DataStore tab persistence and `PrivyAuthManager` startup are async).
  - After dismissing any `ModalBottomSheet` via Back, always wait until `onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()` before clicking underlying tabs so dismissing scrims on API 36 do not swallow taps.
  - Verify `adb logcat` reports `0` FATAL exceptions, `0` ANRs, and `0` R8 `NoSuchMethodError` / `ClassNotFoundException` / `SerializationException` errors during live emulator walkthroughs.
- **No `gh run watch` Tight Polling Loops:** Never poll `gh run watch` or `gh run view` in tight shell loops. Trigger CI via `git push`, check status once or on a spaced schedule via bounded `gh run view --json status,conclusion,jobs`, and inspect failures cleanly by downloading the `android-ui-test-report` artifact instead of grepping raw console noise.

## 5. Gradle Cache & Disk Hygiene

Android R8 builds and multi-API Gradle transforms quickly accumulate `4–6+ GB` in `~/.gradle/caches` and `app/build/intermediates`. After completing release builds or major verification cycles:

1. Copy verified release artifacts to the external staging directory first (`~/.regents-android-signing/releases/<version>/`).
2. Stop idle Gradle daemons and prune temporary caches while keeping dependency downloads (`modules-2`) intact:
   ```bash
   ./gradlew --stop
   rm -rf ~/.gradle/caches/build-cache-1 \
          ~/.gradle/caches/*/transforms \
          ~/.gradle/caches/*/executionHistory \
          ~/.gradle/caches/*/fileHashes \
          app/build/intermediates app/build/tmp app/build/kspCaches app/build/kotlin
   ```
3. Confirm available space on `/` (`df -h /`) and confirm staged release artifacts remain intact.
