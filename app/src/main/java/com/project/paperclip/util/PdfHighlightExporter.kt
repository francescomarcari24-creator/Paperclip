package com.project.paperclip.util

import android.content.Context
import com.project.paperclip.data.model.PdfHighlight
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

/**
 * Writes a copy of a PDF with its highlights as real annotations (Highlight for text, Ink for
 * freehand strokes): the text stays selectable and other readers can edit or remove them.
 */
object PdfHighlightExporter {

    private const val AUTHOR = "Paperclip"
    // Text highlights are drawn with a multiply blend, like a marker; strokes need transparency
    private const val INK_OPACITY = 0.45f

    /** Folder in the cache shared through the FileProvider (`exports/` in file_paths.xml). */
    fun exportDir(context: Context): File =
        File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }

    suspend fun export(context: Context, source: File, highlights: List<PdfHighlight>, output: File) =
        withContext(Dispatchers.IO) {
            PDFBoxResourceLoader.init(context.applicationContext)
            PDDocument.load(source).use { document ->
                // Owner-password PDFs open without a password but can't be saved encrypted
                document.isAllSecurityToBeRemoved = true
                highlights.groupBy { it.page }.forEach { (pageIndex, pageHighlights) ->
                    if (pageIndex !in 0 until document.numberOfPages) return@forEach
                    val page = document.getPage(pageIndex)
                    val transform = PageTransform(page.cropBox, page.rotation)
                    val annotations = page.annotations.toMutableList<PDAnnotation>()
                    PdfHighlight.sorted(pageHighlights).forEach { highlight ->
                        val annotation = if (highlight.isFreehand) {
                            inkAnnotation(highlight, transform)
                        } else {
                            highlightAnnotation(highlight, transform)
                        } ?: return@forEach
                        annotation.constructAppearances(document)
                        annotations += annotation
                    }
                    page.annotations = annotations
                }
                document.save(output)
            }
        }

    private fun highlightAnnotation(highlight: PdfHighlight, transform: PageTransform): PDAnnotationMarkup? {
        val rects = highlight.lineRects.takeIf { it.isNotEmpty() } ?: return null
        val quadPoints = FloatArray(rects.size * 8)
        rects.forEachIndexed { i, rect ->
            // Order expected by readers: upper-left, upper-right, lower-left, lower-right
            val corners = listOf(
                rect.left to rect.top, rect.right to rect.top,
                rect.left to rect.bottom, rect.right to rect.bottom
            )
            corners.forEachIndexed { c, (x, y) ->
                val (px, py) = transform.toPdf(x, y)
                quadPoints[i * 8 + c * 2] = px
                quadPoints[i * 8 + c * 2 + 1] = py
            }
        }
        return PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT).apply {
            setQuadPoints(quadPoints)
            rectangle = boundingBox(quadPoints, padding = 1f)
            contents = highlight.text
            constantOpacity = 1f
            applyCommon(highlight)
        }
    }

    private fun inkAnnotation(highlight: PdfHighlight, transform: PageTransform): PDAnnotationMarkup {
        val source = highlight.strokePoints
        val points = FloatArray(source.size)
        for (i in 0 until source.size / 2) {
            val (px, py) = transform.toPdf(source[i * 2], source[i * 2 + 1])
            points[i * 2] = px
            points[i * 2 + 1] = py
        }
        return PDAnnotationMarkup().apply {
            cosObject.setName(COSName.SUBTYPE, PDAnnotationMarkup.SUB_TYPE_INK)
            inkList = arrayOf(points)
            borderStyle = PDBorderStyleDictionary().apply { width = highlight.strokeWidth }
            rectangle = boundingBox(points, padding = highlight.strokeWidth)
            constantOpacity = INK_OPACITY
            applyCommon(highlight)
        }
    }

    private fun PDAnnotationMarkup.applyCommon(highlight: PdfHighlight) {
        val argb = highlight.highlightColor.argb
        color = PDColor(
            floatArrayOf(
                ((argb shr 16) and 0xFF) / 255f,
                ((argb shr 8) and 0xFF) / 255f,
                (argb and 0xFF) / 255f
            ),
            PDDeviceRGB.INSTANCE
        )
        titlePopup = AUTHOR
        annotationName = highlight.id
        isPrinted = true
        val created = Calendar.getInstance().apply { timeInMillis = highlight.createdAt }
        creationDate = created
        setModifiedDate(created)
    }

    /** Rectangle around x, y pairs, grown by [padding] on every side. */
    private fun boundingBox(points: FloatArray, padding: Float): PDRectangle {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (i in 0 until points.size / 2) {
            minX = minOf(minX, points[i * 2])
            maxX = maxOf(maxX, points[i * 2])
            minY = minOf(minY, points[i * 2 + 1])
            maxY = maxOf(maxY, points[i * 2 + 1])
        }
        return PDRectangle(minX - padding, minY - padding, maxX - minX + padding * 2, maxY - minY + padding * 2)
    }

    /**
     * From the coordinates of PdfRenderer (points, origin top-left of the crop box as displayed,
     * i.e. after the page rotation) to PDF user space (origin bottom-left, unrotated).
     */
    private class PageTransform(private val cropBox: PDRectangle, rotation: Int) {
        private val rotation = ((rotation % 360) + 360) % 360

        fun toPdf(x: Float, y: Float): Pair<Float, Float> {
            val width = cropBox.width
            val height = cropBox.height
            val (u, v) = when (rotation) {
                90 -> y to x
                180 -> (width - x) to y
                270 -> (width - y) to (height - x)
                else -> x to (height - y)
            }
            return (cropBox.lowerLeftX + u) to (cropBox.lowerLeftY + v)
        }
    }
}
