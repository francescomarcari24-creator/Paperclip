package com.project.paperclip.desktop.data

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.backup.BackupArchive
import com.project.paperclip.util.LinkUrls
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * The desktop counterpart of the phone's `ArchiveRepository` (which needs the Android
 * `PaperclipDatabase`): the same operations with the same rules, on [DesktopDatabase].
 * Every change sets `updatedAt`, which sync uses to pick the newer copy; `createdAt` never
 * changes, because sync matches items on title and createdAt.
 */
class DesktopRepository(
    private val database: DesktopDatabase,
    private val mediaDir: File,
    /** Told about items deleted for good, so the sync deletes them on the other devices too. */
    private val onDeletedForever: (List<ArchiveItem>) -> Unit = {},
) {
    private val archiveDao = database.archiveDao()
    private val folderDao = database.folderDao()
    private val tagDao = database.tagDao()
    private val contentDao = database.itemContentDao()

    /** [folderIds]: items in any of them (a folder and its subfolders); empty: any folder. */
    fun filteredItems(type: ItemType?, folderIds: Set<Long>, query: String?, tagIds: Set<Long>): Flow<List<ArchiveItemWithDetails>> =
        archiveDao.getFilteredItemsFlow(type, folderIds.toList(), folderIds.size, query, tagIds.toList(), tagIds.size)

    fun archivedItems(): Flow<List<ArchiveItemWithDetails>> = archiveDao.getArchivedItemsWithDetailsFlow()

    fun trashedItems(): Flow<List<ArchiveItemWithDetails>> = archiveDao.getTrashedItemsWithDetailsFlow()

    fun item(id: Long): Flow<ArchiveItemWithDetails?> = archiveDao.getItemWithDetailsFlow(id)

    fun content(itemId: Long): Flow<ItemContent?> = contentDao.getFlow(itemId)

    /** Items outside the trash, archived ones included (Riscopri picks among them). */
    fun activeItems(): Flow<List<ArchiveItem>> = archiveDao.getActiveItemsFlow()

    /** Every item, archived and trashed ones included. */
    suspend fun allItems(): List<ArchiveItem> = archiveDao.getAllItems()

    /** Saved links outside the trash. */
    suspend fun linkItems(): List<ArchiveItem> = archiveDao.getLinkItems()

    /** Addresses of the saved links outside the trash. */
    suspend fun linkUrls(): List<String> = archiveDao.getLinkItems().mapNotNull { it.contentUrl }

    /** Links and PDFs with highlights, newest change first ("Evidenziazioni"). */
    fun highlightedItems(): Flow<List<ArchiveItem>> = archiveDao.getHighlightedItemsFlow()

    fun folders(): Flow<List<Folder>> = folderDao.getAllFoldersFlow()

    fun tags(): Flow<List<Tag>> = tagDao.getAllTagsFlow()

    /** Inserts or updates [item] and rewrites its tags, in one transaction. Returns its id. */
    suspend fun saveItemWithTags(item: ArchiveItem, tagIds: Collection<Long>): Long {
        var id = item.id
        database.inTransaction {
            id = if (item.id == 0L) archiveDao.insertItem(item) else item.id.also { archiveDao.updateItem(item) }
            archiveDao.clearTagsForItem(id)
            tagIds.forEach { archiveDao.insertItemTagCrossRef(ItemTagCrossRef(itemId = id, tagId = it)) }
        }
        return id
    }

    /** Updates the item's own fields, leaving its tags untouched. */
    suspend fun update(item: ArchiveItem) {
        archiveDao.updateItem(item.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun setPinned(item: ArchiveItem, pinned: Boolean) = update(item.copy(isPinned = pinned))

    suspend fun setArchived(item: ArchiveItem, archived: Boolean) = update(item.copy(isArchived = archived))

    suspend fun setRead(item: ArchiveItem, read: Boolean) =
        update(item.copy(readAt = if (read) System.currentTimeMillis() else null))

    /** A link or PDF was opened: it no longer counts as to be read. */
    suspend fun markOpened(item: ArchiveItem) {
        if (item.isUnread) setRead(item, true)
    }

    /** Moves the item to the trash, or out of it. Its files stay until it is deleted for good. */
    suspend fun setTrashed(item: ArchiveItem, trashed: Boolean) {
        val now = System.currentTimeMillis()
        archiveDao.setDeletedForItems(listOf(item.id), if (trashed) now else null, now)
    }

    /** Deletes the items for good, with their media files. */
    suspend fun deleteForever(items: List<ArchiveItem>) {
        if (items.isEmpty()) return
        archiveDao.deleteItems(items)
        onDeletedForever(items)
        items.forEach { deleteMedia(it) }
    }

    /** Deletes for good what has been in the trash longer than [ArchiveItem.TRASH_DAYS]. */
    suspend fun purgeExpiredTrash() {
        val cutoff = System.currentTimeMillis() - ArchiveItem.TRASH_DAYS * 24L * 60 * 60 * 1000
        deleteForever(archiveDao.getTrashedBefore(cutoff))
    }

    private fun deleteMedia(item: ArchiveItem) {
        BackupArchive.mediaFileName(item.contentUrl)?.let { File(mediaDir, it).delete() }
    }

    suspend fun setChecklist(item: ArchiveItem, entries: List<ChecklistItem>) =
        update(item.copy(checklistJson = checklistToJson(entries)))

    /** A saved link (outside the trash) to the same page as [url], other than the item [excludeId]. */
    suspend fun findLinkDuplicate(url: String?, excludeId: Long = 0): ArchiveItem? {
        val key = LinkUrls.normalize(url) ?: return null
        return archiveDao.getLinkItems().firstOrNull { it.id != excludeId && LinkUrls.normalize(it.contentUrl) == key }
    }

    // Bulk operations on a multi-selection (phone: ArchiveRepository's), each one change for sync

    suspend fun moveItemsToFolder(itemIds: Collection<Long>, folderId: Long?) {
        if (itemIds.isNotEmpty()) archiveDao.setFolderForItems(itemIds.toList(), folderId, System.currentTimeMillis())
    }

    suspend fun setItemsArchived(itemIds: Collection<Long>, archived: Boolean) {
        if (itemIds.isNotEmpty()) archiveDao.setArchivedForItems(itemIds.toList(), archived, System.currentTimeMillis())
    }

    suspend fun setItemsTrashed(itemIds: Collection<Long>, trashed: Boolean) {
        if (itemIds.isEmpty()) return
        val now = System.currentTimeMillis()
        archiveDao.setDeletedForItems(itemIds.toList(), if (trashed) now else null, now)
    }

    suspend fun setItemsPinned(itemIds: Collection<Long>, pinned: Boolean) {
        database.inTransaction {
            itemIds.forEach { id -> archiveDao.getItemWithDetailsById(id)?.item?.let { update(it.copy(isPinned = pinned)) } }
        }
    }

    suspend fun addTagToItems(itemIds: Collection<Long>, tagId: Long) {
        if (itemIds.isEmpty()) return
        database.inTransaction {
            itemIds.forEach { archiveDao.insertItemTagCrossRef(ItemTagCrossRef(itemId = it, tagId = tagId)) }
            archiveDao.touchItems(itemIds.toList(), System.currentTimeMillis())
        }
    }

    suspend fun removeTagFromItems(itemIds: Collection<Long>, tagId: Long) {
        if (itemIds.isEmpty()) return
        database.inTransaction {
            archiveDao.removeTagFromItems(itemIds.toList(), tagId)
            archiveDao.touchItems(itemIds.toList(), System.currentTimeMillis())
        }
    }

    suspend fun saveFolder(folder: Folder): Long =
        if (folder.id == 0L) folderDao.insertFolder(folder) else folder.id.also { folderDao.updateFolder(folder) }

    /** Deletes the folder: its subfolders and items move up into its parent (or out of any folder). */
    suspend fun deleteFolder(folder: Folder) {
        database.inTransaction {
            folderDao.reparentChildren(folder.id, folder.parentId)
            archiveDao.moveFolderItems(folder.id, folder.parentId, System.currentTimeMillis())
            folderDao.deleteFolder(folder)
        }
    }

    suspend fun saveTag(tag: Tag): Long =
        if (tag.id == 0L) tagDao.insertTag(tag) else tag.id.also { tagDao.updateTag(tag) }

    suspend fun deleteTag(tag: Tag) {
        tagDao.deleteTag(tag)
    }

    companion object {
        private val gson = Gson()
        private val checklistType = object : TypeToken<List<ChecklistItem>>() {}.type

        fun checklistFromJson(json: String?): List<ChecklistItem> =
            json?.let { runCatching { gson.fromJson<List<ChecklistItem>>(it, checklistType) }.getOrNull() }
                .orEmpty()
                // Gson ignores Kotlin's non-null types: guard against entries from other versions
                .filter { @Suppress("SENSELESS_COMPARISON") (it.text != null) }

        fun checklistToJson(entries: List<ChecklistItem>): String = gson.toJson(entries)
    }
}
