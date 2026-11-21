package com.project.paperclip.desktop

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.backup.BackupArchive
import com.project.paperclip.desktop.data.DesktopRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.sound.sampled.AudioSystem

/**
 * Files from the PC (picked or dropped on the window) become items, as on the phone: the file
 * is copied into the archive's media folder, named like the phone names them, and the item
 * points at the copy. The original stays where it was.
 */
object FileImport {

    private val photo = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    private val video = setOf("mp4", "mov", "mkv", "webm", "avi", "m4v", "3gp")
    private val audio = setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "amr")

    /** The item type for [file], or null when Paperclip has no type for it. */
    fun typeOf(file: File): ItemType? = when (file.extension.lowercase()) {
        in photo -> ItemType.PHOTO
        in video -> ItemType.VIDEO
        in audio -> ItemType.AUDIO
        "pdf" -> ItemType.PDF
        else -> null
    }

    /** Copies [file] into the media folder; returns the path stored in the item. */
    fun copyToMedia(file: File): String {
        val prefix = when (typeOf(file)) {
            ItemType.PHOTO -> "photo"
            ItemType.VIDEO -> "video"
            ItemType.AUDIO -> "audio"
            else -> "media"
        }
        val name = "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID()}.${file.extension.lowercase().ifEmpty { "bin" }}"
        val target = File(DesktopStorage.mediaDir, name)
        file.copyTo(target)
        return BackupArchive.localMediaPath(DesktopStorage.mediaDir, name)
    }

    data class Result(val imported: List<Long>, val skipped: List<String>)

    /** Imports [files] as new items, in [folderId]. Unsupported files are skipped. */
    suspend fun import(files: List<File>, repository: DesktopRepository, folderId: Long?): Result = withContext(Dispatchers.IO) {
        val imported = mutableListOf<Long>()
        val skipped = mutableListOf<String>()
        files.filter { it.isFile }.forEach { file ->
            val type = typeOf(file)
            if (type == null) {
                skipped += file.name
                return@forEach
            }
            val path = copyToMedia(file)
            val now = System.currentTimeMillis()
            val item = ArchiveItem(
                title = file.nameWithoutExtension,
                itemType = type,
                contentUrl = path,
                folderId = folderId,
                audioDurationMs = if (type == ItemType.AUDIO) audioDurationMs(file) else null,
                createdAt = now,
                updatedAt = now,
            )
            imported += repository.saveItemWithTags(item, emptyList())
        }
        Result(imported, skipped)
    }

    /** Duration of formats Java can read (WAV, AIFF); null for the others. */
    private fun audioDurationMs(file: File): Long? = runCatching {
        AudioSystem.getAudioFileFormat(file).let { format ->
            (format.frameLength / format.format.frameRate * 1000).toLong().takeIf { it > 0 }
        }
    }.getOrNull()
}
