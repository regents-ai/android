package com.regentslabs.mobile.core.markdown

/**
 * Pure Kotlin block & inline markdown parser powering Regents' AnswerTextView.
 * Supports headings, paragraphs, fenced code blocks (with language tag), bullet & numbered lists,
 * blockquotes, pipe tables, horizontal rules, display LaTeX (`$$...$$`), and inline spans
 * (`**bold**`, `*italic*`, `` `code` ``, `[label](url)`, `$math$`).
 */
sealed interface MarkdownBlock {
    data class Heading(val level: Int, val spans: List<InlineSpan>) : MarkdownBlock
    data class Paragraph(val spans: List<InlineSpan>) : MarkdownBlock
    data class CodeBlock(val language: String?, val code: String) : MarkdownBlock
    data class BulletList(val items: List<List<InlineSpan>>) : MarkdownBlock
    data class OrderedList(val items: List<Pair<Int, List<InlineSpan>>>) : MarkdownBlock
    data class BlockQuote(val spans: List<InlineSpan>) : MarkdownBlock
    data class PipeTable(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data class DisplayMath(val expression: String) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

sealed interface InlineSpan {
    data class Text(val value: String) : InlineSpan
    data class Bold(val value: String) : InlineSpan
    data class Italic(val value: String) : InlineSpan
    data class Code(val value: String) : InlineSpan
    data class Math(val expression: String) : InlineSpan
    data class Link(val label: String, val url: String) : InlineSpan
}

object RegentMarkdownParser {

    private val ORDERED_ITEM_REGEX = Regex("""^\s*(\d+)[.)]\s+(.+)$""")
    private val BULLET_ITEM_REGEX = Regex("""^\s*[-*•]\s+(.+)$""")
    private val HEADING_REGEX = Regex("""^(#{1,4})\s+(.+)$""")
    private val TABLE_DIVIDER_REGEX = Regex("""^\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?$""")
    private val HR_REGEX = Regex("""^\s*(?:---+|___+|\*\*\*+)\s*$""")

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // 1. Fenced code block ```lang
            if (trimmed.startsWith("```")) {
                val language = trimmed.removePrefix("```").trim().takeIf { it.isNotEmpty() }
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines += lines[i]
                    i++
                }
                if (i < lines.size) i++ // consume closing fence
                blocks += MarkdownBlock.CodeBlock(language = language, code = codeLines.joinToString("\n"))
                continue
            }

            // 2. Display math $$ ... $$ or \[ ... \]
            if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
                val isBracket = trimmed.startsWith("\\[")
                val openDelim = if (isBracket) "\\[" else "$$"
                val closeDelim = if (isBracket) "\\]" else "$$"
                if (trimmed.length > 4 && trimmed.endsWith(closeDelim)) {
                    blocks += MarkdownBlock.DisplayMath(trimmed.removePrefix(openDelim).removeSuffix(closeDelim).trim())
                    i++
                } else {
                    val mathLines = mutableListOf<String>()
                    val firstBody = trimmed.removePrefix(openDelim).trim()
                    if (firstBody.isNotEmpty()) mathLines += firstBody
                    i++
                    while (i < lines.size && !lines[i].trim().endsWith(closeDelim)) {
                        mathLines += lines[i]
                        i++
                    }
                    if (i < lines.size) {
                        val lastBody = lines[i].trim().removeSuffix(closeDelim).trim()
                        if (lastBody.isNotEmpty()) mathLines += lastBody
                        i++
                    }
                    blocks += MarkdownBlock.DisplayMath(mathLines.joinToString("\n").trim())
                }
                continue
            }

            // 3. Horizontal rule
            if (HR_REGEX.matches(trimmed)) {
                blocks += MarkdownBlock.HorizontalRule
                i++
                continue
            }

