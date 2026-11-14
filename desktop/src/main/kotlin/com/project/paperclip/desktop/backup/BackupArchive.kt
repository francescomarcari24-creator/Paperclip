package com.project.paperclip.desktop.backup

import com.google.gson.Gson
import com.project.paperclip.backup.BackupCrypto
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.Tag
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The JSON inside a backup: the phone's `BackupPayload` (app/.../util/BackupManager.kt), field
 * for field, since Gson matches them by name. That file can't be compiled here (it needs an
 * Android Context), so the desktop has its own copy; `BackupArchiveTest` reads real phone backups.
 */
data class BackupPayload(
    val folders: List<Folder>,
    val tags: List<Tag>,
    val items: List<ArchiveItem>,
    val crossRefs: List<ItemTagCrossRef>,
    /** Offline copies and extracted text; absent (null) in backups made before they existed. */
    val contents: List<ItemContent>? = null
)

/**
 * The backup file as the phone writes and reads it (`BackupManager`): a zip with [DATA_ENTRY]
 * (the [BackupPayload] as JSON) and the media files under [MEDIA_PREFIX], encrypted with the
 * phone's own [BackupCrypto] when a password is given. Streams only: callers open and close files.
 */
object BackupArchive {

    const val DATA_ENTRY = "backup_data.json"
    const val MEDIA_PREFIX = "media/"

    private val gson = Gson()

    /** Every row a backup carries, trashed items included. */
    suspend fun collect(database: DesktopDatabase): BackupPayload = BackupPayload(
        folders = database.folderDao().getAllFolders(),
        tags = database.tagDao().getAllTags(),
        items = database.archiveDao().getAllItems(),
        crossRefs = database.archiveDao().getAllCrossRefs(),
        contents = database.itemContentDao().getAllIndexed()
    )

    /** Writes [payload] and [mediaFiles] to [output], which is closed at the end. */
    fun write(output: OutputStream, payload: BackupPayload, mediaFiles: List<File>, password: CharArray?) {
        val sink = if (password != null) BackupCrypto.encrypt(output.buffered(), password) else output.buffered()
        ZipOutputStream(sink.buffered()).use { zipOut ->
            zipOut.putNextEntry(ZipEntry(DATA_ENTRY))
            zipOut.write(gson.toJson(payload).toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()

            mediaFiles.filter { it.isFile }.forEach { file ->
                zipOut.putNextEntry(ZipEntry("$MEDIA_PREFIX${file.name}"))
                file.inputStream().use { it.copyTo(zipOut) }
                zipOut.closeEntry()
            }
        }
    }

    /** Whether a backup starting with [header] (its first [BackupCrypto.HEADER_SIZE] bytes) needs a password. */
    fun isEncrypted(header: ByteArray): Boolean = BackupCrypto.isEncrypted(header)

    /** Reads the first bytes of [input] (closed at the end) and tells whether it is encrypted. */
    fun isEncrypted(input: InputStream): Boolean = input.use {
        val header = ByteArray(BackupCrypto.HEADER_SIZE)
        var read = 0
        while (read < header.size) {
            val count = it.read(header, read, header.size - read)
            if (count < 0) break
            read += count
        }
        isEncrypted(header.copyOf(read))
    }

    /**
     * Reads a backup from [input] (closed at the end), copying its media files into [mediaDir].
     * Null when the file holds no [DATA_ENTRY]. Throws [BackupCrypto.WrongPasswordException] for
     * a wrong [password].
     */
    fun read(input: InputStream, password: CharArray?, mediaDir: File): BackupPayload? {
        val source = if (password != null) BackupCrypto.decrypt(input.buffered(), password) else input
        var payload: BackupPayload? = null
        ZipInputStream(source.buffered()).use { zipIn ->
            generateSequence { zipIn.nextEntry }.forEach { entry ->
                when {
                    entry.name == DATA_ENTRY ->
                        payload = gson.fromJson(zipIn.reader(Charsets.UTF_8), BackupPayload::class.java)
                    entry.name.startsWith(MEDIA_PREFIX) -> {
                        // Keep only the file name, so a crafted entry can't escape mediaDir
                        val fileName = entry.name.substringAfterLast('/')
                        if (fileName.isNotBlank()) {
                            File(mediaDir, fileName).outputStream().use { zipIn.copyTo(it) }
                        }
                    }
                }
                zipIn.closeEntry()
            }
        }
        return payload
    }

    /**
     * The file name of a media path from any device (".../files/media/x.jpg" on a phone,
     * "C:/.../media/x.jpg" on the desktop, or with backslashes); null for URLs and other values.
     */
    fun mediaFileName(contentUrl: String?): String? =
        contentUrl?.replace('\\', '/')
            ?.takeIf { it.contains("/media/") }
            ?.substringAfterLast('/')

    /**
     * Where the media file [fileName] lives on this device, always written with "/": on Windows
     * too, so that a path that travels to a phone in a backup or a sync is still recognized
     * as a media path there (phones look for "/media/").
     */
    fun localMediaPath(mediaDir: File, fileName: String): String =
        File(mediaDir, fileName).absoluteFile.invariantSeparatorsPath

    /**
     * Writes [payload] into [database], replacing rows with the same ids. [inTransaction] runs
     * its block in one transaction: each platform has its own way to open one.
     */
    suspend fun restore(
        database: DesktopDatabase,
        payload: BackupPayload,
        mediaDir: File,
        inTransaction: suspend (suspend () -> Unit) -> Unit
    ) {
        inTransaction {
            payload.folders.forEach { database.folderDao().insertFolder(it) }
            payload.tags.forEach { database.tagDao().insertTag(it) }
            val restoredUrls = mutableMapOf<Long, String?>()
            payload.items.forEach { item ->
                // Absolute paths differ between devices: point media at the local media folder
                val localPath = mediaFileName(item.contentUrl)?.let { localMediaPath(mediaDir, it) }
                database.archiveDao().insertItem(item.copy(contentUrl = localPath ?: item.contentUrl))
                restoredUrls[item.id] = localPath ?: item.contentUrl
            }
            payload.crossRefs.forEach { database.archiveDao().insertItemTagCrossRef(it) }
            // After the items (they are replaced, and their old content with them). Re-keyed to
            // the local path, or the indexer would think the file changed and extract it again
            payload.contents.orEmpty().forEach { content ->
                val url = restoredUrls[content.itemId] ?: return@forEach
                database.itemContentDao().upsert(content.copy(sourceKey = url))
            }
        }
    }
}
