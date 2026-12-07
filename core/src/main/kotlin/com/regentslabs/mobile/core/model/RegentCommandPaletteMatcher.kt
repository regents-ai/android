package com.regentslabs.mobile.core.model

import java.util.Locale

/**
 * Deterministic fuzzy ranker for the Regents Command Palette matching iOS `RegentCommandPaletteMatcher`.
 * Scores exact match > prefix > word-boundary prefix > substring > subsequence with title priority.
 */
object RegentCommandPaletteMatcher {

    data class Candidate(
        val id: String,
        val title: String,
        val keywords: List<String> = emptyList(),
    )

    fun rank(candidates: List<Candidate>, rawQuery: String): List<String> {
        val query = rawQuery.trim().lowercase(Locale.US)
        if (query.isEmpty()) return candidates.map { it.id }

        data class Scored(val id: String, val score: Int, val index: Int)
        val scored = ArrayList<Scored>(candidates.size)

        candidates.forEachIndexed { idx, item ->
            var best = 0
            val fields = buildList(1 + item.keywords.size) {
                add(item.title)
                addAll(item.keywords)
            }
            fields.forEachIndexed { fieldIdx, field ->
                val lower = field.lowercase(Locale.US)
                val bonus = if (fieldIdx == 0) 40 else 0
                val fieldScore = when {
                    lower == query -> 500 + bonus
                    lower.startsWith(query) -> 400 + bonus
                    lower.split(WORD_DELIMITER).any { it.startsWith(query) } -> 300 + bonus
                    lower.contains(query) -> 200 + bonus
                    isSubsequence(query, lower) -> 100 + bonus
                    else -> 0
                }
                if (fieldScore > best) best = fieldScore
            }
            if (best > 0) {
                scored += Scored(item.id, best, idx)
            }
        }

        scored.sortWith(compareByDescending<Scored> { it.score }.thenBy { it.index })
        return scored.map { it.id }
    }

    private val WORD_DELIMITER = Regex("[^a-z0-9]+")

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var nIdx = 0
        var hIdx = 0
        while (nIdx < needle.length && hIdx < haystack.length) {
            if (needle[nIdx] == haystack[hIdx]) nIdx++
            hIdx++
        }
        return nIdx == needle.length
    }
}
