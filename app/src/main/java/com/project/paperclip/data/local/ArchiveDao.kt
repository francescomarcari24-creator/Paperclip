package com.project.paperclip.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import kotlinx.coroutines.flow.Flow

@Dao
interface ArchiveDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: ArchiveItem): Long

    @Update
    suspend fun updateItem(item: ArchiveItem): Int

    @Delete
    suspend fun deleteItem(item: ArchiveItem): Int

    @Delete
    suspend fun deleteItems(items: List<ArchiveItem>): Int

    @Transaction
    @Query("SELECT * FROM archive_items WHERE id = :id")
    suspend fun getItemWithDetailsById(id: Long): ArchiveItemWithDetails?

    @Transaction
    @Query("SELECT * FROM archive_items WHERE id = :id")
    fun getItemWithDetailsFlow(id: Long): Flow<ArchiveItemWithDetails?>

    /** Items with a reminder set, to (re)schedule their alarms. Items in the trash have none. */
    @Query("SELECT * FROM archive_items WHERE reminderMinutes IS NOT NULL AND deletedAt IS NULL")
    suspend fun getItemsWithReminder(): List<ArchiveItem>

    /** Every item, archived and trashed ones included: used by backup and P2P sync. */
    @Query("SELECT * FROM archive_items")
    suspend fun getAllItems(): List<ArchiveItem>

    /** Pinned items still in the feed, in feed order: for the home screen widget. */
    @Query("SELECT * FROM archive_items WHERE isPinned = 1 AND isArchived = 0 AND deletedAt IS NULL AND isPrivate = 0 ORDER BY createdAt DESC")
    suspend fun getPinnedItems(): List<ArchiveItem>

    /** Newest feed items that aren't pinned: the widget's second section. */
    @Query("SELECT * FROM archive_items WHERE isPinned = 0 AND isArchived = 0 AND deletedAt IS NULL AND isPrivate = 0 ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getRecentUnpinnedItems(limit: Int): List<ArchiveItem>

    /** Saved links outside the trash: to warn about a link saved twice. */
    @Query("SELECT * FROM archive_items WHERE itemType = 'LINK' AND deletedAt IS NULL")
    suspend fun getLinkItems(): List<ArchiveItem>

    @Transaction
    @Query("SELECT * FROM archive_items WHERE isArchived = 1 AND deletedAt IS NULL ORDER BY updatedAt DESC")
    fun getArchivedItemsWithDetailsFlow(): Flow<List<ArchiveItemWithDetails>>

    @Transaction
    @Query("SELECT * FROM archive_items WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun getTrashedItemsWithDetailsFlow(): Flow<List<ArchiveItemWithDetails>>

    /** Items outside the trash, archived ones included: the candidates of "Riscopri". */
    @Query("SELECT * FROM archive_items WHERE deletedAt IS NULL")
    fun getActiveItemsFlow(): Flow<List<ArchiveItem>>

    /** Links and PDFs with highlights, outside the trash: for the "Evidenziazioni" screen. */
    @Query("SELECT * FROM archive_items WHERE highlightsJson IS NOT NULL AND deletedAt IS NULL ORDER BY updatedAt DESC")
    fun getHighlightedItemsFlow(): Flow<List<ArchiveItem>>

    /** Items in the trash since before [cutoff]: due for deletion. */
    @Query("SELECT * FROM archive_items WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun getTrashedBefore(cutoff: Long): List<ArchiveItem>

    @Query("UPDATE archive_items SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE id IN (:itemIds)")
    suspend fun setDeletedForItems(itemIds: List<Long>, deletedAt: Long?, updatedAt: Long): Int

    @Transaction
    @Query("""
        SELECT * FROM archive_items
        WHERE isArchived = 0 AND deletedAt IS NULL
        AND (:type IS NULL OR itemType = :type)
        AND (:folderCount = 0 OR folderId IN (:folderIds))
        AND (
            :tagCount = 0 OR id IN (
                SELECT itemId FROM item_tag_cross_ref
                WHERE tagId IN (:tagIds)
                GROUP BY itemId
                HAVING COUNT(DISTINCT tagId) = :tagCount
            )
        )
        AND (
            :query IS NULL OR :query = '' OR 
            title LIKE '%' || :query || '%' OR 
            description LIKE '%' || :query || '%' OR
            checklistJson LIKE '%' || :query || '%' OR
            highlightsJson LIKE '%' || :query || '%' OR
            (itemType = 'LINK' AND contentUrl LIKE '%' || :query || '%') OR
            id IN (SELECT itemId FROM item_content WHERE text LIKE '%' || :query || '%')
        )
        ORDER BY isPinned DESC, createdAt DESC
    """)
    // The search also matches a link's URL and the text ContentIndexer extracted from PDFs,
    // photos (OCR) and saved articles
    fun getFilteredItemsFlow(
        type: ItemType?,
        folderIds: List<Long>,
        folderCount: Int,
        query: String?,
        tagIds: List<Long>,
        tagCount: Int
    ): Flow<List<ArchiveItemWithDetails>>

    @Query("SELECT * FROM item_tag_cross_ref")
    suspend fun getAllCrossRefs(): List<ItemTagCrossRef>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItemTagCrossRef(crossRef: ItemTagCrossRef): Long

    @Query("DELETE FROM item_tag_cross_ref WHERE itemId = :itemId")
    suspend fun clearTagsForItem(itemId: Long): Int

    @Query("UPDATE archive_items SET folderId = :folderId, updatedAt = :updatedAt WHERE id IN (:itemIds)")
    suspend fun setFolderForItems(itemIds: List<Long>, folderId: Long?, updatedAt: Long): Int

    /** Moves every item of folder [fromId] into [toId] (null: no folder). */
    @Query("UPDATE archive_items SET folderId = :toId, updatedAt = :updatedAt WHERE folderId = :fromId")
    suspend fun moveFolderItems(fromId: Long, toId: Long?, updatedAt: Long): Int

    @Query("UPDATE archive_items SET isArchived = :archived, updatedAt = :updatedAt WHERE id IN (:itemIds)")
    suspend fun setArchivedForItems(itemIds: List<Long>, archived: Boolean, updatedAt: Long): Int

    @Query("DELETE FROM item_tag_cross_ref WHERE tagId = :tagId AND itemId IN (:itemIds)")
    suspend fun removeTagFromItems(itemIds: List<Long>, tagId: Long): Int

    /** Marks items as modified, so P2P sync treats a tag change as the newest version. */
    @Query("UPDATE archive_items SET updatedAt = :updatedAt WHERE id IN (:itemIds)")
    suspend fun touchItems(itemIds: List<Long>, updatedAt: Long): Int
}
