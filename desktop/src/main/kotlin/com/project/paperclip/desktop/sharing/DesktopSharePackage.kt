package com.project.paperclip.desktop.sharing

import com.google.gson.Gson
import com.project.paperclip.backup.BackupCrypto
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.backup.BackupArchive
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.security.PrivateItems
import com.project.paperclip.desktop.sync.DesktopMerger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * A `.paperclip` file with some items or a folder, for another person: the phone's
 * `SharePackage`, same format (a zip with [DATA_ENTRY] and `media/`). Opened in their Paperclip,
 * phone or PC, it is merged into their archive like a sync. A backup has the same extension but
 * another data entry: [inspect] tells them apart.
 */
class DesktopSharePackage(private val database: DesktopDatabase, private val mediaDir: File) {

    private val gson = Gson()

    /** The JSON of the package: the phone's `SharePackage.Data`, field for field. */
    private data class Data(
        val version: Int,
        val title: String,
        val sender: String?,
        val folders: List<Folder>,
        val tags: List<Tag>,
        val items: List<ArchiveItem>,
        val crossRefs: List<ItemTagCrossRef>,
        val contents: List<ItemContent>?
    )

    data class Summary(val title: String, val sender: String?, val itemCount: Int, val folderCount: Int, val types: Set<ItemType>)

    enum class Kind { SHARE, BACKUP, OTHER }

    /** Some items, without their folders (phone: `ShareSelection.ofItems`). Private ones only while revealed. */
    suspend fun ofItems(itemIds: Collection<Long>): DesktopMerger.Rows {
        val wanted = itemIds.toSet()
        val items = database.archiveDao().getAllItems()
            .filter { it.id in wanted && it.deletedAt == null && (!it.isPrivate || PrivateItems.unlocked.value) }
            .map { it.copy(folderId = null) }
        return withTagsAndContent(items, emptyList())
    }

    /** A folder as a top-level folder, with its subfolders and their items (phone: `ShareSelection.ofFolder`). */
    suspend fun ofFolder(folderId: Long): DesktopMerger.Rows {
        val allFolders = database.folderDao().getAllFolders()
        val ids = FolderTree(allFolders).withDescendants(folderId)
        val folders = allFolders.filter { it.id in ids }.map { if (it.id == folderId) it.copy(parentId = null) else it }
        val items = database.archiveDao().getAllItems().filter { it.folderId in ids && !it.isPrivate && it.deletedAt == null }
        return withTagsAndContent(items, folders)
    }

    private suspend fun withTagsAndContent(items: List<ArchiveItem>, folders: List<Folder>): DesktopMerger.Rows {
        val itemIds = items.map { it.id }.toSet()
        val crossRefs = database.archiveDao().getAllCrossRefs().filter { it.itemId in itemIds }
        val tagIds = crossRefs.map { it.tagId }.toSet()
        return DesktopMerger.Rows(
            folders = folders,
            tags = database.tagDao().getAllTags().filter { it.id in tagIds },
            items = items,
            crossRefs = crossRefs,
            contents = database.itemContentDao().getAllIndexed().filter { it.itemId in itemIds }
        )
    }

    /** Writes [rows] into [target], titled [title] for the receiver's prompt. */
    suspend fun write(rows: DesktopMerger.Rows, title: String, target: File) = withContext(Dispatchers.IO) {
        val sender = runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
        val data = Data(VERSION, title, sender, rows.folders, rows.tags, rows.items, rows.crossRefs, rows.contents)
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            // First, so the receiver reads the summary without going through the media
            zip.putNextEntry(ZipEntry(DATA_ENTRY))
            zip.write(gson.toJson(data).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            rows.items.flatMap { listOf(it.contentUrl, it.previewImageUrl) }
                .mapNotNull { BackupArchive.mediaFileName(it) }
                .distinct()
                .map { File(mediaDir, it) }
                .filter { it.isFile }
                .forEach { media ->
                    zip.putNextEntry(ZipEntry(MEDIA_PREFIX + media.name))
                    media.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
    }

    /** What [file] is: a shared package, a backup (plain or protected), or something else. */
    fun inspect(file: File): Kind = runCatching {
        val header = file.inputStream().use { input -> ByteArray(BackupCrypto.HEADER_SIZE).also { input.read(it) } }
        if (BackupCrypto.isEncrypted(header)) return Kind.BACKUP
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                when (entry.name) {
                    DATA_ENTRY -> return Kind.SHARE
                    BackupArchive.DATA_ENTRY -> return Kind.BACKUP
                }
            }
        }
        Kind.OTHER
    }.getOrDefault(Kind.OTHER)

    suspend fun summary(file: File): Summary = withContext(Dispatchers.IO) {
        val data = readData(file)
        Summary(data.title, data.sender, data.items.size, data.folders.size, data.items.map { it.itemType }.toSet())
    }

    /** Merges the package into the archive (phone: `SharePackage.import`). */
    suspend fun import(file: File): DesktopMerger.Result = withContext(Dispatchers.IO) {
        var data: Data? = null
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                when {
                    entry.name == DATA_ENTRY -> data = gson.fromJson(zip.reader(Charsets.UTF_8), Data::class.java)
                    entry.name.startsWith(MEDIA_PREFIX) -> {
                        // Bare file name only, so an entry can't escape the media folder. Names are
                        // unique per capture: an existing file is the same one, already here
                        val name = entry.name.substringAfterLast('/')
                        val target = File(mediaDir, name)
                        if (name.isNotBlank() && !(target.isFile && target.length() > 0)) {
                            val part = File(mediaDir, "$name.part")
                            part.outputStream().use { zip.copyTo(it) }
                            part.renameTo(target)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
        val received = data ?: error("Il file non è un pacchetto di Paperclip")
        val rows = DesktopMerger.Rows(received.folders.orEmpty(), received.tags.orEmpty(), received.items.orEmpty(), received.crossRefs.orEmpty(), received.contents)
        DesktopMerger(database).merge(rows) { path ->
            if (path.isNullOrBlank() || path.startsWith("http://") || path.startsWith("https://")) path
            else BackupArchive.localMediaPath(mediaDir, path.replace('\\', '/').substringAfterLast('/'))
        }
    }

    private fun readData(file: File): Data {
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                if (entry.name == DATA_ENTRY) return gson.fromJson(zip.reader(Charsets.UTF_8), Data::class.java)
            }
        }
        error("Il file non è un pacchetto di Paperclip")
    }

    companion object {
        const val EXTENSION = ".paperclip"
        private const val VERSION = 1
        private const val DATA_ENTRY = "paperclip_share.json"
        private const val MEDIA_PREFIX = "media/"

        /** A file name from a title (phone: `SharePackage.safeFileName`). */
        fun safeFileName(title: String): String =
            title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(60)
                .ifEmpty { "Paperclip" }
    }
}
