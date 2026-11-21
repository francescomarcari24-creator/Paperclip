package com.project.paperclip.desktop.sync

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.data.DesktopDatabase

/**
 * Merges another archive's rows into this one with the phone's rules (`ArchiveMerger`,
 * placement ByPath): items match as [ItemMatcher] says and the most recently updated version
 * wins; tags match by name; folders by their whole path from the top level.
 */
class DesktopMerger(private val database: DesktopDatabase) {

    data class Rows(
        val folders: List<Folder>,
        val tags: List<Tag>,
        val items: List<ArchiveItem>,
        val crossRefs: List<ItemTagCrossRef>,
        val contents: List<ItemContent>?
    )

    data class Result(val added: Int, val updated: Int)

    /**
     * [localizeMedia] maps a media path of the other archive to a local one (downloading the
     * file). It runs before the transaction: I/O must not hold the database lock.
     */
    suspend fun merge(rows: Rows, localizeMedia: (String?) -> String?): Result {
        val archiveDao = database.archiveDao()
        val folderDao = database.folderDao()
        val tagDao = database.tagDao()
        val contentDao = database.itemContentDao()

        val matcher = ItemMatcher(archiveDao.getAllItems(), rows.items.map { it.identity }) { it.identity }
        val itemsToApply = rows.items
            .filter { remote ->
                val local = matcher.match(remote.identity)
                local == null || remote.updatedAt > local.updatedAt
            }
            .map { remote ->
                remote.copy(
                    contentUrl = localizeMedia(remote.contentUrl),
                    previewImageUrl = localizeMedia(remote.previewImageUrl)
                )
            }
        val remoteTagIdsByItem = rows.crossRefs.groupBy({ it.itemId }, { it.tagId })
        // Only content built from the item's current URL or file there: an older one is stale
        val remoteUrls = rows.items.associate { it.id to it.contentUrl }
        val remoteContents = rows.contents.orEmpty()
            .filter { it.sourceKey == remoteUrls[it.itemId] }
            .associateBy { it.itemId }
        var added = 0
        var updated = 0

        database.inTransaction {
            val localTree = FolderTree(folderDao.getAllFolders())
            val remoteTree = FolderTree(rows.folders)
            val folderIdMap = mutableMapOf<Long, Long>()
            val localByPath = localTree.entries.associateTo(mutableMapOf()) { localTree.pathOf(it.folder.id) to it.folder.id }
            // Parents come first in the tree's order
            remoteTree.entries.forEach { (folder, _) ->
                folderIdMap[folder.id] = localByPath.getOrPut(remoteTree.pathOf(folder.id)) {
                    folderDao.insertFolder(folder.copy(id = 0, parentId = folder.parentId?.let { folderIdMap[it] }))
                }
            }
            val localTags = tagDao.getAllTags().associateBy { it.name }
            val tagIdMap = rows.tags.associate { tag -> tag.id to (localTags[tag.name]?.id ?: tagDao.insertTag(tag.copy(id = 0))) }

            itemsToApply.forEach { remote ->
                val local = matcher.match(remote.identity)
                val merged = remote.copy(id = local?.id ?: 0, folderId = remote.folderId?.let { folderIdMap[it] })
                val itemId = if (local != null) {
                    archiveDao.updateItem(merged)
                    updated++
                    local.id
                } else {
                    added++
                    archiveDao.insertItem(merged)
                }
                archiveDao.clearTagsForItem(itemId)
                remoteTagIdsByItem[remote.id].orEmpty()
                    .mapNotNull { tagIdMap[it] }
                    .forEach { archiveDao.insertItemTagCrossRef(ItemTagCrossRef(itemId = itemId, tagId = it)) }
                // Keyed to the local media path, so the content stays attached to the file
                val mergedUrl = merged.contentUrl
                val content = remoteContents[remote.id]
                if (content != null && mergedUrl != null) {
                    contentDao.upsert(content.copy(itemId = itemId, sourceKey = mergedUrl))
                }
            }
        }
        return Result(added, updated)
    }
}
