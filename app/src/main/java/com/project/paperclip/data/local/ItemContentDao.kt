package com.project.paperclip.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemContent
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemContentDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(content: ItemContent)

    @Query("SELECT * FROM item_content WHERE itemId = :itemId")
    suspend fun get(itemId: Long): ItemContent?

    @Query("SELECT * FROM item_content WHERE itemId = :itemId")
    fun getFlow(itemId: Long): Flow<ItemContent?>

    /** Successful extractions only: what backups and P2P sync carry. */
    @Query("SELECT * FROM item_content WHERE indexedAt IS NOT NULL")
    suspend fun getAllIndexed(): List<ItemContent>

    /**
     * Next item of [types] whose content hasn't been extracted from its current file or URL.
     * A failed attempt is retried after [retryBefore], at most [maxAttempts] times.
     */
    @Query("""
        SELECT a.* FROM archive_items a
        LEFT JOIN item_content c ON c.itemId = a.id
        WHERE a.deletedAt IS NULL
        AND a.itemType IN (:types)
        AND a.contentUrl IS NOT NULL AND a.contentUrl != ''
        AND (
            c.itemId IS NULL
            OR c.sourceKey != a.contentUrl
            OR (c.indexedAt IS NULL AND c.attempts < :maxAttempts AND c.attemptedAt < :retryBefore)
        )
        ORDER BY a.createdAt DESC
        LIMIT 1
    """)
    suspend fun nextToIndex(types: List<String>, maxAttempts: Int, retryBefore: Long): ArchiveItem?
}
