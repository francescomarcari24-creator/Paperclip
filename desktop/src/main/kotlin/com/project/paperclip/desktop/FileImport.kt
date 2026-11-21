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

    /**
     * Pages from pictures, as the phone's document scanner makes one PDF from several shots:
     * each image fills an A4 page of its orientation, in the order given. Returns the new item.
     */
    suspend fun imagesToPdf(images: List<File>, repository: DesktopRepository, folderId: Long?, title: String): Long = withContext(Dispatchers.IO) {
        val name = "media_${System.currentTimeMillis()}_${UUID.randomUUID()}.pdf"
        val target = File(DesktopStorage.mediaDir, name)
        org.apache.pdfbox.pdmodel.PDDocument().use { document ->
            images.forEach { file ->
                val image = org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject.createFromFileByContent(file, document)
                val a4 = org.apache.pdfbox.pdmodel.common.PDRectangle.A4
                val landscape = image.width > image.height
                val page = org.apache.pdfbox.pdmodel.PDPage(if (landscape) org.apache.pdfbox.pdmodel.common.PDRectangle(a4.height, a4.width) else a4)
                document.addPage(page)
                val box = page.mediaBox
                val scale = minOf(box.width / image.width, box.height / image.height)
                val w = image.width * scale
                val h = image.height * scale
                org.apache.pdfbox.pdmodel.PDPageContentStream(document, page).use { content ->
                    content.drawImage(image, (box.width - w) / 2, (box.height - h) / 2, w, h)
                }
            }
            document.save(target)
        }
        val now = System.currentTimeMillis()
        repository.saveItemWithTags(
            ArchiveItem(title = title, itemType = ItemType.PDF, contentUrl = BackupArchive.localMediaPath(DesktopStorage.mediaDir, name), folderId = folderId, createdAt = now, updatedAt = now),
            emptyList()
        )
    }

    /** Duration of formats Java can read (WAV, AIFF); null for the others. */
    fun audioDurationMs(file: File): Long? = runCatching {
        AudioSystem.getAudioFileFormat(file).let { format ->
            (format.frameLength / format.format.frameRate * 1000).toLong().takeIf { it > 0 }
        }
    }.getOrNull()
}
