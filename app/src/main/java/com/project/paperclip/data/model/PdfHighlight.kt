package com.project.paperclip.data.model

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.util.UUID

/** Highlighter colors: light enough to stay readable when multiplied over the text. */
enum class HighlightColor(val label: String, val argb: Long) {
    YELLOW("Giallo", 0xFFFFE94D),
    GREEN("Verde", 0xFFA5E887),
    BLUE("Azzurro", 0xFF8FD3FF),
    PINK("Rosa", 0xFFFFA3C8),
    ORANGE("Arancione", 0xFFFFC27A)
}

/** A box in page coordinates: PDF points, origin at the top-left of the page as displayed. */
data class PdfRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
}

/**
 * A highlight on a page of a PDF item, stored as JSON in [ArchiveItem.highlightsJson].
 * Either a text highlight ([text] and the boxes of its lines) or a freehand stroke drawn where
 * the page has no selectable text (scans, or Android older than 15).
 *
 * Fields are nullable because Gson ignores Kotlin defaults: use the accessors below.
 */
data class PdfHighlight(
    val id: String = UUID.randomUUID().toString(),
    /** Zero-based page index. */
    val page: Int,
    private val color: HighlightColor? = HighlightColor.YELLOW,
    /** Highlighted text; null for a freehand stroke. */
    val text: String? = null,
    private val rects: List<PdfRect>? = null,
    /** Freehand stroke as x0, y0, x1, y1, ... in page coordinates. */
    private val stroke: List<Float>? = null,
    val strokeWidth: Float = 0f,
    val createdAt: Long = System.currentTimeMillis()
) {
    val highlightColor: HighlightColor get() = color ?: HighlightColor.YELLOW
    val lineRects: List<PdfRect> get() = rects.orEmpty()
    val strokePoints: List<Float> get() = stroke.orEmpty()
    val isFreehand: Boolean get() = strokePoints.size >= 4

    /** Top of the highlight on its page, to sort highlights in reading order. */
    val top: Float get() = lineRects.minOfOrNull { it.top } ?: strokePoints.filterIndexed { i, _ -> i % 2 == 1 }.minOrNull() ?: 0f

    fun withColor(newColor: HighlightColor) = copy(color = newColor)

    /** Whether the page point ([x], [y]) falls on this highlight, with [tolerance] around strokes. */
    fun hitTest(x: Float, y: Float, tolerance: Float): Boolean {
        if (lineRects.any { it.contains(x, y) }) return true
        val reach = strokeWidth / 2 + tolerance
        val points = strokePoints
        var i = 0
        while (i + 1 < points.size) {
            val dx = points[i] - x
            val dy = points[i + 1] - y
            if (dx * dx + dy * dy <= reach * reach) return true
            i += 2
        }
        return false
    }

    companion object {
        fun textHighlight(page: Int, color: HighlightColor, text: String, rects: List<PdfRect>) =
            PdfHighlight(page = page, color = color, text = text, rects = rects)

        fun freehand(page: Int, color: HighlightColor, points: List<Float>, width: Float) =
            PdfHighlight(page = page, color = color, stroke = points, strokeWidth = width)

        // No HTML escaping: the JSON is searched with LIKE, an apostrophe must stay an apostrophe
        private val gson = GsonBuilder().disableHtmlEscaping().create()
        private val listType = object : TypeToken<List<PdfHighlight>>() {}.type

        fun fromJson(json: String?): List<PdfHighlight> {
            if (json.isNullOrEmpty()) return emptyList()
            return runCatching { gson.fromJson<List<PdfHighlight>>(json, listType) }.getOrNull().orEmpty()
        }

        fun toJson(highlights: List<PdfHighlight>): String? =
            highlights.takeIf { it.isNotEmpty() }?.let { gson.toJson(it) }

        /** Reading order: by page, then from the top of the page. */
        fun sorted(highlights: List<PdfHighlight>) =
            highlights.sortedWith(compareBy<PdfHighlight> { it.page }.thenBy { it.top })
    }
}
