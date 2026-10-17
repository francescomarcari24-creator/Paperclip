package com.project.paperclip.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.annotation.RequiresApi
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class FileStorageManager(private val context: Context) {

    private val mediaDir: File get() = mediaDir(context)

    suspend fun saveUriToPrivateStorage(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val extension = getExtensionFromUri(uri)
            val destFile = File(mediaDir, "media_${System.currentTimeMillis()}_${UUID.randomUUID()}.$extension")
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
            input.use { inp -> destFile.outputStream().use { inp.copyTo(it) } }
            destFile.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** File name shown by the app that provided [uri] (e.g. "contratto.pdf"), if it has one. */
    fun getDisplayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }

    fun createPhotoOutputFile(): File =
        File(mediaDir, "photo_${System.currentTimeMillis()}_${UUID.randomUUID()}.jpg")

    fun createVideoOutputFile(): File =
        File(mediaDir, "video_${System.currentTimeMillis()}.mp4")

    fun createAudioOutputFile(extension: String = "m4a"): File =
        File(mediaDir, "audio_${System.currentTimeMillis()}.$extension")

    // A new name on every save: P2P sync only downloads media files it doesn't have yet
    fun createDrawingOutputFile(): File =
        File(mediaDir, "drawing_${System.currentTimeMillis()}_${UUID.randomUUID()}.png")

    fun deleteFile(filePath: String?): Boolean {
        if (filePath.isNullOrEmpty()) return false
        return try {
            val file = File(filePath)
            file.exists() && file.canonicalPath.startsWith(mediaDir.canonicalPath) && file.delete()
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    suspend fun savePhotoToGallery(filePath: String): Boolean {
        val isPng = filePath.endsWith(".png", ignoreCase = true)
        return saveToGallery(
            filePath = filePath,
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            displayName = "paperclip_photo_${System.currentTimeMillis()}.${if (isPng) "png" else "jpg"}",
            mimeType = if (isPng) "image/png" else "image/jpeg",
            relativePath = "Pictures/Paperclip"
        )
    }

    suspend fun saveVideoToGallery(filePath: String): Boolean = saveToGallery(
        filePath = filePath,
        collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        displayName = "paperclip_video_${System.currentTimeMillis()}.mp4",
        mimeType = "video/mp4",
        relativePath = "Movies/Paperclip"
    )

    /** Copies [filePath] to Download/Paperclip. Downloads has no MediaStore collection before Android 10. */
    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun saveToDownloads(filePath: String, displayName: String, mimeType: String): Boolean = saveToGallery(
        filePath = filePath,
        collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
        displayName = displayName,
        mimeType = mimeType,
        relativePath = "${Environment.DIRECTORY_DOWNLOADS}/Paperclip"
    )

    private suspend fun saveToGallery(
        filePath: String,
        collection: Uri,
        displayName: String,
        mimeType: String,
        relativePath: String
    ): Boolean = withContext(Dispatchers.IO) {
        val srcFile = File(filePath)
        if (!srcFile.exists()) return@withContext false

        try {
            val resolver = context.contentResolver
            // minSdk 26 < Q: RELATIVE_PATH and IS_PENDING only exist from API 29
            val isQPlus = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (isQPlus) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(collection, values) ?: return@withContext false
            resolver.openOutputStream(uri)?.use { output ->
                srcFile.inputStream().use { it.copyTo(output) }
            }
            if (isQPlus) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Duration of an audio file in milliseconds, or null if Android can't read it: the format is
     * unsupported or the file is damaged.
     */
    fun audioDurationMs(filePath: String): Long? = try {
        MediaMetadataRetriever().run {
            try {
                setDataSource(filePath)
                // A file with no audio track (e.g. a renamed document) isn't playable either
                if (extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes") null
                else extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
            } finally {
                release()
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun getExtensionFromUri(uri: Uri): String {
        // The original name is the most reliable for audio: providers often report a generic or
        // unmapped type for .opus, .amr, .flac, .m4a…
        getDisplayName(uri)?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) }
            ?.let { return it }
        context.contentResolver.getType(uri)
            ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
        return uri.path?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() && '/' !in it } ?: "bin"
    }

    companion object {
        /** Private folder holding every captured or imported media file. */
        fun mediaDir(context: Context): File =
            File(context.filesDir, "media").apply { if (!exists()) mkdirs() }

        /**
         * Finds a media file from a stored path. Paths are absolute, but they differ between
         * devices (backup restore, P2P sync), so fall back to the same file name in [mediaDir].
         */
        fun resolveMediaFile(context: Context, path: String): File? {
            val cleanPath = path.removePrefix("file://").trim()
            val direct = File(cleanPath)
            if (direct.isFile && direct.length() > 0) return direct
            val byName = File(mediaDir(context), cleanPath.substringAfterLast('/'))
            return byName.takeIf { it.isFile && it.length() > 0 }
        }
    }
}
