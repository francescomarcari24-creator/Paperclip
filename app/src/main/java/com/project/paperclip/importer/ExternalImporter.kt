package com.project.paperclip.importer

import android.content.Context
import android.net.Uri
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.LinkUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Imports what other apps export, as new items:
 * - browser bookmarks (the HTML file every browser exports): links, in folders named like the
 *   bookmark folders, under "Segnalibri";
 * - Pocket (the CSV of the current export, or the HTML of the old one): links, with their tags
 *   and read state;
 * - Google Keep (the Takeout zip, or single notes as JSON): notes, checklists, photos and
 *   audio, with labels as tags, pins and archive.
 * What is already there is skipped: links by address (`LinkUrls.normalize`), Keep notes by
 * title and creation time, so importing the same file twice adds nothing.
 */
class ExternalImporter(private val context: Context) {

    private val database = PaperclipDatabase.getDatabase(context)
    private val repository = ArchiveRepository(database)
    private val converters = Converters()

    data class Result(val source: String, val imported: Int, val skipped: Int)

    class UnsupportedFileException : Exception()

    /** Imports [uri], recognizing the format from its content. */
    suspend fun import(uri: Uri): Result = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val head = resolver.openInputStream(uri)?.use { input ->
            ByteArray(HEAD_BYTES).let { buffer -> buffer.copyOf(input.read(buffer).coerceAtLeast(0)) }
        } ?: throw UnsupportedFileException()
        when {
            // "PK": a zip archive, Google Takeout
            head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() -> importKeepZip(uri)
            else -> {
                val text = resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    ?: throw UnsupportedFileException()
                val start = text.trimStart().take(200).lowercase()
                when {
                    start.startsWith("{") -> importKeepNotes(listOf(text), emptyMap())
                    start.startsWith("<") || "<html" in start || "netscape-bookmark" in start -> importHtml(text)
                    start.startsWith("title,url") || "time_added" in start.substringBefore('\n') -> importPocketCsv(text)
                    else -> throw UnsupportedFileException()
                }
            }
        }
    }

    // Links

    private class Link(
        val url: String,
        val title: String,
        val addedAt: Long?,
        val tags: List<String>,
        val folderPath: List<String>,
        val read: Boolean
    )

    /**
     * Bookmarks and Pocket's old export are both lists of anchors. A bookmark's folders are the
     * headings of the lists it sits in; Pocket's heading says whether it was read.
     */
    private suspend fun importHtml(html: String): Result {
        val document = Jsoup.parse(html)
        val pocket = document.select("a[time_added]").isNotEmpty()
        val links = document.select("a[href]").mapNotNull { anchor ->
            val url = anchor.attr("href").trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null
            val added = (anchor.attr("add_date").ifEmpty { anchor.attr("time_added") }).toLongOrNull()
            Link(
                url = url,
                title = anchor.text().trim(),
                addedAt = added?.let { if (it > 100_000_000_000L) it / 1000 else it }?.times(1000),
                tags = anchor.attr("tags").split(',').map { it.trim() }.filter { it.isNotEmpty() },
                folderPath = if (pocket) emptyList() else bookmarkFolders(anchor),
                read = pocket && pocketHeading(anchor)?.contains("archive", ignoreCase = true) == true
            )
        }
        if (links.isEmpty()) throw UnsupportedFileException()
        return if (pocket) {
            saveLinks("Pocket", links, rootFolder = null)
        } else {
            saveLinks("Segnalibri", links, rootFolder = BOOKMARKS_FOLDER)
        }
    }

    /** Names of the folders around a bookmark, outermost first. */
    private fun bookmarkFolders(anchor: Element): List<String> =
        anchor.parents().filter { it.normalName() == "dl" }.mapNotNull { list ->
            val heading = list.previousElementSibling()?.takeIf { it.normalName() == "h3" }
                ?: list.parent()?.takeIf { it.normalName() == "dt" }?.selectFirst("> h3")
            heading?.text()?.trim()?.takeIf { it.isNotEmpty() }
        }.reversed()

    /** Pocket's old export: "Unread" or "Read Archive" before each list. */
    private fun pocketHeading(anchor: Element): String? {
        val list = anchor.parents().firstOrNull { it.normalName() == "ul" }
        var previous = list?.previousElementSibling()
        while (previous != null && previous.normalName() != "h1") previous = previous.previousElementSibling()
        return previous?.text()
    }

    /** Pocket's export: title, url, time_added, tags ("a|b"), status ("unread" or "archive"). */
    private suspend fun importPocketCsv(csv: String): Result {
        val rows = parseCsv(csv)
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: throw UnsupportedFileException()
        val urlIndex = header.indexOf("url").takeIf { it >= 0 } ?: throw UnsupportedFileException()
        val titleIndex = header.indexOf("title")
        val addedIndex = header.indexOf("time_added")
        val tagsIndex = header.indexOf("tags")
        val statusIndex = header.indexOf("status")
        val links = rows.drop(1).mapNotNull { row ->
            val url = row.getOrNull(urlIndex)?.trim().orEmpty()
            if (!url.startsWith("http")) return@mapNotNull null
            Link(
                url = url,
                title = row.getOrNull(titleIndex)?.trim().orEmpty(),
                addedAt = row.getOrNull(addedIndex)?.trim()?.toLongOrNull()?.times(1000),
                tags = row.getOrNull(tagsIndex).orEmpty().split('|', ',').map { it.trim() }.filter { it.isNotEmpty() },
                folderPath = emptyList(),
                read = row.getOrNull(statusIndex)?.trim().equals("archive", ignoreCase = true)
            )
        }
        if (links.isEmpty()) throw UnsupportedFileException()
        return saveLinks("Pocket", links, rootFolder = null)
    }

    private suspend fun saveLinks(source: String, links: List<Link>, rootFolder: String?): Result {
        val existing = repository.getLinkUrls().map { LinkUrls.normalize(it) }.toMutableSet()
        val tags = TagResolver()
        val folders = FolderResolver()
        var imported = 0
        var skipped = 0
        val now = System.currentTimeMillis()
        for (link in links) {
            val key = LinkUrls.normalize(link.url)
            if (!existing.add(key)) {
                skipped++
                continue
            }
            val path = listOfNotNull(rootFolder) + link.folderPath
            val created = link.addedAt?.takeIf { it in 1..now } ?: now
            repository.saveItemWithTags(
                ArchiveItem(
                    title = link.title.ifBlank { link.url },
                    itemType = ItemType.LINK,
                    contentUrl = link.url,
                    folderId = folders.idOf(path),
                    createdAt = created,
                    updatedAt = now,
                    readAt = if (link.read) now else null
                ),
                link.tags.map { tags.idOf(it) }.distinct()
            )
            imported++
        }
        return Result(source, imported, skipped)
    }

    // Google Keep

    /**
     * Takeout: a zip with "Takeout/Keep/" holding one JSON per note and the attached files. The
     * notes are read first, then only the files they use are copied (a second pass over the zip).
     */
    private suspend fun importKeepZip(uri: Uri): Result {
        val notes = mutableListOf<String>()
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true) && isKeepEntry(entry.name)) {
                        notes += zip.readBytes().toString(Charsets.UTF_8)
                    }
                }
            }
        }
        if (notes.isEmpty()) throw UnsupportedFileException()
        val wanted = notes.flatMap { note ->
            runCatching {
                val attachments = JSONObject(note).optJSONArray("attachments") ?: return@runCatching emptyList()
                (0 until attachments.length()).map { attachments.getJSONObject(it).optString("filePath") }
            }.getOrDefault(emptyList())
        }.filter { it.isNotEmpty() }.toSet()

        val files = mutableMapOf<String, String>()
        if (wanted.isNotEmpty()) {
            val mediaDir = FileStorageManager.mediaDir(context)
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input.buffered()).use { zip ->
                    generateSequence { zip.nextEntry }.forEach { entry ->
                        val name = entry.name.substringAfterLast('/')
                        if (!entry.isDirectory && name in wanted && isKeepEntry(entry.name)) {
                            val extension = name.substringAfterLast('.', "bin").lowercase()
                            val target = File(mediaDir, "keep_${UUID.randomUUID()}.$extension")
                            target.outputStream().use { zip.copyTo(it) }
                            files[name] = target.absolutePath
                        }
                    }
                }
            }
        }
        return importKeepNotes(notes, files)
    }

    private fun isKeepEntry(path: String) = path.contains("Keep/", ignoreCase = true) || !path.contains('/')

    /** [files]: attachment file name → copied file. Attachments not used by any item are deleted. */
    private suspend fun importKeepNotes(notes: List<String>, files: Map<String, String>): Result {
        val existing = repository.getAllItems().map { it.title to it.createdAt }.toMutableSet()
        val tags = TagResolver()
        val used = mutableSetOf<String>()
        var imported = 0
        var skipped = 0
        for (raw in notes) {
            val note = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            // Not a Keep note (another JSON file in the archive)
            if (!note.has("createdTimestampUsec") && !note.has("textContent") && !note.has("listContent")) continue
            if (note.optBoolean("isTrashed")) continue
            val created = note.optLong("createdTimestampUsec").takeIf { it > 0 }?.div(1000) ?: System.currentTimeMillis()
            val edited = note.optLong("userEditedTimestampUsec").takeIf { it > 0 }?.div(1000) ?: created
            val text = note.optString("textContent").trim().ifEmpty { null }
            val title = note.optString("title").trim()
            val labels = note.optJSONArray("labels")?.let { array ->
                (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("name")?.trim()?.ifEmpty { null } }
            }.orEmpty()
            val tagIds = labels.map { tags.idOf(it) }.distinct()
            val base = ArchiveItem(
                title = "",
                itemType = ItemType.NOTE,
                createdAt = created,
                updatedAt = edited,
                isPinned = note.optBoolean("isPinned"),
                isArchived = note.optBoolean("isArchived")
            )

            val items = mutableListOf<ArchiveItem>()
            val checklist = note.optJSONArray("listContent")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    val entry = array.optJSONObject(index) ?: return@mapNotNull null
                    entry.optString("text").trim().takeIf { it.isNotEmpty() }
                        ?.let { ChecklistItem(text = it, isChecked = entry.optBoolean("isChecked")) }
                }
            }.orEmpty()
            val attachments = note.optJSONArray("attachments")?.let { array ->
                (0 until array.length()).mapNotNull { array.optJSONObject(it) }
            }.orEmpty()
            val images = attachments.filter { it.optString("mimetype").startsWith("image/") }.mapNotNull { files[it.optString("filePath")] }
            val audio = attachments.filter { it.optString("mimetype").startsWith("audio/") }.mapNotNull { files[it.optString("filePath")] }

            when {
                checklist.isNotEmpty() -> items += base.copy(
                    title = title.ifEmpty { checklist.first().text.take(30) },
                    itemType = ItemType.CHECKLIST,
                    description = text,
                    checklistJson = converters.fromChecklistItems(checklist)
                )
                images.isNotEmpty() -> items += base.copy(
                    title = title.ifEmpty { "Immagine" },
                    itemType = ItemType.PHOTO,
                    description = text,
                    contentUrl = images.first()
                )
                text != null || title.isNotEmpty() -> items += base.copy(
                    title = title.ifEmpty { text.orEmpty().lineSequence().first().take(40) },
                    description = text
                )
            }
            // A Keep note can hold several pictures and recordings: one more item for each
            val name = title.ifEmpty { "Nota di Keep" }
            val extraImages = if (checklist.isEmpty() && images.isNotEmpty()) images.drop(1) else images
            extraImages.forEachIndexed { index, path ->
                items += base.copy(title = "$name · immagine ${index + 2}", itemType = ItemType.PHOTO, contentUrl = path)
            }
            audio.forEachIndexed { index, path ->
                items += base.copy(
                    title = if (audio.size == 1) "$name · audio" else "$name · audio ${index + 1}",
                    itemType = ItemType.AUDIO,
                    contentUrl = path,
                    audioDurationMs = FileStorageManager(context).audioDurationMs(path)
                )
            }

            for (item in items) {
                // Already imported: same title and creation time, as P2P sync matches items
                if (!existing.add(item.title to item.createdAt)) {
                    skipped++
                    continue
                }
                repository.saveItemWithTags(item, tagIds)
                item.contentUrl?.let { used += it }
                imported++
            }
        }
        files.values.filterNot { it in used }.forEach { File(it).delete() }
        if (imported == 0 && skipped == 0) throw UnsupportedFileException()
        return Result("Google Keep", imported, skipped)
    }

    // Tags and folders, found by name or created

    private inner class TagResolver {
        private val byName = mutableMapOf<String, Long>()
        private var loaded = false

        suspend fun idOf(name: String): Long {
            if (!loaded) {
                database.tagDao().getAllTags().forEach { byName[it.name.lowercase()] = it.id }
                loaded = true
            }
            return byName.getOrPut(name.lowercase()) { repository.saveTag(Tag(name = name)) }
        }
    }

    private inner class FolderResolver {
        private var folders: MutableList<Folder>? = null

        /** The folder at [path] (outermost first), created where missing; null for an empty path. */
        suspend fun idOf(path: List<String>): Long? {
            val all = folders ?: database.folderDao().getAllFolders().toMutableList().also { folders = it }
            var parentId: Long? = null
            for (name in path) {
                val found = all.firstOrNull { it.parentId == parentId && it.name.equals(name, ignoreCase = true) }
                parentId = found?.id ?: Folder(name = name, parentId = parentId).let { folder ->
                    val id = repository.saveFolder(folder)
                    all += folder.copy(id = id)
                    id
                }
            }
            return parentId
        }
    }

    companion object {
        private const val HEAD_BYTES = 512
        private const val BOOKMARKS_FOLDER = "Segnalibri"

        /** MIME types offered in the file picker: the formats above, and anything for odd providers. */
        val MIME_TYPES = arrayOf("text/html", "text/csv", "text/comma-separated-values", "application/zip", "application/json", "text/*", "application/octet-stream")

        /** RFC 4180 CSV: quoted fields may hold commas, quotes ("") and newlines. */
        internal fun parseCsv(text: String): List<List<String>> {
            val rows = mutableListOf<List<String>>()
            var row = mutableListOf<String>()
            val field = StringBuilder()
            var quoted = false
            var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                    c == '"' -> quoted = !quoted
                    !quoted && c == ',' -> { row += field.toString(); field.clear() }
                    !quoted && (c == '\n' || c == '\r') -> {
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                        row += field.toString(); field.clear()
                        if (row.any { it.isNotEmpty() }) rows += row
                        row = mutableListOf()
                    }
                    else -> field.append(c)
                }
                i++
            }
            row += field.toString()
            if (row.any { it.isNotEmpty() }) rows += row
            return rows
        }
    }
}
