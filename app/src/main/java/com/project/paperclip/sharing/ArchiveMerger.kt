package com.project.paperclip.sharing

import androidx.room.withTransaction
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag

/** Rows from another archive (a peer, a shared file, a shared folder), with that archive's ids. */
data class ArchiveRows(
    val folders: List<Folder>,
    val tags: List<Tag>,
    val items: List<ArchiveItem>,
    val crossRefs: List<ItemTagCrossRef>,
    /** Offline copies and extracted text; null from older versions. */
    val contents: List<ItemContent>? = null
)

/** What identifies an item across archives, where ids are local. */
data class ItemIdentity(val title: String, val createdAt: Long, val itemType: ItemType) {
    val key: String get() = "$title|$createdAt"
    val instant: String get() = "$createdAt|${itemType.name}"
}

val ArchiveItem.identity: ItemIdentity get() = ItemIdentity(title, createdAt, itemType)

/**
 * Finds among [local] the same item as one of [remote]: by title and creation time or, when the
 * title was changed, by creation time and type, as long as they point to a single item on both
 * sides (an import may give several items the same instant: then no match, a duplicate being
 * better than merging different items).
 */
class ItemMatcher<T>(local: List<T>, remote: List<ItemIdentity>, identityOf: (T) -> ItemIdentity) {
    private val byKey = local.associateBy { identityOf(it).key }
    private val unclaimedByInstant: Map<String, List<T>>
    private val remoteCountByInstant = remote.groupingBy { it.instant }.eachCount()

    init {
        val remoteKeys = remote.map { it.key }.toSet()
        unclaimedByInstant = local.filter { identityOf(it).key !in remoteKeys }.groupBy { identityOf(it).instant }
    }

    fun match(remote: ItemIdentity): T? {
        byKey[remote.key]?.let { return it }
        if (remoteCountByInstant[remote.instant] != 1) return null
        return unclaimedByInstant[remote.instant]?.singleOrNull()
    }
}

/**
 * Merges rows from another archive into this one. Ids are local to each archive: items match as
 * [ItemMatcher] says and the most recently updated version wins; tags match by name; folders
 * as [FolderPlacement] says.
 */
class ArchiveMerger(private val database: PaperclipDatabase) {

    /** Where the incoming folders go. */
    sealed interface FolderPlacement {
        /** By their whole path from the top level ("Lavoro/Idee" and "Casa/Idee" stay apart): sync between own devices. */
        data object ByPath : FolderPlacement

        /**
         * The incoming folder [remoteRootId] is the local folder [localRootId] (a shared folder,
         * whatever its name on each side); the folders inside it match by their path from it.
         */
        data class IntoFolder(val remoteRootId: Long, val localRootId: Long) : FolderPlacement
    }

    data class Result(val added: Int, val updated: Int)

    /**
     * [localizeMedia] maps a media path of the other archive to a local one (copying or
     * downloading the file). It runs before the transaction: I/O must not hold the database lock.
     */
    suspend fun merge(rows: ArchiveRows, placement: FolderPlacement, localizeMedia: (String?) -> String?): Result {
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

        database.withTransaction {
            val folderIdMap = mapFolders(rows.folders, placement)
            val localTags = tagDao.getAllTags().associateBy { it.name }
            val tagIdMap = rows.tags.associate { tag ->
                tag.id to (localTags[tag.name]?.id ?: tagDao.insertTag(tag.copy(id = 0)))
            }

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
                // Keyed to the local media path, so the indexer doesn't extract the file again
                val mergedUrl = merged.contentUrl
                val content = remoteContents[remote.id]
                if (content != null && mergedUrl != null) {
                    contentDao.upsert(content.copy(itemId = itemId, sourceKey = mergedUrl))
                }
            }
        }
        return Result(added, updated)
    }

    /** Local id of each incoming folder, creating the missing ones. Parents come first in the tree's order. */
    private suspend fun mapFolders(folders: List<Folder>, placement: FolderPlacement): Map<Long, Long> {
        val folderDao = database.folderDao()
        val localTree = FolderTree(folderDao.getAllFolders())
        val remoteTree = FolderTree(folders)
        val folderIdMap = mutableMapOf<Long, Long>()
        when (placement) {
            FolderPlacement.ByPath -> {
                val localByPath = localTree.entries.associateTo(mutableMapOf()) { localTree.pathOf(it.folder.id) to it.folder.id }
                remoteTree.entries.forEach { (folder, _) ->
                    folderIdMap[folder.id] = localByPath.getOrPut(remoteTree.pathOf(folder.id)) {
                        folderDao.insertFolder(folder.copy(id = 0, parentId = folder.parentId?.let { folderIdMap[it] }))
                    }
                }
            }
            is FolderPlacement.IntoFolder -> {
                folderIdMap[placement.remoteRootId] = placement.localRootId
                val localRootPath = localTree.pathOf(placement.localRootId)
                // Paths below the shared folder, on each side
                val localByPath = localTree.entries
                    .map { localTree.pathOf(it.folder.id) to it.folder.id }
                    .filter { (path, _) -> path.isBelow(localRootPath) }
                    .associateTo(mutableMapOf()) { (path, id) -> path.drop(localRootPath.size) to id }
                val remoteRootPath = remoteTree.pathOf(placement.remoteRootId)
                remoteTree.entries.forEach { (folder, _) ->
                    val path = remoteTree.pathOf(folder.id)
                    // The shared folder itself is mapped above; one outside it is not part of the share
                    if (!path.isBelow(remoteRootPath)) return@forEach
                    folderIdMap[folder.id] = localByPath.getOrPut(path.drop(remoteRootPath.size)) {
                        folderDao.insertFolder(folder.copy(id = 0, parentId = folder.parentId?.let { folderIdMap[it] }))
                    }
                }
            }
        }
        return folderIdMap
    }

    /** Strictly inside the folder at [root]. */
    private fun List<String>.isBelow(root: List<String>) = size > root.size && take(root.size) == root
}
