package com.project.paperclip.desktop.export

import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.reader.Article
import com.project.paperclip.desktop.security.PrivateItems
import com.project.paperclip.desktop.ui.MediaFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The archive in other apps' formats, as "Esporta in altri formati" on the phone
 * (`export/ArchiveExporter.kt`, same files): Markdown with YAML front matter in the folder tree
 * plus the media (Obsidian), links as a browser bookmarks file, highlights as a Readwise CSV.
 * Trashed and private items are left out.
 */
class DesktopExporter(private val database: DesktopDatabase) {

    /** What was written, and how many private items were left out. */
    data class Result(val exported: Int, val privateSkipped: Int)

    private data class Snapshot(
        val items: List<ArchiveItem>,
        val tagsByItem: Map<Long, List<Tag>>,
        val tree: FolderTree,
        val privateSkipped: Int
    )

    private suspend fun snapshot(): Snapshot {
        // Private items only while revealed with Windows Hello, as on the phone
        val includePrivate = PrivateItems.unlocked.value
        val all = database.archiveDao().getAllItems().filter { it.deletedAt == null }
        val items = all.filter { includePrivate || !it.isPrivate }
        val tags = database.tagDao().getAllTags().associateBy { it.id }
        val tagsByItem = database.archiveDao().getAllCrossRefs()
            .groupBy({ it.itemId }, { tags[it.tagId] })
            .mapValues { (_, list) -> list.filterNotNull().sortedBy { it.name.lowercase() } }
        return Snapshot(items, tagsByItem, FolderTree(database.folderDao().getAllFolders()), all.size - items.size)
    }

