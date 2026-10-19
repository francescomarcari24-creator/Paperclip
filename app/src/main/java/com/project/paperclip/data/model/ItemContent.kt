package com.project.paperclip.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * What `ContentIndexer` extracted from an item's content: the searchable text of a PDF, of a
 * photo (OCR) or of a link's article, and the offline copy of the article.
 *
 * Kept out of [ArchiveItem] on purpose: feed queries load every item row, and an article can be
 * hundreds of KB.
 */
@Entity(
    tableName = "item_content",
    foreignKeys = [
        ForeignKey(
            entity = ArchiveItem::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ItemContent(
    @PrimaryKey
    val itemId: Long,
    /** The item's contentUrl this was built from: a changed URL or file makes it stale. */
    val sourceKey: String,
    /** Plain text matched by the search. */
    val text: String? = null,
    /** Offline copy of a link: a `ReaderMode.Article` as JSON. */
    val articleJson: String? = null,
    /** When extraction succeeded (even with nothing found); null: the last attempt failed. */
    val indexedAt: Long? = null,
    /** Failed attempts for [sourceKey]; extraction stops retrying after a few. */
    val attempts: Int = 0,
    val attemptedAt: Long = 0
)
