package com.project.paperclip.ui.pdf

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.project.paperclip.data.model.PdfRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Text picked by a drag on a page, with the boxes of its lines in page coordinates. */
internal data class PdfTextSelection(val text: String, val rects: List<PdfRect>)

/**
 * An open PDF. [PdfRenderer] allows a single open page at a time, so page access is serialized.
 * Page access and [close] run on the main thread (composition coroutines), so an access still
 * running when the screen closes releases the renderer itself once done.
 */
internal class PdfDocumentRenderer(file: File) {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try {
        PdfRenderer(fd)
    } catch (e: Exception) {
        fd.close()
        throw e
    }
    private val mutex = Mutex()
    private var closed = false
    private var released = false
    private val textPages = mutableMapOf<Int, Boolean>()

    /** Page sizes in points, read up front so the list can lay out pages before rendering them. */
    val pageSizes: List<IntSize> = List(renderer.pageCount) { index ->
        renderer.openPage(index).use { IntSize(it.width, it.height) }
    }

    /** PdfRenderer exposes the text of a page from Android 15. */
    val supportsTextSelection: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    suspend fun render(index: Int, widthPx: Int): Bitmap? = withPage(index) { page ->
        val heightPx = (widthPx.toFloat() * page.height / page.width).roundToInt().coerceAtLeast(1)
        Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply {
            // Pages are transparent where nothing is drawn
            eraseColor(android.graphics.Color.WHITE)
            page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    /** Whether the page has selectable text (false for scans, and before Android 15). */
    suspend fun hasText(index: Int): Boolean {
        if (!supportsTextSelection) return false
        textPages[index]?.let { return it }
        val hasText = withPage(index) { page -> pageHasText(page) } ?: false
        textPages[index] = hasText
        return hasText
    }

    /** Text between two points of the page, in page coordinates. */
    suspend fun selectText(index: Int, start: Offset, end: Offset): PdfTextSelection? {
        if (!supportsTextSelection) return null
        return withPage(index) { page -> selectOnPage(page, start, end) }
    }

    private suspend fun <T : Any> withPage(index: Int, block: (PdfRenderer.Page) -> T?): T? = mutex.withLock {
        if (closed) return@withLock null
        try {
            withContext(Dispatchers.IO) {
                runCatching { renderer.openPage(index).use(block) }
                    .onFailure { it.printStackTrace() }
                    .getOrNull()
            }
        } finally {
            if (closed) release()
        }
    }

    fun close() {
        closed = true
        if (mutex.tryLock()) {
            try {
                release()
            } finally {
                mutex.unlock()
            }
        }
    }

    private fun release() {
        if (released) return
        released = true
        renderer.close()
        fd.close()
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private fun pageHasText(page: PdfRenderer.Page): Boolean =
    page.textContents.any { it.text.isNotBlank() }

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private fun selectOnPage(page: PdfRenderer.Page, start: Offset, end: Offset): PdfTextSelection? {
    val selection = page.selectContent(start.toBoundary(), end.toBoundary()) ?: return null
    val contents = selection.selectedTextContents
    val text = contents.joinToString("\n") { it.text }.replace("\r\n", "\n").trim()
    val rects = contents.flatMap { it.bounds }
        .filter { it.width() > 0f && it.height() > 0f }
        .map { PdfRect(it.left, it.top, it.right, it.bottom) }
    if (text.isEmpty() || rects.isEmpty()) return null
    return PdfTextSelection(text, rects)
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private fun Offset.toBoundary() = SelectionBoundary(Point(x.roundToInt(), y.roundToInt()))
