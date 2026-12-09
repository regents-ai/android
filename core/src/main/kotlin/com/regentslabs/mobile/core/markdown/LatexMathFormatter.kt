package com.regentslabs.mobile.core.markdown

/**
 * Pure-Kotlin LaTeX math formatter mirroring `LatexMath.swift` symbol tables, fractions,
 * roots, blackboard bold, accents, Greek letters, operators, relations, and Unicode scripts.
 */
object LatexMathFormatter {

    private val SUPERSCRIPTS: Map<Char, Char> = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
        'n' to 'ⁿ', 'i' to 'ⁱ', 'x' to 'ˣ', 'y' to 'ʸ', 't' to 'ᵗ',
        'k' to 'ᵏ', 'm' to 'ᵐ', 'a' to 'ᵃ', 'b' to 'ᵇ', 'c' to 'ᶜ',
        'd' to 'ᵈ', 'e' to 'ᵉ', 'T' to 'ᵀ',
    )

    private val SUBSCRIPTS: Map<Char, Char> = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'h' to 'ₕ', 'i' to 'ᵢ', 'j' to 'ⱼ',
        'k' to 'ₖ', 'l' to 'ₗ', 'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ',
        'p' to 'ₚ', 'r' to 'ᵣ', 's' to 'ₛ', 't' to 'ₜ', 'u' to 'ᵤ',
        'v' to 'ᵥ', 'x' to 'ₓ',
    )

    private val BLACKBOARD: Map<Char, String> = mapOf(
        'C' to "ℂ", 'H' to "ℍ", 'N' to "ℕ", 'P' to "ℙ", 'Q' to "ℚ", 'R' to "ℝ", 'Z' to "ℤ",
    )

    private val COMMON_FRACTIONS: Map<Pair<String, String>, String> = mapOf(
        ("1" to "2") to "½",
        ("1" to "3") to "⅓",
        ("2" to "3") to "⅔",
        ("1" to "4") to "¼",
        ("3" to "4") to "¾",
        ("1" to "5") to "⅕",
        ("1" to "8") to "⅛",
    )

    private val COMMANDS: Map<String, String> = linkedMapOf(
        // Big operators
        "sum" to "∑", "prod" to "∏", "coprod" to "∐",
        "iiint" to "∭", "iint" to "∬", "oint" to "∮", "int" to "∫",
        "bigcup" to "⋃", "bigcap" to "⋂", "bigoplus" to "⨁", "bigotimes" to "⨂",
        "limsup" to "lim sup", "liminf" to "lim inf", "argmin" to "arg min", "argmax" to "arg max",
        // Binary operators
        "pm" to "±", "mp" to "∓", "times" to "×", "cdot" to "·", "div" to "÷",
        "ast" to "∗", "star" to "⋆", "circ" to "∘", "bullet" to "•",
        "oplus" to "⊕", "ominus" to "⊖", "otimes" to "⊗", "oslash" to "⊘", "odot" to "⊙",
        "wedge" to "∧", "land" to "∧", "vee" to "∨", "lor" to "∨",
        "cap" to "∩", "cup" to "∪", "setminus" to "∖", "dagger" to "†", "ddagger" to "‡",
        // Relations & arrows
        "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥",
        "neq" to "≠", "ne" to "≠", "approx" to "≈", "equiv" to "≡",
        "propto" to "∝", "simeq" to "≃", "sim" to "∼", "cong" to "≅",
        "ll" to "≪", "gg" to "≫",
        "notin" to "∉", "in" to "∈", "ni" to "∋",
        "subseteq" to "⊆", "subset" to "⊂", "supseteq" to "⊇", "supset" to "⊃",
        "leftrightarrow" to "↔", "Leftrightarrow" to "⇔",
        "rightarrow" to "→", "to" to "→", "leftarrow" to "←",
        "Rightarrow" to "⇒", "implies" to "⇒", "Leftarrow" to "⇐", "iff" to "⇔", "mapsto" to "↦",
        "perp" to "⊥", "parallel" to "∥", "mid" to "∣", "vdash" to "⊢", "models" to "⊨",
        "triangleq" to "≜", "coloneqq" to "≔",
        // Lowercase Greek
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
        "varepsilon" to "ε", "epsilon" to "ϵ", "zeta" to "ζ", "eta" to "η",
        "vartheta" to "ϑ", "theta" to "θ", "iota" to "ι", "kappa" to "κ",
        "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
        "varpi" to "ϖ", "pi" to "π", "varrho" to "ϱ", "rho" to "ρ",
        "varsigma" to "ς", "sigma" to "σ", "tau" to "τ", "upsilon" to "υ",
        "varphi" to "φ", "phi" to "ϕ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
        // Uppercase Greek
        "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ",
        "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ",
        "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        // Calculus, Physics, Logic & Delimiters
        "partial" to "∂", "nabla" to "∇", "hbar" to "ℏ", "hslash" to "ℏ",
        "infty" to "∞", "ell" to "ℓ", "aleph" to "ℵ", "wp" to "℘",
        "emptyset" to "∅", "varnothing" to "∅",
        "forall" to "∀", "nexists" to "∄", "exists" to "∃", "neg" to "¬", "lnot" to "¬",
        "angle" to "∠", "triangle" to "△", "square" to "□", "Box" to "□", "Diamond" to "◇",
        "prime" to "′", "degree" to "°", "deg" to "°",
        "cdots" to "⋯", "ldots" to "…", "dots" to "…", "vdots" to "⋮", "ddots" to "⋱",
        "langle" to "⟨", "rangle" to "⟩", "lfloor" to "⌊", "rfloor" to "⌋",
        "lceil" to "⌈", "rceil" to "⌉", "Vert" to "‖", "lVert" to "‖", "rVert" to "‖",
        "vert" to "|", "lvert" to "|", "rvert" to "|",
        "therefore" to "∴", "because" to "∵", "checkmark" to "✓",
        // Spacing
        "quad" to "  ", "qquad" to "    ",
    )

    fun format(latex: String): String {
        if (latex.isBlank()) return ""
        var s = latex.trim()
        // Strip scalable delimiter modifiers (\left / \right) without corrupting \leftarrow / \rightarrow.
        s = Regex("""\\(?:left|right)(?![A-Za-z])""").replace(s, "")
        s = formatEnvironments(s)
        // Expand structured commands recursively (innermost first)
        s = expandBinaryCommand(s, listOf("frac", "dfrac", "tfrac", "cfrac")) { num, den ->
            val n = format(num).trim()
            val d = format(den).trim()
            COMMON_FRACTIONS[n to d] ?: run {
                val nOut = if (n.any { it.isWhitespace() || it in "+-" }) "($n)" else n
                val dOut = if (d.any { it.isWhitespace() || it in "+-" }) "($d)" else d
                "$nOut/$dOut"
            }
        }
        s = expandBinaryCommand(s, listOf("binom", "dbinom", "tbinom")) { n, k ->
            "(${format(n).trim()} choose ${format(k).trim()})"
        }
        s = expandSqrt(s)
        s = expandUnaryCommand(s, listOf("mathbb")) { body ->
            body.map { BLACKBOARD[it] ?: it.toString() }.joinToString("")
        }
        s = expandUnaryCommand(s, listOf("text", "textrm", "mathrm", "operatorname", "mathbf", "textbf", "mathit", "mathtt", "texttt", "mathsf", "mathcal", "bm")) { body ->
            body
        }
        s = expandAccent(s, listOf("hat", "widehat"), "\u0302")
        s = expandAccent(s, listOf("bar", "overline"), "\u0304")
        s = expandAccent(s, listOf("vec", "overrightarrow"), "\u20D7")
        s = expandAccent(s, listOf("tilde", "widetilde"), "\u0303")
        s = expandAccent(s, listOf("dot"), "\u0307")
        s = expandAccent(s, listOf("ddot"), "\u0308")
        s = expandAccent(s, listOf("underline"), "\u0332")

        // Replace named LaTeX commands (\alpha, \sum, etc.)
        s = Regex("""\\([A-Za-z]+)""").replace(s) { m ->
            val name = m.groupValues[1]
            COMMANDS[name] ?: name
        }
        // Spacing backslash shortcuts (\, \; \: \! \ )
        s = s.replace("\\,", " ").replace("\\;", " ").replace("\\:", " ").replace("\\!", "").replace("\\ ", " ")
        s = s.replace("\\{", "{").replace("\\}", "}").replace("\\%", "%")

        // Superscripts and subscripts: ^{...}, ^x, _{...}, _x
        s = convertScripts(s, '^', SUPERSCRIPTS)
        s = convertScripts(s, '_', SUBSCRIPTS)

        // Remove remaining grouping braces around simple expressions
        s = s.replace("{", "").replace("}", "")
        return s.replace(Regex("""[ \t]{2,}"""), " ").trim()
    }

    private fun formatEnvironments(input: String): String {
        val envRegex = Regex("""\\begin\{(pmatrix|bmatrix|Bmatrix|vmatrix|Vmatrix|matrix|cases|aligned|align\*?|equation\*?|gathered)\}([\s\S]*?)\\end\{\1\}""")
        return envRegex.replace(input) { m ->
            val kind = m.groupValues[1]
            val body = m.groupValues[2].trim()
            val (open, close) = when (kind) {
                "pmatrix" -> "(" to ")"
                "bmatrix" -> "[" to "]"
                "Bmatrix" -> "{" to "}"
                "vmatrix" -> "|" to "|"
                "Vmatrix" -> "‖" to "‖"
                "cases" -> "{" to ""
                else -> "" to ""
            }
            val rows = body.split("\\\\").map { row ->
                row.split("&").joinToString(if (kind.startsWith("align")) " " else ", ") { it.trim() }
            }
            val joined = if (kind in setOf("aligned", "align", "align*", "gathered", "cases")) {
                rows.joinToString("\n")
            } else {
                rows.joinToString("; ")
            }
            "$open$joined$close"
        }
    }

    private fun expandBinaryCommand(
        input: String,
        names: List<String>,
        transform: (String, String) -> String,
    ): String {
        var result = input
        for (name in names) {
            val token = "\\$name"
            var safety = 0
            var searchFrom = 0
            while (safety++ < 32 && searchFrom < result.length) {
                val idx = result.indexOf(token, searchFrom)
                if (idx < 0) break
                val afterCmd = idx + token.length
                if (afterCmd < result.length && result[afterCmd].isLetter()) {
                    searchFrom = afterCmd
                    continue
                }
                val first = readGroup(result, afterCmd) ?: run {
                    searchFrom = afterCmd
                    continue
                }
                val second = readGroup(result, first.endExclusive) ?: run {
                    searchFrom = first.endExclusive
                    continue
                }
                val replacement = transform(first.content, second.content)
                result = result.substring(0, idx) + replacement + result.substring(second.endExclusive)
                searchFrom = idx + replacement.length
            }
        }
        return result
    }

    private fun expandUnaryCommand(
        input: String,
        names: List<String>,
        transform: (String) -> String,
    ): String {
        var result = input
        for (name in names) {
            val token = "\\$name"
            var safety = 0
            var searchFrom = 0
            while (safety++ < 32 && searchFrom < result.length) {
                val idx = result.indexOf(token, searchFrom)
                if (idx < 0) break
                val afterCmd = idx + token.length
                if (afterCmd < result.length && result[afterCmd].isLetter()) {
                    searchFrom = afterCmd
                    continue
                }
                val group = readGroup(result, afterCmd) ?: run {
                    searchFrom = afterCmd
                    continue
                }
                val replacement = transform(group.content)
                result = result.substring(0, idx) + replacement + result.substring(group.endExclusive)
                searchFrom = idx + replacement.length
            }
        }
        return result
    }

    private fun expandAccent(input: String, names: List<String>, combining: String): String =
        expandUnaryCommand(input, names) { body ->
            val inner = format(body).trim()
            if (inner.isEmpty()) "" else "$inner$combining"
        }

    private fun expandSqrt(input: String): String {
        var result = input
        val token = "\\sqrt"
        var safety = 0
        while (safety++ < 32) {
            val idx = result.indexOf(token)
            if (idx < 0) break
            var cursor = idx + token.length
            while (cursor < result.length && result[cursor].isWhitespace()) cursor++
            var rootPrefix = ""
            if (cursor < result.length && result[cursor] == '[') {
                val close = result.indexOf(']', cursor + 1)
                if (close > cursor) {
                    val idxText = result.substring(cursor + 1, close).trim()
                    rootPrefix = mapScript(idxText, SUPERSCRIPTS) ?: idxText
                    cursor = close + 1
                }
            }
            val radicand = readGroup(result, cursor) ?: break
            val inner = format(radicand.content).trim()
            val formatted = if (inner.length == 1) "${rootPrefix}√$inner" else "${rootPrefix}√($inner)"
            result = result.substring(0, idx) + formatted + result.substring(radicand.endExclusive)
        }
        return result
    }

    private fun convertScripts(input: String, marker: Char, table: Map<Char, Char>): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == marker && i + 1 < input.length) {
                val group = readGroup(input, i + 1)
                if (group != null) {
                    val mapped = mapScript(group.content.trim(), table)
                    if (mapped != null) {
                        sb.append(mapped)
                    } else {
                        sb.append(marker).append('(').append(group.content.trim()).append(')')
                    }
                    i = group.endExclusive
                    continue
                }
            }
            sb.append(input[i])
            i++
        }
        return sb.toString()
    }

    private fun mapScript(raw: String, table: Map<Char, Char>): String? {
        if (raw.isEmpty()) return ""
        val out = StringBuilder(raw.length)
        for (ch in raw) {
            if (ch == ' ') continue
            val mapped = table[ch] ?: return null
            out.append(mapped)
        }
        return out.toString()
    }

    private data class GroupSpan(val content: String, val endExclusive: Int)

    private fun readGroup(text: String, start: Int): GroupSpan? {
        var i = start
        while (i < text.length && text[i].isWhitespace()) i++
        if (i >= text.length) return null
        if (text[i] != '{') {
            return GroupSpan(text[i].toString(), i + 1)
        }
        var depth = 1
        val begin = i + 1
        i = begin
        while (i < text.length && depth > 0) {
            when (text[i]) {
                '{' -> depth++
                '}' -> depth--
            }
            if (depth > 0) i++
        }
        if (depth != 0) return null
        return GroupSpan(text.substring(begin, i), i + 1)
    }
}
