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

    /** Items with a reminder set, to (re)schedule their alarms. */
    @Query("SELECT * FROM archive_items WHERE reminderMinutes IS NOT NULL")
    suspend fun getItemsWithReminder(): List<ArchiveItem>

    /** Every item, archived ones included: used by backup and P2P sync. */
    @Query("SELECT * FROM archive_items")
    suspend fun getAllItems(): List<ArchiveItem>

    /** Pinned items still in the feed, in feed order: for the home screen widget. */
    @Query("SELECT * FROM archive_items WHERE isPinned = 1 AND isArchived = 0 ORDER BY createdAt DESC")
    suspend fun getPinnedItems(): List<ArchiveItem>

    /** Newest feed items that aren't pinned: the widget's second section. */
    @Query("SELECT * FROM archive_items WHERE isPinned = 0 AND isArchived = 0 ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getRecentUnpinnedItems(limit: Int): List<ArchiveItem>

    @Transaction
    @Query("SELECT * FROM archive_items WHERE isArchived = 1 ORDER BY updatedAt DESC")
    fun getArchivedItemsWithDetailsFlow(): Flow<List<ArchiveItemWithDetails>>

    @Transaction
    @Query("""
        SELECT * FROM archive_items 
        WHERE isArchived = 0 
        AND (:type IS NULL OR itemType = :type)
        AND (:folderId IS NULL OR folderId = :folderId)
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
            highlightsJson LIKE '%' || :query || '%'
        )
        ORDER BY isPinned DESC, createdAt DESC
    """)
    fun getFilteredItemsFlow(
        type: ItemType?,
        folderId: Long?,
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

    @Query("UPDATE archive_items SET isArchived = :archived, updatedAt = :updatedAt WHERE id IN (:itemIds)")
    suspend fun setArchivedForItems(itemIds: List<Long>, archived: Boolean, updatedAt: Long): Int

    @Query("DELETE FROM item_tag_cross_ref WHERE tagId = :tagId AND itemId IN (:itemIds)")
    suspend fun removeTagFromItems(itemIds: List<Long>, tagId: Long): Int

    /** Marks items as modified, so P2P sync treats a tag change as the newest version. */
    @Query("UPDATE archive_items SET updatedAt = :updatedAt WHERE id IN (:itemIds)")
    suspend fun touchItems(itemIds: List<Long>, updatedAt: Long): Int
}
