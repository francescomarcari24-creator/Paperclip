package com.project.paperclip.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.local.AccentColor
import com.project.paperclip.data.local.ThemeMode
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.reminder.ReminderScheduler
import com.project.paperclip.util.FileStorageManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: ArchiveRepository,
    private val fileStorageManager: FileStorageManager,
    private val uiPreferences: UiPreferences,
    private val reminderScheduler: ReminderScheduler
) : ViewModel() {

    val selectedType = MutableStateFlow<ItemType?>(null)
    val selectedFolderId = MutableStateFlow<Long?>(null)
    val searchQuery = MutableStateFlow("")
    val selectedTagIds = MutableStateFlow<Set<Long>>(emptySet())
    /** Shows only pinned items; combines with the other filters. */
    val pinnedOnly = MutableStateFlow(false)

    // Eager so the stored value is ready before the feed is first drawn
    val showFilters: StateFlow<Boolean> = uiPreferences.showFeedFiltersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Null until read from storage, so the app is first drawn directly in the chosen theme. */
    val themeMode: StateFlow<ThemeMode?> = uiPreferences.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { uiPreferences.setThemeMode(mode) }
    }

    /** Null until read from storage, like [themeMode]. */
    val accentColor: StateFlow<AccentColor?> = uiPreferences.accentColorFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setAccentColor(color: AccentColor) {
        viewModelScope.launch { uiPreferences.setAccentColor(color) }
    }

    val folders: StateFlow<List<Folder>> = repository.getAllFoldersFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tags: StateFlow<List<Tag>> = repository.getAllTagsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedItems: StateFlow<List<ArchiveItemWithDetails>> = repository.getArchivedItemsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val items: StateFlow<List<ArchiveItemWithDetails>> =
        combine(selectedType, selectedFolderId, searchQuery, selectedTagIds, tags) { type, folderId, query, tagIds, allTags ->
            // Ignore selected tags that have since been deleted
            val existingTagIds = allTags.map { it.id }.toSet()
            FeedFilter(type, folderId, query, tagIds.filterTo(mutableSetOf()) { it in existingTagIds })
        }
            .flatMapLatest { f -> repository.getFilteredItemsFlow(f.type, f.folderId, f.query, f.tagIds) }
            .combine(pinnedOnly) { list, onlyPinned -> if (onlyPinned) list.filter { it.item.isPinned } else list }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleTagFilter(tagId: Long) {
        selectedTagIds.value = selectedTagIds.value.let { if (tagId in it) it - tagId else it + tagId }
    }

    fun setShowFilters(show: Boolean) {
        viewModelScope.launch { uiPreferences.setShowFeedFilters(show) }
    }

    fun togglePin(itemWithDetails: ArchiveItemWithDetails) {
        val item = itemWithDetails.item
        viewModelScope.launch { repository.updateItem(item.copy(isPinned = !item.isPinned)) }
    }

    fun toggleArchive(itemWithDetails: ArchiveItemWithDetails, onCompleted: (() -> Unit)? = null) {
        val item = itemWithDetails.item
        viewModelScope.launch {
            repository.updateItem(item.copy(isArchived = !item.isArchived))
            onCompleted?.invoke()
        }
    }

    fun deleteItem(itemWithDetails: ArchiveItemWithDetails) {
        val item = itemWithDetails.item
        viewModelScope.launch {
            if (item.itemType in MEDIA_TYPES) fileStorageManager.deleteFile(item.contentUrl)
            repository.deleteItem(item)
            reminderScheduler.cancel(item.id)
        }
    }

    /** Sets the item's reminder ([minutes] null: removes it) and schedules its alarm. */
    fun setReminder(item: ArchiveItem, minutes: Int?, days: Int) {
        val updated = item.copy(reminderMinutes = minutes, reminderDays = if (minutes == null) 0 else days)
        viewModelScope.launch {
            repository.updateItem(updated)
            reminderScheduler.schedule(updated)
        }
    }

    fun updateChecklistItem(itemWithDetails: ArchiveItemWithDetails, checklistItemId: String, isChecked: Boolean) {
        val item = itemWithDetails.item
        val converters = Converters()
        val updatedList = converters.toChecklistItems(item.checklistJson).map {
            if (it.id == checklistItemId) it.copy(isChecked = isChecked) else it
        }
        viewModelScope.launch {
            repository.updateItem(item.copy(checklistJson = converters.fromChecklistItems(updatedList)))
        }
    }

    /** Serializes highlight saves: each one rewrites the whole list, an older one must not land last. */
    private val highlightsMutex = Mutex()

    /** Replaces the highlights of a PDF item (bumping updatedAt, so P2P sync carries them). */
    fun savePdfHighlights(itemId: Long, highlights: List<PdfHighlight>) {
        viewModelScope.launch {
            highlightsMutex.withLock {
                val item = repository.getItemWithDetailsById(itemId)?.item ?: return@withLock
                repository.updateItem(item.copy(highlightsJson = PdfHighlight.toJson(highlights)))
            }
        }
    }

    // Multi-selection in the feed: kept here so it survives rotation

    val selectedItemIds = MutableStateFlow<Set<Long>>(emptySet())

    fun toggleItemSelection(itemId: Long) {
        selectedItemIds.value = selectedItemIds.value.let { if (itemId in it) it - itemId else it + itemId }
    }

    fun selectItems(itemIds: Collection<Long>) {
        selectedItemIds.value = itemIds.toSet()
    }

    fun clearSelection() {
        selectedItemIds.value = emptySet()
    }

    fun moveItemsToFolder(itemIds: Set<Long>, folderId: Long?) {
        viewModelScope.launch { repository.moveItemsToFolder(itemIds, folderId) }
    }

    /** Deletes the items and their media files, like [deleteItem] for each of them. */
    fun deleteItems(items: List<ArchiveItemWithDetails>) {
        val toDelete = items.map { it.item }
        viewModelScope.launch {
            repository.deleteItems(toDelete)
            toDelete.forEach { reminderScheduler.cancel(it.id) }
            toDelete.filter { it.itemType in MEDIA_TYPES }.forEach { fileStorageManager.deleteFile(it.contentUrl) }
        }
    }

    fun setItemsArchived(itemIds: Set<Long>, archived: Boolean) {
        viewModelScope.launch { repository.setItemsArchived(itemIds, archived) }
    }

    /** Adds the tag to every item, or removes it from every item when [add] is false. */
    fun setTagForItems(itemIds: Set<Long>, tagId: Long, add: Boolean) {
        viewModelScope.launch {
            if (add) repository.addTagToItems(itemIds, tagId) else repository.removeTagFromItems(itemIds, tagId)
        }
    }

    fun createTagForItems(itemIds: Set<Long>, name: String) {
        if (name.isBlank()) return
        val trimmed = name.trim()
        viewModelScope.launch {
            // Reuse a tag with the same name instead of creating a duplicate
            val tagId = tags.value.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.id
                ?: repository.saveTag(Tag(name = trimmed))
            repository.addTagToItems(itemIds, tagId)
        }
    }

    fun saveFolder(folder: Folder) {
        viewModelScope.launch { repository.saveFolder(folder) }
    }

    fun deleteFolder(folder: Folder) {
        viewModelScope.launch { repository.deleteFolder(folder) }
    }

    fun saveTag(tag: Tag) {
        viewModelScope.launch { repository.saveTag(tag) }
    }

    fun deleteTag(tag: Tag) {
        viewModelScope.launch { repository.deleteTag(tag) }
    }

    class Factory(
        private val repository: ArchiveRepository,
        private val fileStorageManager: FileStorageManager,
        private val uiPreferences: UiPreferences,
        private val reminderScheduler: ReminderScheduler
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, fileStorageManager, uiPreferences, reminderScheduler) as T
        }
    }

    private data class FeedFilter(
        val type: ItemType?,
        val folderId: Long?,
        val query: String,
        val tagIds: Set<Long>
    )

    private companion object {
        val MEDIA_TYPES = setOf(ItemType.PHOTO, ItemType.VIDEO, ItemType.AUDIO, ItemType.DRAWING, ItemType.PDF)
    }
}
