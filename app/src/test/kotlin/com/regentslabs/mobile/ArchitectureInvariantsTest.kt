package com.regentslabs.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural & security-lifecycle invariant tests for `:app`.
 */
class ArchitectureInvariantsTest {

    private fun appMainKotlinDir(): File {
        val candidates = listOf(
            File("src/main/kotlin/com/regentslabs/mobile"),
            File("app/src/main/kotlin/com/regentslabs/mobile"),
        )
        return candidates.first { it.isDirectory }
    }

    @Test
    fun preferencesRepositoryDoesNotImportUiThemeAndHasSideEffectFreeReads() {
        val file = File(appMainKotlinDir(), "data/local/PreferencesRepository.kt")
        val text = file.readText()
        assertFalse(
            "data.local.PreferencesRepository must not import Compose ui.theme",
            text.contains("import com.regentslabs.mobile.ui.theme."),
        )
        assertTrue(
            "PreferencesRepository must import RegentAppearance from core.model",
            text.contains("import com.regentslabs.mobile.core.model.RegentAppearance"),
        )
        val mapBlockStart = text.indexOf("val preferences: Flow<RegentsPreferences>")
        val mapBlockEnd = text.indexOf(".flowOn(Dispatchers.IO)", mapBlockStart)
        assertTrue(mapBlockStart >= 0 && mapBlockEnd > mapBlockStart)
        val readFlowBody = text.substring(mapBlockStart, mapBlockEnd)
        assertFalse(
            "PreferencesRepository.preferences read Flow must never call regentsDataStore.edit",
            readFlowBody.contains("regentsDataStore.edit") || readFlowBody.contains("migrateLegacy"),
        )
        assertTrue(
            "PreferencesRepository must expose explicit startup migration",
            text.contains("suspend fun migrateLegacySecretsIfNeeded()"),
        )
    }

    @Test
    fun mainActivityWindowSecurityUsesDistinctUntilChanged() {
        val file = File(appMainKotlinDir(), "MainActivity.kt")
        val text = file.readText()
        val start = text.indexOf("private fun observeWindowSecurity()")
        val end = text.indexOf("private fun handleExternalEffect", start)
        assertTrue(start >= 0 && end > start)
        val body = text.substring(start, end)
        assertTrue(
            "observeWindowSecurity must deduplicate root uiState emissions with distinctUntilChanged()",
            body.contains(".distinctUntilChanged()"),
        )
    }

    @Test
    fun secureVaultRequestsStrongBoxWithTeeFallback() {
        val file = File(appMainKotlinDir(), "data/security/SecureVaultStore.kt")
        val text = file.readText()
        assertTrue(text.contains("setIsStrongBoxBacked(true)"))
        assertTrue(text.contains("StrongBoxUnavailableException"))
    }

    @Test
    fun walletStoreGuardsLiveRefreshesWithSessionGenerationToken() {
        val file = File(appMainKotlinDir(), "viewmodel/stores/WalletStore.kt")
        val text = file.readText()
        assertTrue(text.contains("private val sessionGeneration = AtomicLong(0L)"))
        assertTrue(text.contains("fun invalidateSessionGeneration()"))
        assertTrue(text.contains("persistOfflineSnapshot(expectedGen = gen)"))
    }

    @Test
    fun godStoresDelegateToIsolatedCoordinators() {
        val storesDir = File(appMainKotlinDir(), "viewmodel/stores")
        assertTrue(File(storesDir, "LocalModelDownloadCoordinator.kt").isFile)
        assertTrue(File(storesDir, "AztecHandoffCoordinator.kt").isFile)
        assertTrue(File(storesDir, "CloakApprovalCoordinator.kt").isFile)
    }
}
