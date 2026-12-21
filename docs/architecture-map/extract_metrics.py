#!/usr/bin/env python3
"""
Extract exact disk-verified metrics for regents-ai/android Architecture Map.
Prints JSON with commit SHA, tag, total files/LOC, per-node files/LOC, and test counts.
"""
import json
import os
import re
import subprocess
from collections import defaultdict
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]

NODE_RULES = [
    ("main_activity", lambda r: r in {
        "app/src/main/kotlin/com/regentslabs/mobile/MainActivity.kt",
        "app/src/main/kotlin/com/regentslabs/mobile/RegentsApplication.kt",
        "app/src/main/kotlin/com/regentslabs/mobile/system/RegentsQuickSettingsTiles.kt",
        "app/src/main/kotlin/com/regentslabs/mobile/widget/RegentsWalletWidgetProvider.kt",
    }),
    ("nav_shell", lambda r: r in {
        "app/src/main/kotlin/com/regentslabs/mobile/ui/navigation/RegentsNavigation.kt",
        "app/src/main/kotlin/com/regentslabs/mobile/debug/DebugUiStressFixtures.kt",
    } or "/ui/theme/" in r or "/ui/components/" in r),
    ("chat_ui", lambda r: "/ui/features/chat/" in r or "/core/markdown/" in r),
    ("wallet_agents_ui", lambda r: "/ui/features/wallet/" in r or "/ui/features/agents/" in r or "/ui/features/requests/" in r),
    ("cloak_auth_ui", lambda r: any(x in r for x in [
        "/ui/features/auth/", "/ui/features/cloak/", "/ui/features/shared/",
        "/ui/features/scanner/", "/ui/features/settings/", "/ui/features/help/",
    ])),
    ("app_vm", lambda r: r in {
        "app/src/main/kotlin/com/regentslabs/mobile/viewmodel/RegentsAppViewModel.kt",
        "app/src/main/kotlin/com/regentslabs/mobile/viewmodel/RegentsUiModels.kt",
        "app/src/main/kotlin/com/regentslabs/mobile/viewmodel/stores/RegentsStoreHost.kt",
        "app/src/main/kotlin/com/regentslabs/mobile/viewmodel/stores/NavigationRouterStore.kt",
    }),
    ("chat_store", lambda r: r.endswith("/ChatStore.kt")),
    ("model_dl_coord", lambda r: r.endswith("/LocalModelDownloadCoordinator.kt")),
    ("cloak_store", lambda r: r.endswith("/CloakCompanionStore.kt")),
    ("aztec_coord", lambda r: r.endswith("/AztecHandoffCoordinator.kt")),
    ("approval_coord", lambda r: r.endswith("/CloakApprovalCoordinator.kt")),
    ("wallet_store", lambda r: r.endswith("/WalletStore.kt") or r.endswith("/PendingPaymentLedger.kt")),
    ("agents_store", lambda r: r.endswith("/AgentsStore.kt")),
    ("privacy_shield", lambda r: any(r.endswith(x) for x in [
        "/PrivacyShield.kt", "/RegentsModelPathGuard.kt",
        "/RegentUniversalPrivacyMode.kt", "/LanHostValidator.kt",
    ])),
    ("hybrid_cascade", lambda r: any(r.endswith(x) for x in [
        "/HybridInferenceCascade.kt", "/ChatModels.kt", "/InferenceParameters.kt",
        "/NetworkPosture.kt", "/RegentsTools.kt",
    ])),
    ("on_device_engine", lambda r: r.endswith("/DeviceServices.kt")),
    ("range_downloader", lambda r: r.endswith("/ParallelRangeDownloader.kt")),
    ("cloud_clients", lambda r: r.endswith("/PrivateCloudClients.kt")),
    ("cloak_client", lambda r: r.endswith("/CloakCompanionClient.kt")),
    ("cloak_models", lambda r: r.endswith("/CloakCompanionModels.kt")),
    ("aztec_models", lambda r: r.endswith("/CloakAztecModels.kt")),
    ("nsd_discovery", lambda r: r.endswith("/CloakNsdDiscovery.kt")),
    ("universal_qr", lambda r: "/core/qr/" in r),
    ("privy_auth", lambda r: "/data/auth/" in r),
    ("api_client", lambda r: r.endswith("/RegentsApiClient.kt") or r.endswith("/FeedbackSubmitter.kt")),
    ("wallet_models", lambda r: any(r.endswith(x) for x in [
        "/BaseUSDC.kt", "/RegentFundingWaterfallPolicy.kt", "/RegentsAccountModels.kt",
        "/RegentsModels.kt", "/TechtreeUpliftOrder.kt", "/RegentHelpCatalog.kt",
        "/RegentCommandPaletteMatcher.kt", "/RegentsJson.kt", "/RegentAppearance.kt",
    ])),
    ("notifications", lambda r: r.endswith("/RegentsNotificationCoordinator.kt")),
    ("secure_vault", lambda r: "/data/security/" in r),
    ("room_db", lambda r: r.endswith("/RegentsDatabase.kt")),
    ("prefs_repo", lambda r: r.endswith("/PreferencesRepository.kt")),
    ("transport_guard", lambda r: r.endswith("/StrictTransportInterceptor.kt")),
]

