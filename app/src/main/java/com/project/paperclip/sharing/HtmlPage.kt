package com.project.paperclip.sharing

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.ReaderMode
import com.project.paperclip.util.RichText
import com.project.paperclip.util.RichText.htmlEscape
import com.project.paperclip.util.TextScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Items or a folder as one self-contained web page, for people without Paperclip: photos and
 * small recordings are embedded, so the file opens anywhere, offline, in any browser.
 * Read-only: it's a copy of how things are now.
 */
class HtmlPage(context: Context) {

    private val appContext = context.applicationContext
    private val dateFormat = SimpleDateFormat("d MMMM yyyy", Locale.ITALIAN)
    /** Bytes of media still allowed in the page: past it, files are mentioned but not embedded. */
    private var budget = MAX_EMBEDDED_BYTES

    /** Writes the page into the shared cache folder; [rows] as from [ShareSelection]. */
    suspend fun write(rows: ArchiveRows, title: String): File = withContext(Dispatchers.IO) {
        budget = MAX_EMBEDDED_BYTES
        val tree = FolderTree(rows.folders)
        val tagsById = rows.tags.associateBy { it.id }
        val tagsByItem = rows.crossRefs.groupBy({ it.itemId }, { tagsById[it.tagId]?.name })
            .mapValues { (_, names) -> names.filterNotNull().sorted() }
        val contents = rows.contents.orEmpty().associateBy { it.itemId }
        val single = rows.items.size == 1 && rows.folders.isEmpty()

        val body = StringBuilder()
        if (single) {
            val item = rows.items.first()
            body.append(itemHtml(item, tagsByItem[item.id].orEmpty(), contents[item.id]?.text, contents[item.id]?.articleJson, heading = "h1"))
        } else {
            body.append("<h1>").append(htmlEscape(title)).append("</h1>\n")
            body.append("<p class=\"meta\">").append(countLabel(rows.items.size)).append("</p>\n")
            // Items grouped by folder, in the tree's order; the shared folder itself first
            val byFolder = rows.items.sortedWith(compareByDescending<ArchiveItem> { it.isPinned }.thenByDescending { it.createdAt })
                .groupBy { it.folderId }
            val sections = listOf<Long?>(null) + tree.entries.map { it.folder.id }
            sections.forEach { folderId ->
                val items = byFolder[folderId].orEmpty()
                if (items.isEmpty()) return@forEach
                val path = folderId?.let { tree.pathOf(it).drop(1) }.orEmpty()
                if (path.isNotEmpty()) body.append("<h2 class=\"folder\">").append(htmlEscape(path.joinToString(" › "))).append("</h2>\n")
                items.forEach { item ->
                    body.append("<article>\n")
                    body.append(itemHtml(item, tagsByItem[item.id].orEmpty(), contents[item.id]?.text, contents[item.id]?.articleJson, heading = "h2"))
                    body.append("</article>\n")
                }
            }
        }

        val dir = File(appContext.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, SharePackage.safeFileName(title) + ".html")
        file.writeText(page(title, body.toString()), Charsets.UTF_8)
        file
    }

    private suspend fun itemHtml(item: ArchiveItem, tags: List<String>, text: String?, articleJson: String?, heading: String): String = buildString {
        val title = item.title.ifBlank { TYPE_LABELS[item.itemType] ?: "" }
        append("<$heading>").append(htmlEscape(title)).append("</$heading>\n")
        append("<p class=\"meta\">").append(TYPE_LABELS[item.itemType]).append(" · ").append(dateFormat.format(Date(item.createdAt)))
        tags.forEach { append(" <span class=\"tag\">#").append(htmlEscape(it)).append("</span>") }
        append("</p>\n")

        val file = item.contentUrl?.let { FileStorageManager.resolveMediaFile(appContext, it) }?.takeIf { it.isFile }
        when (item.itemType) {
            ItemType.LINK -> item.contentUrl?.takeIf { it.isNotBlank() }?.let { url ->
                append("<p class=\"link\"><a href=\"").append(htmlEscape(url)).append("\">").append(htmlEscape(url)).append("</a></p>\n")
            }
            ItemType.PHOTO, ItemType.DRAWING -> file?.let { image(it) }?.let { append(it) }
            ItemType.AUDIO -> append(file?.let { embed(it, "audio", "audio/mp4") } ?: missing("Registrazione non disponibile."))
            ItemType.VIDEO -> append(file?.let { embed(it, "video", "video/mp4") } ?: missing("Video non disponibile."))
            ItemType.PDF -> append(missing("Documento PDF non incluso nella pagina."))
            ItemType.CHECKLIST -> {
                append("<ul class=\"checklist\">\n")
                Converters().toChecklistItems(item.checklistJson).forEach {
                    append("<li class=\"").append(if (it.isChecked) "done" else "todo").append("\">")
                        .append(if (it.isChecked) "☑ " else "☐ ").append(htmlEscape(it.text)).append("</li>\n")
                }
                append("</ul>\n")
            }
            ItemType.NOTE -> Unit
        }
        item.description?.takeIf { it.isNotBlank() }?.let { append("<div class=\"text\">").append(RichText.toHtml(it)).append("</div>\n") }

        if (item.itemType == ItemType.AUDIO && !text.isNullOrBlank()) {
            append("<details><summary>Trascrizione</summary><p>").append(htmlEscape(text)).append("</p></details>\n")
        }
        val highlights = when (item.itemType) {
            ItemType.LINK -> ArticleHighlight.sorted(ArticleHighlight.fromJson(item.highlightsJson)).map { it.text to it.note }
            ItemType.PDF -> PdfHighlight.fromJson(item.highlightsJson).filter { !it.text.isNullOrBlank() }
                .sortedWith(compareBy({ it.page }, { it.top })).map { it.text!! to "Pagina ${it.page + 1}" }
            else -> emptyList()
        }
        if (highlights.isNotEmpty()) {
            append("<h3>Evidenziazioni</h3>\n")
            highlights.forEach { (passage, note) ->
                append("<blockquote class=\"highlight\">").append(htmlEscape(passage))
                note?.takeIf { it.isNotBlank() }?.let { append("<span class=\"note\">").append(htmlEscape(it)).append("</span>") }
                append("</blockquote>\n")
            }
        }
        // The saved copy of the article: still readable when the page is gone
        if (item.itemType == ItemType.LINK) {
            ReaderMode.fromJson(articleJson)?.let { article ->
                val clean = ReaderMode.scriptFree(article, item.contentUrl ?: "about:blank")
                append("<details class=\"article\"><summary>Articolo salvato</summary>\n").append(clean.content).append("\n</details>\n")
            }
        }
    }

