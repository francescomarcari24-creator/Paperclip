package com.project.paperclip.desktop.reader

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.project.paperclip.data.model.PdfRect
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * A PDF of the archive: page sizes, pages rendered as images and the characters of each page
 * with their boxes, in page points from the top-left like the phone's [PdfRect]s.
 * PDFBox is not thread safe: every call is synchronized.
 */
class PdfFile(file: File) : Closeable {
    private val document: PDDocument = Loader.loadPDF(file)
    private val renderer = PDFRenderer(document)
    private val chars = ConcurrentHashMap<Int, List<PageChar>>()

    /** One character on a page, in reading order, with its box. */
    data class PageChar(val text: String, val box: PdfRect)

    val pageCount: Int get() = document.numberOfPages

    /** Width and height of [page] in points, as displayed (rotation applied). */
    @Synchronized
    fun pageSize(page: Int): Pair<Float, Float> {
        val p = document.getPage(page)
        val box = p.cropBox
        return if (p.rotation % 180 != 0) box.height to box.width else box.width to box.height
    }

    /** [page] drawn [scale] pixels per point. */
    @Synchronized
    fun render(page: Int, scale: Float): ImageBitmap =
        renderer.renderImage(page, scale, ImageType.RGB).toComposeImageBitmap()

    /** The characters of [page] in reading order; empty for a scan without text. */
    fun characters(page: Int): List<PageChar> = chars.getOrPut(page) {
        synchronized(this) {
            val found = mutableListOf<PageChar>()
            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String, positions: MutableList<TextPosition>) {
                    positions.forEach { tp ->
                        val height = tp.heightDir.takeIf { it > 0 } ?: tp.fontSizeInPt
                        found += PageChar(
                            tp.unicode,
                            PdfRect(tp.xDirAdj, tp.yDirAdj - height, tp.xDirAdj + tp.widthDirAdj, tp.yDirAdj + height * 0.2f)
                        )
                    }
                    // A space between words, so the highlighted text reads right
                    found += PageChar(" ", PdfRect(0f, 0f, 0f, 0f))
                }
            }
            stripper.sortByPosition = true
            stripper.startPage = page + 1
            stripper.endPage = page + 1
            runCatching { stripper.getText(document) }
            found.toList()
        }
    }

    /** Index of the character of [page] nearest to the point ([x], [y]), or -1. */
    fun nearestChar(page: Int, x: Float, y: Float): Int {
        val list = characters(page)
        var best = -1
        var bestDistance = Float.MAX_VALUE
        list.forEachIndexed { i, c ->
            if (c.box.right <= c.box.left) return@forEachIndexed
            val dx = when { x < c.box.left -> c.box.left - x; x > c.box.right -> x - c.box.right; else -> 0f }
            val dy = when { y < c.box.top -> c.box.top - y; y > c.box.bottom -> y - c.box.bottom; else -> 0f }
            val d = dx * 3 + dy * 10 // lines matter more than columns
            if (d < bestDistance) {
                best = i
                bestDistance = d
            }
        }
        return best
    }

    /** Text and one box per line of the characters [from]..[to] of [page]. */
    fun selection(page: Int, from: Int, to: Int): Pair<String, List<PdfRect>>? {
        val list = characters(page)
        if (list.isEmpty()) return null
        val range = minOf(from, to).coerceAtLeast(0)..maxOf(from, to).coerceAtMost(list.lastIndex)
        val picked = range.map { list[it] }
        val text = picked.joinToString("") { it.text }.replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) return null
        val rects = mutableListOf<PdfRect>()
        picked.filter { it.box.right > it.box.left }.forEach { c ->
            val lastRect = rects.lastOrNull()
            if (lastRect != null && abs(lastRect.top - c.box.top) < (c.box.bottom - c.box.top) * 0.5f && c.box.left >= lastRect.left - 1) {
                rects[rects.lastIndex] = PdfRect(lastRect.left, minOf(lastRect.top, c.box.top), maxOf(lastRect.right, c.box.right), maxOf(lastRect.bottom, c.box.bottom))
            } else {
                rects += c.box
            }
        }
        return text to rects
    }

    @Synchronized
    override fun close() = document.close()
}
