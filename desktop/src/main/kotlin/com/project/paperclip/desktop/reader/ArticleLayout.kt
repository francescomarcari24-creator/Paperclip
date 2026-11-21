package com.project.paperclip.desktop.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import com.google.gson.JsonParser
import com.project.paperclip.data.model.ArticleHighlight
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.safety.Safelist

/** An offline copy as the phone stores it (`ReaderMode.Article` in ItemContent.articleJson). */
data class Article(val title: String, val byline: String?, val siteName: String?, val content: String) {
    companion object {
        fun fromJson(json: String?): Article? = runCatching {
            val obj = JsonParser.parseString(json ?: return null).asJsonObject
            fun opt(name: String) = obj.get(name)?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
            Article(opt("title").orEmpty(), opt("byline"), opt("siteName"), obj.get("content").asString)
        }.getOrNull()
    }
}

/**
 * The article laid out for Compose, with every shown character mapped back to its offset in the
 * article's plain text. Highlights are anchored on those offsets, the same the phone's reader
 * computes in JavaScript (`textContent` of #pc-article, assets/reader/highlights.js), so
 * highlights made on either side land on the same words.
 */
class ArticleLayout private constructor(
    /** The plain text highlights are anchored in: all text nodes of #pc-article, in order. */
    val fullText: String,
    val blocks: List<Block>,
) {
    sealed interface Block {
        /**
         * Text shown as one selectable field. [offsets]: for each character of [text], its offset
         * in [fullText], or -1 for characters added for the layout (line breaks, bullets).
         */
        class Text(val text: AnnotatedString, val offsets: IntArray, val kind: Kind) : Block {
            /** The [fullText] range of the characters [start] until [end] shown here, or null if only layout. */
            fun sourceRange(start: Int, end: Int): IntRange? {
                val real = (start until end).filter { offsets.getOrElse(it) { -1 } >= 0 }
                if (real.isEmpty()) return null
                return offsets[real.first()]..offsets[real.last()]
            }

            /** The shown index of the [fullText] offset [source], or -1. */
            fun displayIndexOf(source: Int): Int = offsets.indexOfFirst { it >= source }
        }

        class Image(val src: String, val caption: String?) : Block
        data object Rule : Block
    }

    enum class Kind { BODY, QUOTE, CODE }

    /** Where each highlight is in [fullText] now (null: its text is gone), like `locate` in highlights.js. */
    fun locate(highlight: ArticleHighlight): IntRange? {
        val text = fullText
        val h = highlight.text
        if (h.isEmpty()) return null
        if (text.regionMatches(highlight.start, h, 0, h.length)) return highlight.start until highlight.start + h.length
        val prefix = highlight.prefix.orEmpty()
        val suffix = highlight.suffix.orEmpty()
        var best = -1
        var bestScore = -1
        var at = text.indexOf(h)
        while (at != -1) {
            val before = text.substring(maxOf(0, at - prefix.length), at)
            val after = text.substring(at + h.length, minOf(text.length, at + h.length + suffix.length))
            val score = before.commonSuffixWith(prefix).length + after.commonPrefixWith(suffix).length
            if (score > bestScore) {
                best = at
                bestScore = score
            }
            at = text.indexOf(h, at + 1)
        }
        return if (best < 0) null else best until best + h.length
    }

    /** A new highlight of [range] in [fullText], trimmed of surrounding blanks like the phone does. */
    fun newHighlight(range: IntRange): ArticleHighlight? {
        var start = range.first
        var end = range.last + 1
        while (start < end && fullText[start].isWhitespace()) start++
        while (end > start && fullText[end - 1].isWhitespace()) end--
        if (end <= start) return null
        val ctx = ArticleHighlight.CONTEXT_LENGTH
        return ArticleHighlight(
            text = fullText.substring(start, end),
            start = start,
            prefix = fullText.substring(maxOf(0, start - ctx), start),
            suffix = fullText.substring(end, minOf(fullText.length, end + ctx)),
        )
    }

    companion object {
        /**
         * Lays out [article] as the phone's offline reader shows it: cleaned with
         * `ReaderMode.scriptFree` (same Safelist, no pretty printing) and wrapped in #pc-article
         * by the same template, whose `trimIndent()` decides the whitespace around the content.
         */
        fun of(article: Article, baseUrl: String, linkColor: Color, quoteColor: Color): ArticleLayout {
            val clean = Jsoup.clean(
                article.content,
                baseUrl,
                Safelist.relaxed().addTags("figure", "figcaption", "hr").preserveRelativeLinks(true),
                Document.OutputSettings().prettyPrint(false)
            )
            // ReaderMode.buildHtml: the content between two template lines indented by 12 spaces
            val html = "            <div id=\"pc-article\">\n            $clean\n            </div>".trimIndent()
            val root = Jsoup.parse(html, baseUrl).getElementById("pc-article") ?: return ArticleLayout("", emptyList())
            return Builder(linkColor, quoteColor).run(root)
        }

        private val BLOCKS = setOf(
            "p", "div", "section", "article", "header", "footer", "main", "aside", "nav",
            "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "dl", "dt", "dd",
            "blockquote", "pre", "figure", "figcaption", "table", "thead", "tbody", "tfoot", "tr", "caption"
        )
    }

    private class Builder(private val linkColor: Color, private val quoteColor: Color) {
        private val full = StringBuilder()
        private val blocks = mutableListOf<Block>()

        private var text = StringBuilder()
        private var offsets = ArrayList<Int>()
        private var spans = ArrayList<AnnotatedString.Range<SpanStyle>>()
        private var kind = Kind.BODY
        private var pendingSpace = -1
        private var preDepth = 0
        private var quoteDepth = 0
        private val listCounters = ArrayDeque<Int>()

        fun run(root: Element): ArticleLayout {
            root.childNodes().forEach(::visit)
            flush()
            return ArticleLayout(full.toString(), blocks)
        }

        private fun flush() {
            while (text.isNotEmpty() && text.last() == '\n') {
                text.setLength(text.length - 1)
                offsets.removeAt(offsets.lastIndex)
            }
            if (text.isNotBlank()) {
                val builder = AnnotatedString.Builder(text.toString())
                spans.forEach { span -> if (span.end <= text.length && span.start < span.end) builder.addStyle(span.item, span.start, span.end) }
                blocks += Block.Text(builder.toAnnotatedString(), offsets.toIntArray(), kind)
            }
            text = StringBuilder()
            offsets = ArrayList()
            spans = ArrayList()
            pendingSpace = -1
        }

        private fun layoutChar(c: Char) {
            text.append(c)
            offsets.add(-1)
        }

        /** Ends the current line and leaves [blank] empty lines, unless at the start. */
        private fun lineBreak(blank: Int = 1) {
            pendingSpace = -1
            if (text.isEmpty()) return
            var trailing = 0
            while (trailing < text.length && text[text.length - 1 - trailing] == '\n') trailing++
            repeat((blank + 1 - trailing).coerceAtLeast(0)) { layoutChar('\n') }
        }

        private fun visit(node: Node) {
            when (node) {
                is TextNode -> visitText(node.wholeText)
                is Element -> visitElement(node)
                else -> {}
            }
        }

        private fun visitText(raw: String) {
            val base = full.length
            full.append(raw)
            raw.forEachIndexed { i, c ->
                val source = base + i
                if (preDepth > 0) {
                    text.append(c)
                    offsets.add(source)
                } else if (c.isWhitespace()) {
                    // Collapsed like HTML does: one space between words, none at line starts
                    if (text.isNotEmpty() && text.last() != '\n' && text.last() != ' ' && pendingSpace < 0) pendingSpace = source
                } else {
                    if (pendingSpace >= 0) {
                        text.append(' ')
                        offsets.add(pendingSpace)
                        pendingSpace = -1
                    }
                    text.append(c)
                    offsets.add(source)
                }
            }
        }

        private fun visitElement(element: Element) {
            val tag = element.normalName()
            when (tag) {
                "img" -> {
                    val src = element.absUrl("src").ifEmpty { element.attr("src") }
                    if (src.isNotBlank()) {
                        flush()
                        blocks += Block.Image(src, element.attr("alt").takeIf { it.isNotBlank() })
                    }
                    return
                }
                "br" -> {
                    layoutChar('\n')
                    pendingSpace = -1
                    return
                }
                "hr" -> {
                    flush()
                    blocks += Block.Rule
                    return
                }
            }
            val isBlock = tag in BLOCKS
            if (tag == "pre") {
                flush()
                kind = Kind.CODE
            } else if (tag == "blockquote" && quoteDepth == 0) {
                flush()
                kind = Kind.QUOTE
            }
            if (isBlock) lineBreak(if (tag == "li" || tag == "tr" || tag == "dd" || tag == "dt") 0 else 1)
            if (tag == "ul" || tag == "ol") listCounters.addLast(0)
            if (tag == "li") {
                val counter = listCounters.lastOrNull()
                val bullet = if (counter != null && element.parent()?.normalName() == "ol") {
                    listCounters[listCounters.lastIndex] = counter + 1
                    "${counter + 1}. "
                } else "•  "
                repeat(listCounters.size.coerceAtLeast(1) - 1) { layoutChar(' '); layoutChar(' ') }
                bullet.forEach(::layoutChar)
            }
            if (tag == "pre") preDepth++
            if (tag == "blockquote") quoteDepth++
            if (tag == "td" || tag == "th") {
                if (text.isNotEmpty() && text.last() != '\n') { layoutChar(' '); layoutChar('│'); layoutChar(' ') }
            }

            val start = text.length
            element.childNodes().forEach(::visit)
            styleFor(tag)?.let { style -> if (text.length > start) spans += AnnotatedString.Range(style, start, text.length) }

            if (tag == "pre") preDepth--
            if (tag == "blockquote") quoteDepth--
            if (tag == "ul" || tag == "ol") listCounters.removeLastOrNull()
            if (isBlock) lineBreak(if (tag == "li" || tag == "tr" || tag == "dd" || tag == "dt") 0 else 1)
            if (tag == "pre" || (tag == "blockquote" && quoteDepth == 0)) {
                flush()
                kind = Kind.BODY
            }
        }

        private fun styleFor(tag: String): SpanStyle? = when (tag) {
            "h1" -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.5.em, fontFamily = FontFamily.SansSerif)
            "h2" -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.3.em, fontFamily = FontFamily.SansSerif)
            "h3" -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.15.em, fontFamily = FontFamily.SansSerif)
            "h4", "h5", "h6", "dt", "th" -> SpanStyle(fontWeight = FontWeight.Bold)
            "b", "strong" -> SpanStyle(fontWeight = FontWeight.Bold)
            "i", "em", "cite" -> SpanStyle(fontStyle = FontStyle.Italic)
            "u", "ins" -> SpanStyle(textDecoration = TextDecoration.Underline)
            "s", "strike", "del" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            "code", "kbd", "samp", "tt", "pre" -> SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.88.em)
            "a" -> SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
            "blockquote", "figcaption" -> SpanStyle(color = quoteColor, fontStyle = FontStyle.Italic)
            "sub", "sup", "small" -> SpanStyle(fontSize = 0.8.em)
            else -> null
        }
    }
}
