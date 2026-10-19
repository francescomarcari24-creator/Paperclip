package com.project.paperclip.data.repository

import androidx.room.withTransaction
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.util.LinkUrls
import kotlinx.coroutines.flow.Flow

class ArchiveRepository(
    private val database: PaperclipDatabase
) {
    private val archiveDao = database.archiveDao()
    private val folderDao = database.folderDao()
    private val tagDao = database.tagDao()
    private val contentDao = database.itemContentDao()

    /** [folderIds]: items in any of them (a folder and its subfolders); empty: any folder. */
    fun getFilteredItemsFlow(
        type: ItemType? = null,
        folderIds: Set<Long> = emptySet(),
        query: String? = null,
        tagIds: Set<Long> = emptySet()
    ): Flow<List<ArchiveItemWithDetails>> {
        // Items must carry every selected tag
        return archiveDao.getFilteredItemsFlow(type, folderIds.toList(), folderIds.size, query, tagIds.toList(), tagIds.size)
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

    /** Deletes the item for good; its tag links and extracted content go with it (cascade). */
    suspend fun deleteItem(item: ArchiveItem) {
        archiveDao.deleteItem(item)
    }

    // Trash: deleting an item moves it here first, for ArchiveItem.TRASH_DAYS

    fun getHighlightedItemsFlow(): Flow<List<ArchiveItem>> = archiveDao.getHighlightedItemsFlow()

    fun getActiveItemsFlow(): Flow<List<ArchiveItem>> = archiveDao.getActiveItemsFlow()

    /** Every item, archived and trashed ones included. */
    suspend fun getAllItems(): List<ArchiveItem> = archiveDao.getAllItems()

    suspend fun getAllFolderIds(): Set<Long> = folderDao.getAllFolders().map { it.id }.toSet()

    suspend fun getAllTagIds(): Set<Long> = tagDao.getAllTags().map { it.id }.toSet()

    /** Saved links outside the trash. */
    suspend fun getLinkItems(): List<ArchiveItem> = archiveDao.getLinkItems()

    /** Addresses of the saved links outside the trash. */
    suspend fun getLinkUrls(): List<String> = archiveDao.getLinkItems().mapNotNull { it.contentUrl }

    fun getTrashedItemsFlow(): Flow<List<ArchiveItemWithDetails>> = archiveDao.getTrashedItemsWithDetailsFlow()

    /** Moves the items to the trash, or out of it ([trashed] false). */
    suspend fun setItemsTrashed(itemIds: Collection<Long>, trashed: Boolean) {
        if (itemIds.isEmpty()) return
        val now = System.currentTimeMillis()
        archiveDao.setDeletedForItems(itemIds.toList(), if (trashed) now else null, now)
    }

    suspend fun getTrashedBefore(cutoff: Long): List<ArchiveItem> = archiveDao.getTrashedBefore(cutoff)

    // Extracted content (ContentIndexer)

    fun getItemContentFlow(itemId: Long): Flow<ItemContent?> = contentDao.getFlow(itemId)

    suspend fun saveItemContent(content: ItemContent) = contentDao.upsert(content)

    /** A saved link (outside the trash) to the same page as [url], other than the item [excludeId]. */
    suspend fun findLinkDuplicate(url: String?, excludeId: Long = 0): ArchiveItem? {
        val key = LinkUrls.normalize(url) ?: return null
        return archiveDao.getLinkItems().firstOrNull { it.id != excludeId && LinkUrls.normalize(it.contentUrl) == key }
    }

    // Bulk operations on a multi-selection

    /** Moves the items to [folderId] (null: no folder). */
    suspend fun moveItemsToFolder(itemIds: Collection<Long>, folderId: Long?) {
        if (itemIds.isEmpty()) return
        archiveDao.setFolderForItems(itemIds.toList(), folderId, System.currentTimeMillis())
    }

    /** Deletes the items for good in one transaction; their tag links go with them (cascade). */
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

    /** Deletes the folder: its subfolders and items move up into its parent (or out of any folder). */
    suspend fun deleteFolder(folder: Folder) {
        database.withTransaction {
            folderDao.reparentChildren(folder.id, folder.parentId)
            archiveDao.moveFolderItems(folder.id, folder.parentId, System.currentTimeMillis())
            folderDao.deleteFolder(folder)
        }
    }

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
