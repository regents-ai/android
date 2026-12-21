package com.regentslabs.mobile.core

import com.regentslabs.mobile.core.model.RegentAppearance
import com.regentslabs.mobile.core.model.RegentsJson
import com.regentslabs.mobile.core.security.LanHostValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural conformance tests enforcing a strict 0-cycle package DAG across `:core`:
 * `core.security` (leaf) <- `core.model` <- `core.qr` <- `core.network`.
 */
class CorePackageArchitectureTest {

    private fun coreMainKotlinDir(): File {
        val candidates = listOf(
            File("src/main/kotlin/com/regentslabs/mobile/core"),
            File("core/src/main/kotlin/com/regentslabs/mobile/core"),
        )
        return candidates.first { it.isDirectory }
    }

    @Test
    fun corePackagesFormStrictAcyclicDag() {
        val root = coreMainKotlinDir()
        val files = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected :core production Kotlin files", files.isNotEmpty())

        val pkgRegex = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
        val impRegex = Regex("""^import\s+(com\.regentslabs\.mobile\.core\.[\w.]+)""", RegexOption.MULTILINE)

        val pkgs = mutableSetOf<String>()
        val adj = mutableMapOf<String, MutableSet<String>>()

        for (file in files) {
            val text = file.readText()
            val pkg = pkgRegex.find(text)?.groupValues?.get(1) ?: continue
            pkgs += pkg
            val targets = adj.getOrPut(pkg) { mutableSetOf() }
            for (m in impRegex.findAll(text)) {
                val imp = m.groupValues[1]
                val segments = imp.split('.')
                // Package prefix is com.regentslabs.mobile.core.<subpkg>
                if (segments.size >= 5) {
                    val targetPkg = segments.take(5).joinToString(".")
                    if (targetPkg != pkg) targets += targetPkg
                }
            }
        }

        // 1. Leaf & strict tier assertions
        assertEquals(
            "core.security must remain a pure leaf package",
            emptySet<String>(),
            adj["com.regentslabs.mobile.core.security"].orEmpty(),
        )
        assertFalse(
            "core.model must not import core.qr",
            "com.regentslabs.mobile.core.qr" in adj["com.regentslabs.mobile.core.model"].orEmpty(),
        )
        assertFalse(
            "core.model must not import core.network",
            "com.regentslabs.mobile.core.network" in adj["com.regentslabs.mobile.core.model"].orEmpty(),
        )
        assertFalse(
            "core.qr must not import core.network",
            "com.regentslabs.mobile.core.network" in adj["com.regentslabs.mobile.core.qr"].orEmpty(),
        )

        // 2. Kahn's topological sort verifying 0 package cycles across all :core packages
        val indeg = pkgs.associateWith { 0 }.toMutableMap()
        for ((_, targets) in adj) {
            for (v in targets) {
                if (v in indeg) indeg[v] = (indeg[v] ?: 0) + 1
            }
        }
        val queue = ArrayDeque(indeg.filterValues { it == 0 }.keys)
        var visited = 0
        while (queue.isNotEmpty()) {
            val u = queue.removeFirst()
            visited++
            for (v in adj[u].orEmpty()) {
                if (v in indeg) {
                    val next = (indeg[v] ?: 0) - 1
                    indeg[v] = next
                    if (next == 0) queue.addLast(v)
                }
            }
        }
        assertEquals("Expected 0 package cycles in :core", pkgs.size, visited)
    }

    @Test
    fun relocatedCorePrimitivesAreAccessibleInCanonicalPackages() {
        assertTrue(LanHostValidator.isPrivateLanHost("192.168.1.42"))
        assertFalse(LanHostValidator.isPrivateLanHost("100.64.0.1"))
        assertTrue(RegentsJson.default.configuration.ignoreUnknownKeys)
        assertEquals(3, RegentAppearance.entries.size)
    }
}