    private suspend fun image(file: File): String? {
        val bitmap = TextScanner.loadBitmap(appContext, Uri.fromFile(file), IMAGE_SIDE) ?: return null
        val bytes = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
        bitmap.recycle()
        if (bytes.size > budget) return missing("Immagine non inclusa: la pagina sarebbe troppo pesante.")
        budget -= bytes.size
        return "<img src=\"data:image/jpeg;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}\" alt=\"\">\n"
    }

    private fun embed(file: File, tag: String, mime: String): String {
        if (file.length() > minOf(MAX_FILE_BYTES, budget)) return missing(if (tag == "audio") "Registrazione non inclusa: troppo grande per la pagina." else "Video non incluso: troppo grande per la pagina.")
        budget -= file.length()
        val data = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        return "<$tag controls preload=\"metadata\" src=\"data:$mime;base64,$data\"></$tag>\n"
    }

    private fun missing(sentence: String): String = "<p class=\"missing\">$sentence</p>\n"

    private fun countLabel(count: Int) = if (count == 1) "1 elemento" else "$count elementi"

    private fun page(title: String, body: String) = """
        <!DOCTYPE html>
        <html lang="it">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>${htmlEscape(title)}</title>
        <style>
            :root { --bg: #FBFAF8; --fg: #1D1B19; --fg2: #6B6560; --line: #E4DFD9; --accent: #3A5BA9; --mark: #FFF1A8; }
            @media (prefers-color-scheme: dark) {
                :root { --bg: #141312; --fg: #ECE7E2; --fg2: #A29B94; --line: #2E2B28; --accent: #9DB5F0; --mark: #5A4F12; }
            }
            html { background: var(--bg); }
            body { margin: 0 auto; max-width: 720px; padding: 32px 20px 64px; color: var(--fg);
                   font: 17px/1.6 system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif; word-wrap: break-word; }
            h1 { font-size: 1.8em; line-height: 1.2; margin: 0 0 4px; }
            h2 { font-size: 1.3em; line-height: 1.3; margin: 0 0 4px; }
            h2.folder { margin: 40px 0 8px; color: var(--fg2); font-size: 1em; text-transform: uppercase; letter-spacing: .06em; }
            h3 { font-size: 1em; margin: 20px 0 8px; }
            article { border-top: 1px solid var(--line); padding: 24px 0; }
            .meta { color: var(--fg2); font-size: .85em; margin: 0 0 16px; }
            .tag { color: var(--accent); }
            a { color: var(--accent); }
            .link a { word-break: break-all; }
            img, video { display: block; max-width: 100%; height: auto; border-radius: 12px; margin: 12px 0; }
            audio { width: 100%; margin: 12px 0; }
            blockquote { margin: 12px 0; padding: 4px 0 4px 16px; border-left: 3px solid var(--line); color: var(--fg2); }
            blockquote.highlight { border-left-color: var(--accent); color: var(--fg); background: linear-gradient(var(--mark), var(--mark)) no-repeat left / 3px 100%; }
            .note { display: block; margin-top: 6px; font-size: .9em; color: var(--fg2); }
            .checklist { list-style: none; padding: 0; }
            .checklist .done { color: var(--fg2); text-decoration: line-through; }
            .missing { color: var(--fg2); font-style: italic; }
            details { margin: 12px 0; }
            summary { cursor: pointer; color: var(--accent); }
            details.article { border: 1px solid var(--line); border-radius: 12px; padding: 12px 16px; }
            pre, code { white-space: pre-wrap; font-size: .9em; }
            footer { margin-top: 48px; color: var(--fg2); font-size: .8em; }
        </style>
        </head>
        <body>
        $body
        <footer>Condiviso da Paperclip · ${dateFormat.format(Date())}</footer>
        </body>
        </html>
    """.trimIndent()

    private companion object {
        const val IMAGE_SIDE = 1600
        const val JPEG_QUALITY = 82
        /** A single recording or video above this is left out. */
        const val MAX_FILE_BYTES = 15L * 1024 * 1024
        /** All media together: past this the page gets slow to open on a phone. */
        const val MAX_EMBEDDED_BYTES = 40L * 1024 * 1024

        val TYPE_LABELS = mapOf(
            ItemType.LINK to "Link",
            ItemType.NOTE to "Nota",
            ItemType.CHECKLIST to "Lista",
            ItemType.PHOTO to "Foto",
            ItemType.VIDEO to "Video",
            ItemType.AUDIO to "Audio",
            ItemType.DRAWING to "Disegno",
            ItemType.PDF to "PDF"
        )
    }
}
