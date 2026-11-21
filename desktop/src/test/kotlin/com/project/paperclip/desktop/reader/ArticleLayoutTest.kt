package com.project.paperclip.desktop.reader

import androidx.compose.ui.graphics.Color
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.BackupImport
import com.project.paperclip.desktop.DesktopStorage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Highlights are anchored on offsets in the article's text: the PC must compute the same text
 * the phone's reader does (`textContent` of #pc-article in its WebView), or highlights made on
 * one side would land elsewhere on the other.
 */
class ArticleLayoutTest {

    private fun layout(content: String) =
        ArticleLayout.of(Article("Titolo", null, null, content), "https://example.com/a", Color.Blue, Color.Gray)

    @Test
    fun fullTextIsTheTextContentOfTheWrappedArticle() {
        // The template's lines around the content: a newline on each side
        assertEquals("\nUno duetre\n", layout("<p>Uno <b>due</b></p><p>tre</p>").fullText)
    }

    @Test
    fun keepsTheIndentTheTemplateLeavesWhenTheContentHasLines() {
        // ReaderMode.buildHtml's trimIndent() runs after interpolation: a content line with no
        // indent leaves the template's 12 spaces around it, in the phone's text too
        assertEquals("\n            Uno\ntre\n            ", layout("<p>Uno</p>\n<p>tre</p>").fullText)
    }

    @Test
    fun selectionBecomesAHighlightTheLayoutFindsAgain() {
        val l = layout("<h2>Capitolo</h2><p>Il gatto dorme sul divano.</p><ul><li>uno</li><li>due</li></ul>")
        val block = l.blocks.first() as ArticleLayout.Block.Text
        val shown = block.text.text
        val start = shown.indexOf("gatto")
        val range = block.sourceRange(start, start + "gatto dorme".length)!!
        val highlight = l.newHighlight(range)!!
        assertEquals("gatto dorme", highlight.text)
        assertEquals("gatto dorme", l.fullText.substring(highlight.start, highlight.start + highlight.text.length))
        assertEquals(highlight.start until highlight.start + highlight.text.length, l.locate(highlight))
        // Moved text: found again by its context
        val moved = highlight.copy(start = 0)
        assertEquals(highlight.start until highlight.start + highlight.text.length, l.locate(moved))
    }

    @Test
    fun scriptsAndStylesAreDropped() {
        val l = layout("<p>Testo<script>alert(1)</script><style>p{}</style></p>")
        assertTrue("script" !in l.fullText && "alert" !in l.fullText)
    }

    /** On a real phone backup: every highlight made on the phone is at its saved offset here. */
    @Test(timeout = 300_000)
    fun phoneHighlightsAreAtTheirOffsets() = runBlocking {
        val path = System.getenv("PAPERCLIP_TEST_BACKUP")
        assumeTrue("PAPERCLIP_TEST_BACKUP not set", !path.isNullOrBlank())
        System.setProperty("paperclip.dataDir", Files.createTempDirectory("paperclip-reader").toString())
        val password = System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD")?.takeIf { it.isNotEmpty() }
        BackupImport.import(File(path!!), password?.toCharArray())
        val db = DesktopStorage.database
        var checked = 0
        db.archiveDao().getAllItems().filter { it.itemType == ItemType.LINK }.forEach { item ->
            val article = Article.fromJson(db.itemContentDao().get(item.id)?.articleJson) ?: return@forEach
            val l = ArticleLayout.of(article, item.contentUrl ?: "about:blank", Color.Blue, Color.Gray)
            ArticleHighlight.fromJson(item.highlightsJson).forEach { h ->
                val at = l.locate(h)
                assertNotNull("\"${h.text}\" not found in ${item.title}", at)
                assertEquals("offset of \"${h.text}\" in ${item.title}", h.start, at!!.first)
                checked++
            }
        }
        println("Phone highlights checked: $checked")
    }

    /**
     * Writes each offline copy of the backup as the phone's reader page, with the text this
     * layout computes, into PAPERCLIP_READER_DUMP: a headless Chromium (like the phone's
     * WebView) then checks that its textContent is the same.
     */
    @Test(timeout = 300_000)
    fun dumpsReaderPagesForChromium() = runBlocking {
        val path = System.getenv("PAPERCLIP_TEST_BACKUP")
        val dump = System.getenv("PAPERCLIP_READER_DUMP")?.takeIf { it.isNotBlank() }?.let(::File)
        assumeTrue("PAPERCLIP_TEST_BACKUP / PAPERCLIP_READER_DUMP not set", !path.isNullOrBlank() && dump != null)
        dump!!.mkdirs()
        System.setProperty("paperclip.dataDir", Files.createTempDirectory("paperclip-reader").toString())
        BackupImport.import(File(path!!), System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD")?.takeIf { it.isNotEmpty() }?.toCharArray())
        val db = DesktopStorage.database
        var n = 0
        db.archiveDao().getAllItems().filter { it.itemType == ItemType.LINK }.forEach { item ->
            val article = Article.fromJson(db.itemContentDao().get(item.id)?.articleJson) ?: return@forEach
            val base = item.contentUrl ?: "about:blank"
            val l = ArticleLayout.of(article, base, Color.Blue, Color.Gray)
            val clean = org.jsoup.Jsoup.clean(article.content, base,
                org.jsoup.safety.Safelist.relaxed().addTags("figure", "figcaption", "hr").preserveRelativeLinks(true),
                org.jsoup.nodes.Document.OutputSettings().prettyPrint(false))
            // The phone's page (ReaderMode.buildHtml: lines indented by 12 spaces, then trimIndent),
            // plus a script that prints the article's textContent as JSON
            val lines = listOf("<!DOCTYPE html>", "<html>", "<head>", "<meta charset=\"utf-8\">", "</head>", "<body>", "<h1>x</h1>",
                "<div id=\"pc-article\">", clean, "</div>", "</body>", "</html>")
            val page = ("\n" + lines.joinToString("\n") { "            $it" } + "\n        ").trimIndent()
                .replace("</body>", "<pre id=\"pc-out\"></pre><script>document.getElementById('pc-out').textContent=JSON.stringify(document.getElementById('pc-article').textContent)</script></body>")
            File(dump, "page_$n.html").writeText(page)
            File(dump, "expected_$n.json").writeText(com.google.gson.Gson().toJson(l.fullText))
            n++
        }
        println("Reader pages written: $n")
    }
}
