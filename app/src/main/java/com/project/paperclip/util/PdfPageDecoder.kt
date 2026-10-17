package com.project.paperclip.util

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.drawable.toDrawable
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import coil.size.Scale
import coil.size.pxOrElse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Coil decoder that renders the first page of a PDF file, for thumbnails and previews.
 * Added per request with `decoderFactory(PdfPageDecoder.Factory())`, like the video frame decoder.
 */
class PdfPageDecoder(
    private val source: SourceResult,
    private val options: Options
) : Decoder {

    override suspend fun decode(): DecodeResult = runInterruptible(Dispatchers.IO) {
        val file = source.source.file().toFile()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                renderer.openPage(0).use { page ->
                    val (width, height) = targetSize(page.width, page.height)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    // Pages are transparent where nothing is drawn
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    DecodeResult(bitmap.toDrawable(options.context.resources), isSampled = true)
                }
            }
        }
    }

    /** Page size in pixels for the requested size, keeping the page proportions. */
    private fun targetSize(pageWidth: Int, pageHeight: Int): Pair<Int, Int> {
        val requestedWidth = options.size.width.pxOrElse { -1 }
        val requestedHeight = options.size.height.pxOrElse { -1 }
        val widthFactor = requestedWidth.toFloat() / pageWidth
        val heightFactor = requestedHeight.toFloat() / pageHeight
        var factor = when {
            requestedWidth > 0 && requestedHeight > 0 ->
                if (options.scale == Scale.FILL) max(widthFactor, heightFactor) else min(widthFactor, heightFactor)
            requestedWidth > 0 -> widthFactor
            requestedHeight > 0 -> heightFactor
            else -> DEFAULT_FACTOR
        }
        // Huge requests (or tiny pages) would allocate bitmaps of hundreds of MB
        factor = min(factor, MAX_SIDE_PX.toFloat() / max(pageWidth, pageHeight))
        return max(1, (pageWidth * factor).roundToInt()) to max(1, (pageHeight * factor).roundToInt())
    }

    /** Only added to requests for PDF items, so it doesn't check the MIME type (the file may lack the extension). */
    class Factory : Decoder.Factory {
        override fun create(result: SourceResult, options: Options, imageLoader: ImageLoader): Decoder =
            PdfPageDecoder(result, options)
    }

    private companion object {
        // PDF sizes are in points (1/72 inch): 2x gives a sharp page at ~144 dpi
        private const val DEFAULT_FACTOR = 2f
        private const val MAX_SIDE_PX = 2048
    }
}
