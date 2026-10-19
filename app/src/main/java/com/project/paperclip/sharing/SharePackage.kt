package com.project.paperclip.sharing

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.google.gson.Gson
import com.project.paperclip.backup.BackupCrypto
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.Tag
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.security.PrivateItems
import com.project.paperclip.util.FileStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What to share: some items, or a folder with everything inside it. */
object ShareSelection {

    /** [itemIds] without their folders: the receiver files them as they like. */
    suspend fun ofItems(database: PaperclipDatabase, itemIds: Collection<Long>): ArchiveRows {
        val wanted = itemIds.toSet()
        val items = database.archiveDao().getAllItems()
            .filter { it.id in wanted && it.deletedAt == null && (!it.isPrivate || PrivateItems.unlocked.value) }
            .map { it.copy(folderId = null) }
        return withTagsAndContent(database, items.map { it.id }.toSet(), emptyList(), items)
    }

    /**
     * Folder [folderId] as a top-level folder, with its subfolders and their items. Private
     * items never leave this way. [includeTrashed]: for shared folders, so a deletion reaches
     * the others.
     */
    suspend fun ofFolder(database: PaperclipDatabase, folderId: Long, includeTrashed: Boolean = false): ArchiveRows {
        val allFolders = database.folderDao().getAllFolders()
        val ids = FolderTree(allFolders).withDescendants(folderId)
        val folders = allFolders.filter { it.id in ids }.map { if (it.id == folderId) it.copy(parentId = null) else it }
        val items = database.archiveDao().getAllItems()
            .filter { it.folderId in ids && !it.isPrivate && (includeTrashed || it.deletedAt == null) }
        return withTagsAndContent(database, items.map { it.id }.toSet(), folders, items)
    }

    private suspend fun withTagsAndContent(
        database: PaperclipDatabase,
        itemIds: Set<Long>,
        folders: List<Folder>,
        items: List<ArchiveItem>
    ): ArchiveRows {
        val crossRefs = database.archiveDao().getAllCrossRefs().filter { it.itemId in itemIds }
        val tagIds = crossRefs.map { it.tagId }.toSet()
        return ArchiveRows(
            folders = folders,
            tags = database.tagDao().getAllTags().filter { it.id in tagIds },
            items = items,
            crossRefs = crossRefs,
            contents = database.itemContentDao().getAllIndexed().filter { it.itemId in itemIds }
        )
    }

    /** The name people know this phone by ("Galaxy S23 di Anna"), as set in the system settings. */
    fun deviceName(context: Context): String =
        runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL
}

/**
 * A `.paperclip` file with some items or a folder, to send to another person (chat, mail, Quick
 * Share). Opened in their Paperclip, it is merged into their archive like a sync: nothing of
 * theirs is replaced, unless it is an older version of the same item. It has the format of a
 * backup with another data entry, so the two can't be confused.
 */
class SharePackage(context: Context) {

    private val appContext = context.applicationContext
    private val database = PaperclipDatabase.getDatabase(appContext)
    private val gson = Gson()
    private val mediaDir: File get() = FileStorageManager.mediaDir(appContext)

    private data class Data(
        val version: Int,
        /** Item title or folder name, for the receiver's prompt. */
        val title: String,
        val sender: String?,
        val folders: List<Folder>,
        val tags: List<Tag>,
        val items: List<ArchiveItem>,
        val crossRefs: List<ItemTagCrossRef>,
        val contents: List<ItemContent>?
    )

    /** What a received file holds, for the "Importa" prompt. */
    data class Summary(val title: String, val sender: String?, val itemCount: Int, val folderCount: Int, val types: Set<ItemType>)

    class NotASharePackageException(val isBackup: Boolean) : Exception()

    /** Writes [rows] into a new file in the shared cache folder, named after [title]. */
    suspend fun write(rows: ArchiveRows, title: String): File = withContext(Dispatchers.IO) {
        val dir = File(appContext.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, safeFileName(title) + EXTENSION)
        val data = Data(VERSION, title, ShareSelection.deviceName(appContext), rows.folders, rows.tags, rows.items, rows.crossRefs, rows.contents)
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            // First, so the receiver reads the summary without going through the media
            zip.putNextEntry(ZipEntry(DATA_ENTRY))
            zip.write(gson.toJson(data).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            rows.items.flatMap { listOf(it.contentUrl, it.previewImageUrl) }
                .mapNotNull { path -> path?.let { FileStorageManager.resolveMediaFile(appContext, it) }?.takeIf { it.isFile } }
                .distinctBy { it.name }
                .forEach { media ->
                    zip.putNextEntry(ZipEntry(MEDIA_PREFIX + media.name))
                    media.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
        file
    }

    suspend fun readSummary(uri: Uri): Summary = withContext(Dispatchers.IO) {
        val data = readData(uri)
        Summary(
            title = data.title,
            sender = data.sender,
            itemCount = data.items.size,
            folderCount = data.folders.size,
            types = data.items.map { it.itemType }.toSet()
        )
    }

    suspend fun import(uri: Uri): ArchiveMerger.Result = withContext(Dispatchers.IO) {
        var data: Data? = null
        open(uri).use { zip ->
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
        val received = data ?: throw NotASharePackageException(isBackup = false)
        val rows = ArchiveRows(received.folders, received.tags, received.items, received.crossRefs, received.contents)
        ArchiveMerger(database).merge(rows, ArchiveMerger.FolderPlacement.ByPath) { path ->
            if (path.isNullOrBlank() || path.startsWith("http://") || path.startsWith("https://")) path
            else File(mediaDir, path.substringAfterLast('/')).absolutePath
        }
    }

    enum class Kind { SHARE, BACKUP, OTHER }

    /** What [file] is: a shared package, a backup (plain or protected), or something else. */
    fun inspect(file: File): Kind = runCatching {
        val header = file.inputStream().use { input -> ByteArray(BackupCrypto.HEADER_SIZE).also { input.read(it) } }
        if (BackupCrypto.isEncrypted(header)) return Kind.BACKUP
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                when (entry.name) {
                    DATA_ENTRY -> return Kind.SHARE
                    BACKUP_ENTRY -> return Kind.BACKUP
                }
            }
        }
        Kind.OTHER
    }.getOrDefault(Kind.OTHER)

    private fun readData(uri: Uri): Data {
        open(uri).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                when (entry.name) {
                    DATA_ENTRY -> return gson.fromJson(zip.reader(Charsets.UTF_8), Data::class.java)
                    BACKUP_ENTRY -> throw NotASharePackageException(isBackup = true)
                }
            }
        }
        throw NotASharePackageException(isBackup = false)
    }

    private fun open(uri: Uri): ZipInputStream {
        val input = appContext.contentResolver.openInputStream(uri) ?: throw NotASharePackageException(isBackup = false)
        return ZipInputStream(input.buffered())
    }

    companion object {
        const val EXTENSION = ".paperclip"
        /** Sent with this type; other apps often pass it on as a generic binary. */
        const val MIME_TYPE = "application/vnd.paperclip"
        private const val VERSION = 1
        private const val DATA_ENTRY = "paperclip_share.json"
        /** The data entry of a backup (BackupManager): such a file is restored from the settings. */
        private const val BACKUP_ENTRY = "backup_data.json"
        private const val MEDIA_PREFIX = "media/"

        fun safeFileName(title: String): String =
            title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(60)
                .ifEmpty { "Paperclip" }
    }
}
