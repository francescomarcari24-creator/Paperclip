package com.project.paperclip.util

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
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
            """|`([^`\n]+)`""" +
            // An empty pair the toolbar just inserted, waiting for text: hidden, not shown as "****"
            """|(\*\*\*\*|~~~~|(?<!\*)\*\*(?!\*))"""
    )

    private val BOLD = SpanStyle(fontWeight = FontWeight.Bold)
    private val ITALIC = SpanStyle(fontStyle = FontStyle.Italic)
    private val STRIKE = SpanStyle(textDecoration = TextDecoration.LineThrough)
    private val CODE = SpanStyle(fontFamily = FontFamily.Monospace)
    private val HEADING_1 = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.3.em)
    private val HEADING_2 = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.12.em)
    private val INLINE_STYLES = listOf(BOLD, STRIKE, ITALIC, ITALIC, CODE)

    /** [text] with its formatting applied, the markers removed. */
    fun render(text: String): AnnotatedString = Renderer(text).run().first

    /**
     * Shows the text being edited already formatted, without its markers: the field still holds
     * (and saves) the markers, only their display is hidden. The cursor moves over the visible
     * text; typing inside a formatted run stays inside its markers.
     */
    val editorTransformation = VisualTransformation { text ->
        val (rendered, mapping) = Renderer(text.text).run()
        TransformedText(rendered, mapping)
    }

    /** [text] without the markers: for places that can't show formatting (widget, notifications). */
    fun strip(text: String): String = text.lines().joinToString("\n") { line ->
        val kind = lineKind(line)
        val plain = stripInline(line.substring(kind?.prefixLength ?: 0))
        if (kind?.kind == LineKind.BULLET) "• $plain" else plain
    }

    /** [text] as HTML, for pages shared outside the app; everything else is escaped. */
    fun toHtml(text: String): String = buildString {
        var listOpen = false
        val paragraph = mutableListOf<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) append("<p>").append(paragraph.joinToString("<br>")).append("</p>\n")
            paragraph.clear()
        }
        for (line in text.lines()) {
            val kind = lineKind(line)
            val body = inlineHtml(line.substring(kind?.prefixLength ?: 0))
            if (kind?.kind != LineKind.BULLET && listOpen) {
                append("</ul>\n")
                listOpen = false
            }
            when (kind?.kind) {
                LineKind.HEADING_1 -> { flushParagraph(); append("<h3>").append(body).append("</h3>\n") }
                LineKind.HEADING_2 -> { flushParagraph(); append("<h4>").append(body).append("</h4>\n") }
                LineKind.QUOTE -> { flushParagraph(); append("<blockquote>").append(body).append("</blockquote>\n") }
                LineKind.BULLET -> {
                    flushParagraph()
                    if (!listOpen) append("<ul>\n")
                    listOpen = true
                    append("<li>").append(body).append("</li>\n")
                }
                null -> if (line.isBlank()) flushParagraph() else paragraph += body
            }
        }
        flushParagraph()
        if (listOpen) append("</ul>\n")
    }

    private fun inlineHtml(text: String): String {
        val out = StringBuilder()
        var last = 0
        for (match in INLINE.findAll(text)) {
            out.append(htmlEscape(text.substring(last, match.range.first)))
            val groups = match.groupValues
            when {
                groups[6].isNotEmpty() -> Unit
                groups[5].isNotEmpty() -> out.append("<code>").append(htmlEscape(groups[5])).append("</code>")
                groups[1].isNotEmpty() -> out.append("<strong>").append(inlineHtml(groups[1])).append("</strong>")
                groups[2].isNotEmpty() -> out.append("<s>").append(inlineHtml(groups[2])).append("</s>")
                else -> out.append("<em>").append(inlineHtml(groups[3].ifEmpty { groups[4] })).append("</em>")
            }
            last = match.range.last + 1
        }
        out.append(htmlEscape(text.substring(last)))
        return out.toString()
    }

    fun htmlEscape(text: String): String = text
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    private fun stripInline(text: String): String = INLINE.replace(text) { match ->
        val groups = match.groupValues
        when {
            groups[6].isNotEmpty() -> ""
            groups[5].isNotEmpty() -> groups[5]
            else -> stripInline(groups.drop(1).first { it.isNotEmpty() })
        }
    }

    /**
     * Builds the formatted text and, for the editor, where each position of the original lands
     * in it (markers have no visible position of their own).
     */
    private class Renderer(private val source: String) {
        private val out = AnnotatedString.Builder()
        private val originalToShown = IntArray(source.length + 1)
        private val shownToOriginal = ArrayList<Int>(source.length + 1)

        fun run(): Pair<AnnotatedString, OffsetMapping> {
            var lineStart = 0
            while (lineStart <= source.length) {
                val lineEnd = source.indexOf('\n', lineStart).let { if (it < 0) source.length else it }
                renderLine(lineStart, lineEnd)
                if (lineEnd < source.length) show(lineEnd, '\n')
                lineStart = lineEnd + 1
            }
            originalToShown[source.length] = out.length
            shownToOriginal += source.length
            val shownLength = out.length
            val mapping = object : OffsetMapping {
                override fun originalToTransformed(offset: Int): Int =
                    originalToShown[offset.coerceIn(0, source.length)]

                override fun transformedToOriginal(offset: Int): Int =
                    shownToOriginal[offset.coerceIn(0, shownLength)]
            }
            return out.toAnnotatedString() to mapping
        }

        private fun renderLine(start: Int, end: Int) {
            val line = lineKind(source.substring(start, end))
            val bodyStart = start + (line?.prefixLength ?: 0)
            val lineStyle = when (line?.kind) {
                LineKind.HEADING_1 -> HEADING_1
                LineKind.HEADING_2 -> HEADING_2
                LineKind.QUOTE -> ITALIC
                else -> null
            }
            if (lineStyle != null) out.pushStyle(lineStyle)
            when (line?.kind) {
                // The bullet and the quote bar take the place of their two marker characters
                LineKind.BULLET -> { show(start, '•'); show(start + 1, ' ') }
                LineKind.QUOTE -> { show(start, '▏'); show(start + 1, ' ') }
                // Heading markers are hidden: the size tells it's a heading
                else -> for (i in start until bodyStart) hide(i)
            }
            renderInline(bodyStart, end)
            if (lineStyle != null) out.pop()
        }

        private fun renderInline(start: Int, end: Int) {
            var position = start
            for (match in INLINE.findAll(source.substring(start, end))) {
                val matchStart = start + match.range.first
                val matchEnd = start + match.range.last + 1
                for (i in position until matchStart) show(i, source[i])
                position = matchEnd
                val group = (1..6).first { match.groups[it] != null }
                if (group == 6) {
                    for (i in matchStart until matchEnd) hide(i)
                    continue
                }
                val inner = match.groups[group]!!.range
                val innerStart = start + inner.first
                val innerEnd = start + inner.last + 1
                for (i in matchStart until innerStart) hide(i)
                out.pushStyle(INLINE_STYLES[group - 1])
                // Code is shown as written; the other styles can nest
                if (group == 5) for (i in innerStart until innerEnd) show(i, source[i]) else renderInline(innerStart, innerEnd)
                out.pop()
                for (i in innerEnd until matchEnd) hide(i)
            }
            for (i in position until end) show(i, source[i])
        }

        private fun show(index: Int, char: Char) {
            originalToShown[index] = out.length
            shownToOriginal += index
            out.append(char)
        }

        // A marker shares the position of the next visible character
        private fun hide(index: Int) {
            originalToShown[index] = out.length
        }
    }

    private enum class LineKind { HEADING_1, HEADING_2, BULLET, QUOTE }

    private class Line(val kind: LineKind, val prefixLength: Int)

    private fun lineKind(line: String): Line? = when {
        line.startsWith("# ") -> Line(LineKind.HEADING_1, 2)
        line.startsWith("## ") -> Line(LineKind.HEADING_2, 3)
        line.startsWith("### ") -> Line(LineKind.HEADING_2, 4)
        line.startsWith("- ") || line.startsWith("* ") -> Line(LineKind.BULLET, 2)
        line.startsWith("> ") -> Line(LineKind.QUOTE, 2)
        else -> null
    }
}
