package com.regentslabs.mobile.core.security

import java.io.File
import java.io.IOException

/**
 * Fail-closed path traversal guard for on-device model storage (`noBackupFilesDir/local_models`).
 * Mirrors iOS `ModelManager.modelFileURL` security checks verified by Challenger regression tests.
 */
object RegentsModelPathGuard {

    private val SAFE_MODEL_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")

    /**
     * Validates a relative model file name (single path segment, no traversal, no slashes,
     * no control characters, no dot-only segments, no percent-encoded separators).
     */
    fun validateFileName(raw: String): String? {
        if (raw.isBlank()) return null
        if (raw.any { it.code < 0x20 || it.code == 0x7F }) return null
        if (raw.contains('/') || raw.contains('\\')) return null
        if (raw == "." || raw == ".." || raw.contains("..")) return null
        val lower = raw.lowercase()
        if (lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c")) return null
        if (!SAFE_MODEL_ID_REGEX.matches(raw)) return null
        return raw
    }

    /**
     * Converts a curated model identifier (which may legitimately contain one org slash such as
     * `google/gemma-4-E2B-it`) into a validated single filename stem, strictly blocking traversal.
     */
    fun validateModelIdStem(modelId: String): String? {
        val trimmed = modelId.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("/") || trimmed.startsWith("\\") || trimmed.contains('\\')) return null
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return null
        val segments = trimmed.split('/')
        if (segments.isEmpty() || segments.size > 2) return null
        if (segments.any { seg -> seg.isEmpty() || seg == "." || seg == ".." || seg.contains("..") }) return null
        val flattened = segments.joinToString("_")
        return validateFileName(flattened)
    }

    /**
     * Resolves a validated single-segment file strictly inside [baseDir], throwing [IOException]
     * if validation fails or canonical path containment is violated.
     */
    @Throws(IOException::class)
    fun resolveInside(baseDir: File, fileName: String): File {
        val valid = validateFileName(fileName)
            ?: throw IOException("Rejected unsafe model file name.")
        val canonicalBase = baseDir.canonicalFile
        val candidate = File(canonicalBase, valid).canonicalFile
        val expectedPrefix = canonicalBase.path.let { p ->
            if (p.endsWith(File.separator)) p else p + File.separator
        }
        if (!candidate.path.startsWith(expectedPrefix)) {
            throw IOException("Rejected model path escaping base directory.")
        }
        return candidate
    }
}