    /**
     * A zip with one Markdown file per item, in folders like the archive's, and the media files
     * they link to under `media/`. Metadata goes in a YAML front matter.
     */
    suspend fun exportMarkdown(target: File): Result = withContext(Dispatchers.IO) {
        val data = snapshot()
        val usedPaths = mutableSetOf<String>()
        val media = mutableMapOf<String, File>()
        // Transcripts of recordings (AudioTranscriber), when made from the current file
        val transcripts = data.items.filter { it.itemType == ItemType.AUDIO }.mapNotNull { item ->
            database.itemContentDao().get(item.id)?.takeIf { it.sourceKey == item.contentUrl }?.text?.let { item.id to it }
        }.toMap()
        write(target) { out ->
            ZipOutputStream(out.buffered()).use { zip ->
                data.items.sortedBy { it.createdAt }.forEach { item ->
                    val folders = item.folderId?.let { data.tree.pathOf(it) }.orEmpty().map(::safeName)
                    val dir = (listOf(ROOT) + folders).joinToString("/")
                    val path = uniquePath(usedPaths, dir, safeName(item.title.ifBlank { defaultTitle(item) }), ".md")
                    // Links to media are relative to the note's own folder
                    val mediaPrefix = "../".repeat(folders.size) + "media/"
                    val file = mediaFile(item)?.also { media[it.name] = it }
                    val markdown = markdown(item, data.tagsByItem[item.id].orEmpty(), folders, file?.let { mediaPrefix + it.name }, transcripts[item.id])
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(markdown.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                media.values.forEach { file ->
                    zip.putNextEntry(ZipEntry("$ROOT/media/${file.name}"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        Result(data.items.size, data.privateSkipped)
    }

    /** Links as a bookmarks file (Netscape format) that every browser imports, with the folders. */
    suspend fun exportBookmarks(target: File): Result = withContext(Dispatchers.IO) {
        val data = snapshot()
        val links = data.items.filter { it.itemType == ItemType.LINK && !it.contentUrl.isNullOrBlank() }
        val byFolder = links.groupBy { it.folderId }
        val html = buildString {
            appendLine("<!DOCTYPE NETSCAPE-Bookmark-file-1>")
            appendLine("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">")
            appendLine("<TITLE>Bookmarks</TITLE>")
            appendLine("<H1>Paperclip</H1>")
            appendLine("<DL><p>")
            fun bookmark(item: ArchiveItem, indent: String) {
                val tags = data.tagsByItem[item.id].orEmpty().joinToString(",") { it.name }
                append(indent).append("<DT><A HREF=\"").append(escape(item.contentUrl!!)).append('"')
                append(" ADD_DATE=\"").append(item.createdAt / 1000).append('"')
                append(" LAST_MODIFIED=\"").append(item.updatedAt / 1000).append('"')
                if (tags.isNotEmpty()) append(" TAGS=\"").append(escape(tags)).append('"')
                append('>').append(escape(item.title.ifBlank { item.contentUrl })).appendLine("</A>")
                item.description?.takeIf { it.isNotBlank() }?.let { append(indent).append("<DD>").appendLine(escape(it)) }
            }
            // Folders depth-first; a folder is written only if it or one inside it has links
            val entries = data.tree.entries
            val open = ArrayDeque<Int>()
            entries.forEach { entry ->
                while (open.isNotEmpty() && open.last() >= entry.depth) {
                    append("    ".repeat(open.removeLast() + 1)).appendLine("</DL><p>")
                }
                val ids = data.tree.withDescendants(entry.folder.id)
                if (links.none { it.folderId in ids }) return@forEach
                val indent = "    ".repeat(entry.depth + 1)
                append(indent).append("<DT><H3 ADD_DATE=\"").append(entry.folder.createdAt / 1000).append("\">")
                    .append(escape(entry.folder.name)).appendLine("</H3>")
                append(indent).appendLine("<DL><p>")
                byFolder[entry.folder.id].orEmpty().forEach { bookmark(it, "$indent    ") }
                open.addLast(entry.depth)
            }
            while (open.isNotEmpty()) append("    ".repeat(open.removeLast() + 1)).appendLine("</DL><p>")
            // Links without a folder, or in one that no longer exists
            val known = entries.map { it.folder.id }.toSet()
            links.filter { it.folderId == null || it.folderId !in known }.forEach { bookmark(it, "    ") }
            appendLine("</DL><p>")
        }
        write(target) { it.write(html.toByteArray(Charsets.UTF_8)) }
        Result(links.size, data.privateSkipped)
    }

    /**
     * Highlights of articles and PDFs as a CSV in Readwise's import format
     * (Highlight, Title, Author, URL, Note, Location, Date).
     */
    suspend fun exportHighlightsCsv(target: File): Result = withContext(Dispatchers.IO) {
        val data = snapshot()
        val contents = database.itemContentDao()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        var count = 0
        val csv = buildString {
            appendLine("Highlight,Title,Author,URL,Note,Location,Date")
            data.items.forEach { item ->
                when (item.itemType) {
                    ItemType.LINK -> {
                        val highlights = ArticleHighlight.sorted(ArticleHighlight.fromJson(item.highlightsJson))
                        if (highlights.isEmpty()) return@forEach
                        val author = contents.get(item.id)?.articleJson
                            ?.let { Article.fromJson(it) }
                            ?.let { it.byline ?: it.siteName }
                        highlights.forEach { h ->
                            appendCsvRow(h.text, item.title, author, item.contentUrl, h.note, null, dateFormat.format(Date(h.createdAt)))
                            count++
                        }
                    }
                    ItemType.PDF -> PdfHighlight.fromJson(item.highlightsJson)
                        .filter { !it.text.isNullOrBlank() }
                        .sortedWith(compareBy({ it.page }, { it.top }))
                        .forEach { h ->
                            appendCsvRow(h.text!!, item.title, null, null, null, (h.page + 1).toString(), dateFormat.format(Date(h.createdAt)))
                            count++
                        }
                    else -> Unit
                }
            }
        }
        write(target) { it.write(csv.toByteArray(Charsets.UTF_8)) }
        Result(count, data.privateSkipped)
    }

    private fun markdown(item: ArchiveItem, tags: List<Tag>, folders: List<String>, mediaLink: String?, transcript: String?): String = buildString {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT)
        appendLine("---")
        appendLine("title: ${yaml(item.title)}")
        appendLine("type: ${TYPE_NAMES[item.itemType]}")
        appendLine("created: ${iso.format(Date(item.createdAt))}")
        appendLine("updated: ${iso.format(Date(item.updatedAt))}")
        if (tags.isNotEmpty()) appendLine("tags: [${tags.joinToString(", ") { yaml(it.name) }}]")
        if (folders.isNotEmpty()) appendLine("folder: ${yaml(folders.joinToString("/"))}")
        if (item.itemType == ItemType.LINK && !item.contentUrl.isNullOrBlank()) appendLine("url: ${yaml(item.contentUrl)}")
        if (item.isPinned) appendLine("pinned: true")
        if (item.isArchived) appendLine("archived: true")
        if (item.hasReadState) appendLine("read: ${item.readAt != null}")
        appendLine("---")
        appendLine()
        if (item.title.isNotBlank()) appendLine("# ${item.title}").appendLine()

        when (item.itemType) {
            ItemType.LINK -> item.contentUrl?.takeIf { it.isNotBlank() }?.let { appendLine("<$it>").appendLine() }
            ItemType.PHOTO, ItemType.DRAWING -> mediaLink?.let { appendLine("![]($it)").appendLine() }
            ItemType.VIDEO, ItemType.AUDIO, ItemType.PDF -> mediaLink?.let {
                appendLine("[${it.substringAfterLast('/')}]($it)").appendLine()
            }
            ItemType.CHECKLIST -> {
                Converters().toChecklistItems(item.checklistJson).forEach {
                    appendLine("- [${if (it.isChecked) "x" else " "}] ${it.text}")
                }
                appendLine()
            }
            ItemType.NOTE -> Unit
        }
        // Notes and descriptions are already Markdown (RichText's subset)
        item.description?.takeIf { it.isNotBlank() }?.let { appendLine(it.trim()).appendLine() }
        transcript?.let { appendLine("## Trascrizione").appendLine().appendLine(it.trim()).appendLine() }

        val articleHighlights = if (item.itemType == ItemType.LINK) ArticleHighlight.sorted(ArticleHighlight.fromJson(item.highlightsJson)) else emptyList()
        val pdfHighlights = if (item.itemType == ItemType.PDF) {
            PdfHighlight.fromJson(item.highlightsJson).filter { !it.text.isNullOrBlank() }.sortedWith(compareBy({ it.page }, { it.top }))
        } else emptyList()
        if (articleHighlights.isNotEmpty() || pdfHighlights.isNotEmpty()) {
            appendLine("## Evidenziazioni").appendLine()
            articleHighlights.forEach { h ->
                appendLine(quote(h.text))
                h.note?.takeIf { it.isNotBlank() }?.let { appendLine().appendLine("Nota: ${it.trim()}") }
                appendLine()
            }
            pdfHighlights.forEach { h ->
                appendLine(quote(h.text!!))
                appendLine().appendLine("Pagina ${h.page + 1}").appendLine()
            }
        }
    }

    private fun mediaFile(item: ArchiveItem): File? {
        if (item.itemType !in MEDIA_TYPES) return null
        return MediaFiles.resolve(item.contentUrl)
    }

    /** Written beside [target], then renamed: a half-written export never takes the real name. */
    private fun write(target: File, block: (OutputStream) -> Unit) {
        val part = File(target.parentFile, target.name + ".part")
        try {
            part.outputStream().use(block)
            if (target.exists()) target.delete()
            check(part.renameTo(target)) { "Impossibile scrivere ${target.name}" }
        } finally {
            part.delete()
        }
    }

    private fun StringBuilder.appendCsvRow(vararg values: String?) {
        appendLine(values.joinToString(",") { value ->
            val text = value.orEmpty()
            if (text.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + text.replace("\"", "\"\"") + "\"" else text
        })
    }

    private fun defaultTitle(item: ArchiveItem): String =
        "${TYPE_NAMES[item.itemType]} ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT).format(Date(item.createdAt))}"

    private companion object {
        const val ROOT = "Paperclip"
        const val MAX_NAME = 80

        val MEDIA_TYPES = setOf(ItemType.PHOTO, ItemType.VIDEO, ItemType.AUDIO, ItemType.DRAWING, ItemType.PDF)

        val TYPE_NAMES = mapOf(
            ItemType.LINK to "link",
            ItemType.NOTE to "nota",
            ItemType.CHECKLIST to "lista",
            ItemType.PHOTO to "foto",
            ItemType.VIDEO to "video",
            ItemType.AUDIO to "audio",
            ItemType.DRAWING to "disegno",
            ItemType.PDF to "pdf"
        )

        /** A name that every file system accepts. */
        fun safeName(name: String): String = name
            .replace(Regex("[\\\\/:*?\"<>|#^\\[\\]\\p{Cntrl}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .take(MAX_NAME)
            .trim()
            .ifEmpty { "Senza titolo" }

        /** "dir/name.md", or "dir/name (2).md" when taken: titles repeat. */
        fun uniquePath(used: MutableSet<String>, dir: String, name: String, extension: String): String {
            var candidate = "$dir/$name$extension"
            var n = 2
            while (!used.add(candidate.lowercase())) candidate = "$dir/$name (${n++})$extension"
            return candidate
        }

        fun yaml(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\""

        fun quote(text: String): String = text.trim().lines().joinToString("\n") { "> $it" }

        fun escape(text: String): String = text
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
}
