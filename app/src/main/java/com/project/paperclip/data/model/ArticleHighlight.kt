package com.project.paperclip.data.model

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.util.UUID

/**
 * A highlight in the offline copy of a link's article, stored as JSON in
 * [ArchiveItem.highlightsJson] (which holds [PdfHighlight]s for a PDF). It is anchored by its
 * text: [start] is its offset in the article's plain text, and [prefix]/[suffix] are the text
 * around it, which find it again when the article was saved again and the offsets moved.
 *
 * Fields are nullable because Gson ignores Kotlin defaults: use the accessors below.
 */
data class ArticleHighlight(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val start: Int,
    val prefix: String? = null,
    val suffix: String? = null,
    private val color: HighlightColor? = HighlightColor.YELLOW,
    /** The user's annotation on this passage; null: none. */
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val highlightColor: HighlightColor get() = color ?: HighlightColor.YELLOW

    fun withColor(newColor: HighlightColor) = copy(color = newColor)

    companion object {
        /** Characters of context kept on each side of the highlighted text. */
        const val CONTEXT_LENGTH = 32

        // No HTML escaping: the JSON is searched with LIKE, an apostrophe must stay an apostrophe
        private val gson = GsonBuilder().disableHtmlEscaping().create()
        private val listType = object : TypeToken<List<ArticleHighlight>>() {}.type

        fun fromJson(json: String?): List<ArticleHighlight> {
            if (json.isNullOrEmpty()) return emptyList()
            return runCatching { gson.fromJson<List<ArticleHighlight>>(json, listType) }.getOrNull()
                .orEmpty()
                // Defensive: a list written by another version may lack the text
                .filter { !it.text.isNullOrEmpty() }
        }

        fun toJson(highlights: List<ArticleHighlight>): String? =
            highlights.takeIf { it.isNotEmpty() }?.let { gson.toJson(it) }

        /** In reading order. */
        fun sorted(highlights: List<ArticleHighlight>) = highlights.sortedBy { it.start }

        /** For the JavaScript in the reader: what it needs to find and paint each highlight. */
        fun toScriptJson(highlights: List<ArticleHighlight>): String =
            gson.toJson(highlights.map {
                mapOf(
                    "id" to it.id, "text" to it.text, "start" to it.start,
                    "prefix" to it.prefix.orEmpty(), "suffix" to it.suffix.orEmpty(),
                    "color" to String.format(java.util.Locale.ROOT, "#%06X", it.highlightColor.argb and 0xFFFFFF),
                    "note" to !it.note.isNullOrBlank()
                )
            })
    }
}
