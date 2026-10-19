package com.project.paperclip.util

import android.content.Context
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.safety.Safelist

/**
 * Reader mode for the in-app browser: Mozilla's Readability (assets/readability) extracts the
 * article from the loaded page, which is then shown as a plain, script-free HTML document.
 */
object ReaderMode {

    data class Article(
        val title: String,
        val byline: String?,
        val siteName: String?,
        /** Cleaned article HTML from Readability. */
        val content: String
    )

    /** Colors of the reader page, as CSS values (e.g. "#1C1B1F"). */
    data class Colors(val background: String, val text: String, val secondaryText: String, val link: String)

    enum class Font(val label: String, val css: String) {
        SERIF("Con grazie", "Georgia, 'Noto Serif', serif"),
        SANS("Senza grazie", "'Roboto', 'Noto Sans', sans-serif"),
        MONO("Monospaziato", "'Roboto Mono', 'Noto Sans Mono', monospace")
    }

    /** Look of the reader page; it lives in CSS variables, so [styleScript] can change it in place. */
    data class Style(val colors: Colors, val font: Font = Font.SERIF, val lineHeight: Float = 1.65f)

    /**
     * Script that applies [style] to a page built by [buildHtml] without reloading it, keeping
     * the scroll position and the highlights. Only where the page has JavaScript on.
     */
    fun styleScript(style: Style): String {
        val values = styleVariables(style).entries.joinToString(",") { (name, value) ->
            "${JSONObject.quote(name)}:${JSONObject.quote(value)}"
        }
        return "(function(v){var s=document.documentElement.style;for(var k in v)s.setProperty(k,v[k]);})({$values});"
    }

    private fun styleVariables(style: Style): Map<String, String> = mapOf(
        "--pc-bg" to style.colors.background,
        "--pc-fg" to style.colors.text,
        "--pc-fg2" to style.colors.secondaryText,
        "--pc-link" to style.colors.link,
        "--pc-font" to style.font.css,
        "--pc-lh" to String.format(java.util.Locale.ROOT, "%.2f", style.lineHeight)
    )

    @Volatile
    private var readabilitySource: String? = null

    private fun readability(context: Context): String =
        readabilitySource ?: context.assets.open("readability/Readability.js").bufferedReader()
            .use { it.readText() }.also { readabilitySource = it }

    /**
     * Script for WebView.evaluateJavascript: runs Readability on a copy of the page and returns
     * the article as a JSON string, or null when the page doesn't look like an article.
     */
    fun extractionScript(context: Context): String = readability(context) + """
        ;(function() {
            try {
                var article = new Readability(document.cloneNode(true)).parse();
                if (!article || !article.content || article.textContent.trim().length < $MIN_TEXT_LENGTH) return null;
                return JSON.stringify({
                    title: article.title || document.title || "",
                    byline: article.byline,
                    siteName: article.siteName,
                    content: article.content
                });
            } catch (e) {
                return null;
            }
        })();
    """.trimIndent()

    /** Parses the evaluateJavascript result: the JSON string above, itself JSON-encoded. */
    fun parseResult(result: String?): Article? = runCatching {
        val json = JSONTokener(result ?: return null).nextValue() as? String ?: return null
        val obj = JSONObject(json)
        Article(
            title = obj.optString("title"),
            byline = obj.optString("byline").takeIf { it.isNotBlank() && it != "null" },
            siteName = obj.optString("siteName").takeIf { it.isNotBlank() && it != "null" },
            content = obj.getString("content")
        )
    }.getOrNull()

    /** The article as stored for offline reading (ItemContent.articleJson). */
    fun toJson(article: Article): String = JSONObject()
        .put("title", article.title)
        .put("byline", article.byline)
        .put("siteName", article.siteName)
        .put("content", article.content)
        .toString()

    fun fromJson(json: String?): Article? = runCatching {
        val obj = JSONObject(json ?: return null)
        Article(
            title = obj.optString("title"),
            byline = obj.optString("byline").takeIf { obj.has("byline") && it.isNotBlank() },
            siteName = obj.optString("siteName").takeIf { obj.has("siteName") && it.isNotBlank() },
            content = obj.getString("content")
        )
    }.getOrNull()

    /**
     * The article with nothing that could run: only plain content markup is kept. Needed where
     * the reader page has JavaScript on (the offline reader, for its highlights). [baseUrl]
     * keeps relative links and images working. No pretty printing: highlights are anchored on
     * text offsets, the same article must always give the same text.
     */
    fun scriptFree(article: Article, baseUrl: String): Article = article.copy(
        content = Jsoup.clean(
            article.content,
            baseUrl,
            Safelist.relaxed().addTags("figure", "figcaption", "hr").preserveRelativeLinks(true),
            org.jsoup.nodes.Document.OutputSettings().prettyPrint(false)
        )
    )

    /** Text of the article without markup, for the search. */
    fun plainText(article: Article): String = article.title + "\n" + Jsoup.parse(article.content).text()

    /** Complete HTML page of the article, in [style] and with readable line lengths. */
    fun buildHtml(article: Article, style: Style): String {
        val meta = listOfNotNull(article.siteName, article.byline).joinToString(" · ")
        val variables = styleVariables(style).entries.joinToString(" ") { (name, value) -> "$name: $value;" }
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
                :root { $variables }
                html { background: var(--pc-bg); }
                body {
                    margin: 0 auto; padding: 24px 20px 64px; max-width: 680px;
                    background: var(--pc-bg); color: var(--pc-fg);
                    font-family: var(--pc-font); font-size: 19px; line-height: var(--pc-lh);
                    word-wrap: break-word;
                }
                h1 { font-family: sans-serif; font-size: 1.6em; line-height: 1.25; margin: 0 0 8px; }
                h2, h3, h4 { font-family: sans-serif; line-height: 1.3; }
                .meta { font-family: sans-serif; font-size: 0.8em; color: var(--pc-fg2); margin-bottom: 24px; }
                a { color: var(--pc-link); }
                img, video, iframe, figure, table { max-width: 100%; height: auto; }
                figure { margin: 16px 0; }
                figcaption { font-family: sans-serif; font-size: 0.8em; color: var(--pc-fg2); }
                pre, code { white-space: pre-wrap; font-size: 0.85em; }
                blockquote { margin: 16px 0; padding-left: 16px; border-left: 3px solid var(--pc-fg2); color: var(--pc-fg2); }
                .pc-speaking { background: color-mix(in srgb, var(--pc-link) 18%, transparent); border-radius: 4px; }
                mark.pc-hl { color: #1B1B1B; border-radius: 2px; padding: 1px 0; }
                mark.pc-note { border-bottom: 2px dashed #1B1B1B; }
            </style>
            </head>
            <body>
            <h1>${htmlEscape(article.title)}</h1>
            ${if (meta.isNotEmpty()) "<div class=\"meta\">${htmlEscape(meta)}</div>" else ""}
            <div id="pc-article">
            ${article.content}
            </div>
            </body>
            </html>
        """.trimIndent()
    }

    /** Title and byline come from the page: escape them so they show as text, never as markup. */
    private fun htmlEscape(text: String): String = buildString(text.length) {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    /** Below this many characters of text the page is probably not an article (home page, app). */
    private const val MIN_TEXT_LENGTH = 300
}
