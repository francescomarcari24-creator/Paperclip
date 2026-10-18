package com.project.paperclip.data.repository

import androidx.room.withTransaction
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import kotlinx.coroutines.flow.Flow

class ArchiveRepository(
    private val database: PaperclipDatabase
) {
    private val archiveDao = database.archiveDao()
    private val folderDao = database.folderDao()
    private val tagDao = database.tagDao()

    fun getFilteredItemsFlow(
        type: ItemType? = null,
        folderId: Long? = null,
        query: String? = null,
        tagIds: Set<Long> = emptySet()
    ): Flow<List<ArchiveItemWithDetails>> {
        // Items must carry every selected tag
        return archiveDao.getFilteredItemsFlow(type, folderId, query, tagIds.toList(), tagIds.size)
    }

    fun getArchivedItemsFlow(): Flow<List<ArchiveItemWithDetails>> {
        return archiveDao.getArchivedItemsWithDetailsFlow()
    }

    fun getItemWithDetailsFlow(id: Long): Flow<ArchiveItemWithDetails?> {
        return archiveDao.getItemWithDetailsFlow(id)
    }

    suspend fun getItemWithDetailsById(id: Long): ArchiveItemWithDetails? {
        return archiveDao.getItemWithDetailsById(id)
    }

    suspend fun getItemsWithReminder(): List<ArchiveItem> = archiveDao.getItemsWithReminder()

    suspend fun getPinnedItems(): List<ArchiveItem> = archiveDao.getPinnedItems()

    suspend fun getRecentUnpinnedItems(limit: Int): List<ArchiveItem> = archiveDao.getRecentUnpinnedItems(limit)

    suspend fun saveItemWithTags(item: ArchiveItem, tagIds: List<Long>): Long {
        return database.withTransaction {
            val itemId = if (item.id == 0L) {
                archiveDao.insertItem(item)
            } else {
                archiveDao.updateItem(item)
                item.id
            }
            archiveDao.clearTagsForItem(itemId)
            tagIds.forEach { tagId ->
                archiveDao.insertItemTagCrossRef(ItemTagCrossRef(itemId = itemId, tagId = tagId))
            }
            itemId
        }
    }

    /** Updates the item's own fields, leaving its tags untouched. */
    suspend fun updateItem(item: ArchiveItem) {
        archiveDao.updateItem(item.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteItem(item: ArchiveItem) {
        archiveDao.deleteItem(item)
    }

    // Bulk operations on a multi-selection

    /** Moves the items to [folderId] (null: no folder). */
    suspend fun moveItemsToFolder(itemIds: Collection<Long>, folderId: Long?) {
        if (itemIds.isEmpty()) return
        archiveDao.setFolderForItems(itemIds.toList(), folderId, System.currentTimeMillis())
    }

    /** Deletes the items in one transaction; their tag links go with them (cascade). */
    suspend fun deleteItems(items: List<ArchiveItem>) {
        if (items.isEmpty()) return
        archiveDao.deleteItems(items)
    }

    suspend fun setItemsArchived(itemIds: Collection<Long>, archived: Boolean) {
        if (itemIds.isEmpty()) return
        archiveDao.setArchivedForItems(itemIds.toList(), archived, System.currentTimeMillis())
    }

    suspend fun addTagToItems(itemIds: Collection<Long>, tagId: Long) {
        if (itemIds.isEmpty()) return
        database.withTransaction {
            itemIds.forEach { archiveDao.insertItemTagCrossRef(ItemTagCrossRef(itemId = it, tagId = tagId)) }
            archiveDao.touchItems(itemIds.toList(), System.currentTimeMillis())
        }
    }

    suspend fun removeTagFromItems(itemIds: Collection<Long>, tagId: Long) {
        if (itemIds.isEmpty()) return
        database.withTransaction {
            archiveDao.removeTagFromItems(itemIds.toList(), tagId)
            archiveDao.touchItems(itemIds.toList(), System.currentTimeMillis())
        }
    }

    // Folder operations
    fun getAllFoldersFlow(): Flow<List<Folder>> = folderDao.getAllFoldersFlow()

    suspend fun saveFolder(folder: Folder): Long {
        return if (folder.id == 0L) {
            folderDao.insertFolder(folder)
        } else {
            folderDao.updateFolder(folder)
            folder.id
        }
    }

    suspend fun deleteFolder(folder: Folder) = folderDao.deleteFolder(folder)

    // Tag operations
    fun getAllTagsFlow(): Flow<List<Tag>> = tagDao.getAllTagsFlow()

    suspend fun saveTag(tag: Tag): Long {
        return if (tag.id == 0L) {
            tagDao.insertTag(tag)
        } else {
            tagDao.updateTag(tag)
            tag.id
        }
    }

    suspend fun deleteTag(tag: Tag) = tagDao.deleteTag(tag)
}
