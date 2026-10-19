package com.project.paperclip.util

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.google.gson.Gson
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupPayload(
    val folders: List<Folder>,
    val tags: List<Tag>,
    val items: List<ArchiveItem>,
    val crossRefs: List<ItemTagCrossRef>,
    /** Offline copies and extracted text; absent (null) in backups made before they existed. */
    val contents: List<ItemContent>? = null
)

class BackupManager(
    private val context: Context,
    private val database: PaperclipDatabase
) {
    private val gson = Gson()
    private val mediaDir: File get() = FileStorageManager.mediaDir(context)

    suspend fun exportBackup(outputUri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val payload = BackupPayload(
                folders = database.folderDao().getAllFolders(),
                tags = database.tagDao().getAllTags(),
                items = database.archiveDao().getAllItems(),
                crossRefs = database.archiveDao().getAllCrossRefs(),
                contents = database.itemContentDao().getAllIndexed()
            )
            val outputStream = context.contentResolver.openOutputStream(outputUri) ?: return@withContext false
            ZipOutputStream(outputStream.buffered()).use { zipOut ->
                zipOut.putNextEntry(ZipEntry(DATA_ENTRY))
                zipOut.write(gson.toJson(payload).toByteArray(Charsets.UTF_8))
                zipOut.closeEntry()

                mediaDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                    zipOut.putNextEntry(ZipEntry("$MEDIA_PREFIX${file.name}"))
                    file.inputStream().use { it.copyTo(zipOut) }
                    zipOut.closeEntry()
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    suspend fun importBackup(inputUri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val inputStream = context.contentResolver.openInputStream(inputUri) ?: return@withContext false
            var payload: BackupPayload? = null

            ZipInputStream(inputStream.buffered()).use { zipIn ->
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

            val restored = payload ?: return@withContext false
            database.withTransaction {
                restored.folders.forEach { database.folderDao().insertFolder(it) }
                restored.tags.forEach { database.tagDao().insertTag(it) }
                val restoredUrls = mutableMapOf<Long, String?>()
                restored.items.forEach { item ->
                    // Absolute paths differ between devices: point media at the local media folder
                    val localPath = item.contentUrl
                        ?.takeIf { it.contains("/media/") }
                        ?.let { File(mediaDir, it.substringAfterLast('/')).absolutePath }
                    database.archiveDao().insertItem(item.copy(contentUrl = localPath ?: item.contentUrl))
                    restoredUrls[item.id] = localPath ?: item.contentUrl
                }
                restored.crossRefs.forEach { database.archiveDao().insertItemTagCrossRef(it) }
                // After the items (they are replaced, and their old content with them). Re-keyed to
                // the local path, or the indexer would think the file changed and extract it again
                restored.contents.orEmpty().forEach { content ->
                    val url = restoredUrls[content.itemId] ?: return@forEach
                    database.itemContentDao().upsert(content.copy(sourceKey = url))
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private companion object {
        const val DATA_ENTRY = "backup_data.json"
        const val MEDIA_PREFIX = "media/"
    }
}
