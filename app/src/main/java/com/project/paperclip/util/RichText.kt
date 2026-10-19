package com.project.paperclip.util

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

/**
 * Formatting of notes and descriptions: a small subset of Markdown, stored as plain text so it
 * survives search, backups, P2P sync and the watch unchanged.
 *
 * Inline: **grassetto**, *corsivo* (or _corsivo_), ~~barrato~~, `codice`.
 * Lines: "# " and "## " headings, "- " or "* " bullets, "> " quotes.
 */
object RichText {

    // Bold before italic: "**" must not be read as two italic markers. Bold closes on the last two
    // stars of a run, so "**bold *italic***" ends with the italic inside the bold
    private val INLINE = Regex(
        """\*\*(?=\S)(.+?)(?<=\S)\*\*(?!\*)""" +
            """|~~(?=\S)(.+?)(?<=\S)~~""" +
            """|(?<![\w*])\*(?=[^\s*])(.+?)(?<=[^\s*])\*(?![\w*])""" +
            """|(?<!\w)_(?=\S)(.+?)(?<=\S)_(?!\w)""" +
            """|`([^`\n]+)`"""
    )

    private val BOLD = SpanStyle(fontWeight = FontWeight.Bold)
    private val ITALIC = SpanStyle(fontStyle = FontStyle.Italic)
    private val STRIKE = SpanStyle(textDecoration = TextDecoration.LineThrough)
    private val CODE = SpanStyle(fontFamily = FontFamily.Monospace)
    private val HEADING_1 = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.3.em)
    private val HEADING_2 = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.12.em)

    /** [text] with its formatting applied, the markers removed. */
    fun render(text: String): AnnotatedString = buildAnnotatedString {
        text.lines().forEachIndexed { index, line ->
            if (index > 0) append('\n')
            val (kind, body) = lineKind(line) ?: (null to line)
            when (kind) {
                LineKind.HEADING_1 -> withStyle(HEADING_1) { appendInline(body) }
                LineKind.HEADING_2 -> withStyle(HEADING_2) { appendInline(body) }
                LineKind.BULLET -> { append("•  "); appendInline(body) }
                LineKind.QUOTE -> withStyle(ITALIC) { append("▏ "); appendInline(body) }
                null -> appendInline(body)
            }
        }
    }

    /** [text] without the markers: for places that can't show formatting (widget, notifications). */
    fun strip(text: String): String = text.lines().joinToString("\n") { line ->
        val (kind, body) = lineKind(line) ?: (null to line)
        val plain = stripInline(body)
        if (kind == LineKind.BULLET) "• $plain" else plain
    }

    private fun AnnotatedString.Builder.appendInline(text: String) {
        var start = 0
        for (match in INLINE.findAll(text)) {
            append(text, start, match.range.first)
            val groups = match.groupValues
            when {
                groups[1].isNotEmpty() -> withStyle(BOLD) { appendInline(groups[1]) }
                groups[2].isNotEmpty() -> withStyle(STRIKE) { appendInline(groups[2]) }
                groups[3].isNotEmpty() -> withStyle(ITALIC) { appendInline(groups[3]) }
                groups[4].isNotEmpty() -> withStyle(ITALIC) { appendInline(groups[4]) }
                else -> withStyle(CODE) { append(groups[5]) }
            }
            start = match.range.last + 1
        }
        append(text, start, text.length)
    }

    private fun stripInline(text: String): String = INLINE.replace(text) { match ->
        val inner = match.groupValues.drop(1).first { it.isNotEmpty() }
        if (match.groupValues[5].isNotEmpty()) inner else stripInline(inner)
    }

    private enum class LineKind { HEADING_1, HEADING_2, BULLET, QUOTE }

    private fun lineKind(line: String): Pair<LineKind, String>? = when {
        line.startsWith("# ") -> LineKind.HEADING_1 to line.substring(2)
        line.startsWith("## ") -> LineKind.HEADING_2 to line.substring(3)
        line.startsWith("### ") -> LineKind.HEADING_2 to line.substring(4)
        line.startsWith("- ") || line.startsWith("* ") -> LineKind.BULLET to line.substring(2)
        line.startsWith("> ") -> LineKind.QUOTE to line.substring(2)
        else -> null
    }
}