COMMON_FILES = [
    "settings.gradle.kts",
    "build.gradle.kts",
    "app/build.gradle.kts",
    "core/build.gradle.kts",
    "gradle/libs.versions.toml",
    "app/src/main/AndroidManifest.xml",
    "app/src/main/res/xml/network_security_config.xml",
    "app/proguard-rules.pro",
    "THREAT_MODEL.md",
    ".github/workflows/android-ci.yml",
    ".github/workflows/android-release.yml",
    ".github/workflows/security-review.yml",
]


def main():
    sha = subprocess.check_output(["git", "-C", str(REPO), "rev-parse", "--short", "HEAD"], text=True).strip()
    tag = subprocess.check_output(["git", "-C", str(REPO), "describe", "--tags", "--abbrev=0"], text=True).strip()

    node_files = defaultdict(list)
    node_loc = defaultdict(int)
    unmatched = []
    test_loc = 0
    test_files = 0
    core_tests = 0
    app_tests = 0
    instrumented_tests = 0

    for root, dirs, files in os.walk(REPO):
        dirs[:] = [d for d in dirs if d not in (".git", ".gradle", "build", ".idea", "docs")]
        for f in sorted(files):
            if not f.endswith(".kt"):
                continue
            p = Path(root) / f
            rel = p.relative_to(REPO).as_posix()
            txt = p.read_text(encoding="utf-8", errors="replace")
            loc = len(txt.splitlines())
            if "/src/main/" in rel:
                matched = [nid for nid, fn in NODE_RULES if fn(rel)]
                if len(matched) != 1:
                    unmatched.append((rel, matched))
                else:
                    node_files[matched[0]].append(rel)
                    node_loc[matched[0]] += loc
            elif "/src/test/" in rel or "/src/androidTest/" in rel:
                test_files += 1
                test_loc += loc
                cnt = len(re.findall(r"@Test\b", txt))
                if rel.startswith("core/"):
                    core_tests += cnt
                elif "/src/androidTest/" in rel:
                    instrumented_tests += cnt
                else:
                    app_tests += cnt

    if unmatched:
        raise SystemExit(f"Unmatched production Kotlin files: {unmatched}")

    common_loc = 0
    common_present = []
    for f in COMMON_FILES:
        p = REPO / f
        if p.exists():
            common_present.append(f)
            common_loc += len(p.read_text(encoding="utf-8", errors="replace").splitlines())

    out = {
        "commit": sha,
        "tag": tag,
        "prodKotlinFiles": sum(len(v) for v in node_files.values()),
        "prodKotlinLoc": sum(node_loc.values()),
        "commonConfigFiles": len(common_present),
        "commonConfigLoc": common_loc,
        "totalMappedFiles": sum(len(v) for v in node_files.values()) + len(common_present),
        "totalMappedLoc": sum(node_loc.values()) + common_loc,
        "testFiles": test_files,
        "testLoc": test_loc,
        "coreUnitTests": core_tests,
        "appUnitTests": app_tests,
        "instrumentedTests": instrumented_tests,
        "nodes": {
            nid: {"files": len(node_files[nid]), "loc": node_loc[nid]}
            for nid, _ in NODE_RULES
        },
        "common": {"files": len(common_present), "loc": common_loc},
    }
    print(json.dumps(out, indent=2))


if __name__ == "__main__":
    main()