            // 4. Heading
            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val body = headingMatch.groupValues[2].trim()
                blocks += MarkdownBlock.Heading(level = level, spans = parseInline(body))
                i++
                continue
            }

            // 5. Pipe table (header + divider + rows)
            if (trimmed.contains('|') && i + 1 < lines.size && TABLE_DIVIDER_REGEX.matches(lines[i + 1].trim())) {
                val headers = splitTableRow(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().contains('|') && lines[i].trim().isNotEmpty()) {
                    rows += splitTableRow(lines[i].trim())
                    i++
                }
                blocks += MarkdownBlock.PipeTable(headers = headers, rows = rows)
                continue
            }

            // 6. Blockquote
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines += lines[i].trim().removePrefix(">").trim()
                    i++
                }
                blocks += MarkdownBlock.BlockQuote(parseInline(quoteLines.joinToString(" ")))
                continue
            }

            // 7. Unordered bullet list
            if (BULLET_ITEM_REGEX.matches(line)) {
                val items = mutableListOf<List<InlineSpan>>()
                while (i < lines.size) {
                    val m = BULLET_ITEM_REGEX.matchEntire(lines[i]) ?: break
                    items += parseInline(m.groupValues[1].trim())
                    i++
                }
                blocks += MarkdownBlock.BulletList(items)
                continue
            }

            // 8. Ordered list
            if (ORDERED_ITEM_REGEX.matches(line)) {
                val items = mutableListOf<Pair<Int, List<InlineSpan>>>()
                while (i < lines.size) {
                    val m = ORDERED_ITEM_REGEX.matchEntire(lines[i]) ?: break
                    val number = m.groupValues[1].toIntOrNull() ?: (items.size + 1)
                    items += number to parseInline(m.groupValues[2].trim())
                    i++
                }
                blocks += MarkdownBlock.OrderedList(items)
                continue
            }

            // 9. Paragraph (merge consecutive plain lines)
            val paraLines = mutableListOf<String>()
            while (i < lines.size) {
                val cur = lines[i]
                val curTrim = cur.trim()
                if (curTrim.isEmpty() ||
                    curTrim.startsWith("```") ||
                    curTrim.startsWith("$$") ||
                    curTrim.startsWith("\\[") ||
                    curTrim.startsWith(">") ||
                    HEADING_REGEX.matches(curTrim) ||
                    BULLET_ITEM_REGEX.matches(cur) ||
                    ORDERED_ITEM_REGEX.matches(cur) ||
                    HR_REGEX.matches(curTrim) ||
                    (curTrim.contains('|') && i + 1 < lines.size && TABLE_DIVIDER_REGEX.matches(lines[i + 1].trim()))
                ) {
                    break
                }
                paraLines += curTrim
                i++
            }
            if (paraLines.isNotEmpty()) {
                blocks += MarkdownBlock.Paragraph(parseInline(paraLines.joinToString(" ")))
            }
        }
        return blocks
    }

    private fun splitTableRow(row: String): List<String> =
        row.trim()
            .removePrefix("|")
            .removeSuffix("|")
            .split('|')
            .map { it.trim() }

    private val INLINE_TOKEN_REGEX = Regex(
        """(`[^`]+`)|(\*\*[^*]+\*\*)|(\*[^*\s][^*]*\*)|(\[[^\]]+\]\(https?://[^)\s]+\))|(\\\((?:(?!\\\))[^\n])+?\\\))|((?<!\d)\$(?!\s)[^$\n]+?(?<!\s)\$(?!\d))"""
    )
    private val PRICE_RANGE_INNER_REGEX = Regex("""^\d[\d.,]*\s*(?:[-–—]|to|or)\s*$""", RegexOption.IGNORE_CASE)

    fun parseInline(text: String): List<InlineSpan> {
        if (text.isEmpty()) return emptyList()
        val spans = mutableListOf<InlineSpan>()
        var cursor = 0
        for (match in INLINE_TOKEN_REGEX.findAll(text)) {
            if (match.range.first > cursor) {
                spans += InlineSpan.Text(text.substring(cursor, match.range.first))
            }
            val token = match.value
            spans += when {
                token.startsWith("`") && token.endsWith("`") ->
                    InlineSpan.Code(token.removeSurrounding("`"))

                token.startsWith("**") && token.endsWith("**") ->
                    InlineSpan.Bold(token.removeSurrounding("**"))

                token.startsWith("*") && token.endsWith("*") ->
                    InlineSpan.Italic(token.removeSurrounding("*"))

                token.startsWith("[") && token.endsWith(")") -> {
                    val splitIdx = token.indexOf("](")
                    if (splitIdx > 0) {
                        InlineSpan.Link(
                            label = token.substring(1, splitIdx),
                            url = token.substring(splitIdx + 2, token.length - 1),
                        )
                    } else {
                        InlineSpan.Text(token)
                    }
                }

                token.startsWith("\\(") && token.endsWith("\\)") -> {
                    val inner = token.removePrefix("\\(").removeSuffix("\\)").trim()
                    if (inner.isNotEmpty()) InlineSpan.Math(inner) else InlineSpan.Text(token)
                }

                token.startsWith("$") && token.endsWith("$") -> {
                    val inner = token.removeSurrounding("$")
                    // Do not turn prices or price ranges like "$5", "$12.50", or "$5 - $10" into math spans.
                    val looksLikePrice = inner.all { it.isDigit() || it == '.' || it == ',' } ||
                        PRICE_RANGE_INNER_REGEX.matches(inner)
                    if (looksLikePrice) {
                        InlineSpan.Text(token)
                    } else {
                        InlineSpan.Math(inner)
                    }
                }

                else -> InlineSpan.Text(token)
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            spans += InlineSpan.Text(text.substring(cursor))
        }
        return spans
    }
}
