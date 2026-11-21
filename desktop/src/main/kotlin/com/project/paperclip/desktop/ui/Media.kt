package com.project.paperclip.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.project.paperclip.desktop.DesktopStorage
import com.project.paperclip.desktop.backup.BackupArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.net.URL
import java.util.Collections
import kotlin.math.max
import kotlin.math.roundToInt

/** Media files of the archive, resolved like on the phone: by file name inside the media folder. */
object MediaFiles {
    /** The local file of a media path from any device; null for URLs or a missing file. */
    fun resolve(contentUrl: String?): File? {
        if (contentUrl.isNullOrBlank() || contentUrl.startsWith("http")) return null
        File(contentUrl).takeIf { it.isFile }?.let { return it }
        return BackupArchive.mediaFileName(contentUrl)?.let { File(DesktopStorage.mediaDir, it) }?.takeIf { it.isFile }
    }

    /** Opens [file] with the app Windows associates with it (photos, audio, video, PDF). */
    suspend fun openWithSystem(file: File): Boolean = withContext(Dispatchers.IO) {
        runCatching { Desktop.getDesktop().open(file) }.isSuccess
    }

    /** Opens [url] in the default browser. */
    suspend fun browse(url: String): Boolean = withContext(Dispatchers.IO) {
        val clean = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        runCatching { Desktop.getDesktop().browse(URI(clean)) }.isSuccess
    }

    /** Shows [file] selected in Explorer. */
    suspend fun reveal(file: File): Boolean = withContext(Dispatchers.IO) {
        runCatching { ProcessBuilder("explorer.exe", "/select,", file.absolutePath).start() }.isSuccess
    }
}

/**
 * Decodes images scaled down to what is shown, turned upright from their EXIF orientation
 * (phone photos are often stored sideways with an orientation tag). Results are cached.
 */
object ImageLoader {
    private const val CACHE_SIZE = 120

    private val cache: MutableMap<String, ImageBitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap>(CACHE_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>) = size > CACHE_SIZE
        }
    )

    suspend fun load(source: String, maxSide: Int): ImageBitmap? {
        val key = "$source@$maxSide"
        cache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = if (source.startsWith("http")) {
                    URL(source).openConnection().apply {
                        connectTimeout = 5000
                        readTimeout = 10000
                        setRequestProperty("User-Agent", "Mozilla/5.0 Paperclip")
                    }.getInputStream().use { it.readBytes() }
                } else {
                    (MediaFiles.resolve(source) ?: return@runCatching null).readBytes()
                }
                decode(bytes, maxSide)
            }.getOrNull()?.also { cache[key] = it }
        }
    }

    private fun decode(bytes: ByteArray, maxSide: Int): ImageBitmap {
        val origin = runCatching { Codec.makeFromData(Data.makeFromBytes(bytes)).encodedOrigin }.getOrDefault(EncodedOrigin.TOP_LEFT)
        val image = SkiaImage.makeFromEncoded(bytes)
        val turned = origin == EncodedOrigin.RIGHT_TOP || origin == EncodedOrigin.LEFT_BOTTOM
        val srcW = if (turned) image.height else image.width
        val srcH = if (turned) image.width else image.height
        val scale = minOf(1f, maxSide.toFloat() / max(srcW, srcH))
        val w = max(1, (srcW * scale).roundToInt())
        val h = max(1, (srcH * scale).roundToInt())
        val surface = Surface.makeRasterN32Premul(w, h)
        val canvas = surface.canvas
        // Rotate around the target's center, then draw the source in its unrotated size
        canvas.translate(w / 2f, h / 2f)
        when (origin) {
            EncodedOrigin.RIGHT_TOP -> canvas.rotate(90f)
            EncodedOrigin.BOTTOM_RIGHT -> canvas.rotate(180f)
            EncodedOrigin.LEFT_BOTTOM -> canvas.rotate(270f)
            else -> {}
        }
        val drawW = if (turned) h else w
        val drawH = if (turned) w else h
        canvas.drawImageRect(image, Rect.makeXYWH(-drawW / 2f, -drawH / 2f, drawW.toFloat(), drawH.toFloat()))
        return surface.makeImageSnapshot().toComposeImageBitmap()
    }
}

/** An image of the archive (media path) or of the web (URL); nothing while loading or on error. */
@Composable
fun ArchiveImage(
    source: String,
    maxSide: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val bitmap by produceState<ImageBitmap?>(null, source, maxSide) { value = ImageLoader.load(source, maxSide) }
    bitmap?.let { Image(bitmap = it, contentDescription = null, contentScale = contentScale, modifier = modifier) }
}
