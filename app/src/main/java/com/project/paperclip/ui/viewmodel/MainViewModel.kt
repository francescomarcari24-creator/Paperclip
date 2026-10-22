package com.project.paperclip.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.local.AccentColor
import com.project.paperclip.data.local.SortOrder
import com.project.paperclip.data.local.ThemeMode
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.security.PrivateItems
import com.project.paperclip.resurface.ResurfacePreferences
import com.project.paperclip.resurface.ResurfaceSettings
import java.time.LocalDate
import kotlinx.coroutines.flow.filterNotNull
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.reminder.ReminderScheduler
import com.project.paperclip.sharing.DeletedItem
import com.project.paperclip.sharing.DeletedItems
import com.project.paperclip.util.FileStorageManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.Collator
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: ArchiveRepository,
    private val fileStorageManager: FileStorageManager,
    private val uiPreferences: UiPreferences,
    private val resurfacePreferences: ResurfacePreferences,
    private val reminderScheduler: ReminderScheduler,
    private val deletedItems: DeletedItems
) : ViewModel() {

    val selectedType = MutableStateFlow<ItemType?>(null)
    val selectedFolderId = MutableStateFlow<Long?>(null)
    val searchQuery = MutableStateFlow("")
    val selectedTagIds = MutableStateFlow<Set<Long>>(emptySet())
    /** Shows only pinned items; combines with the other filters. */
    val pinnedOnly = MutableStateFlow(false)
    /** Shows only links and PDFs not yet read; combines with the other filters. */
    val unreadOnly = MutableStateFlow(false)

    val sortOrder: StateFlow<SortOrder> = uiPreferences.sortOrderFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, SortOrder.NEWEST)

    fun setSortOrder(order: SortOrder) {
        viewModelScope.launch { uiPreferences.setSortOrder(order) }
    }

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

    // "Riscopri": a few old items at the top of the feed, picked once a day (ResurfacePreferences)

    val resurfaceSettings: StateFlow<ResurfaceSettings> = resurfacePreferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ResurfaceSettings())

    private val activeItems = repository.getActiveItemsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Today's picks still to look at; empty when Riscopri is off. */
    val resurfaced: StateFlow<List<ArchiveItem>> =
        combine(resurfacePreferences.settingsFlow, resurfacePreferences.dayFlow, activeItems.filterNotNull()) { settings, day, items ->
            if (!settings.enabled) return@combine emptyList()
            if (day.day != LocalDate.now().toEpochDay()) {
                resurfacePreferences.ensureToday(settings, items)
                return@combine emptyList()
            }
            val byId = items.associateBy { it.id }
            // Gone since, or made private: dropped from the card
            day.visibleIds.mapNotNull { byId[it] }.filter { !it.isPrivate }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setResurfaceSettings(settings: ResurfaceSettings) {
        viewModelScope.launch { resurfacePreferences.setSettings(settings) }
    }

    fun dismissResurfaced(itemId: Long) {
        viewModelScope.launch { resurfacePreferences.dismiss(itemId) }
    }

    fun dismissAllResurfaced() {
        viewModelScope.launch { resurfacePreferences.dismissAll() }
    }

    val folders: StateFlow<List<Folder>> = repository.getAllFoldersFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tags: StateFlow<List<Tag>> = repository.getAllTagsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedItems: StateFlow<List<ArchiveItemWithDetails>> = repository.getArchivedItemsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val items: StateFlow<List<ArchiveItemWithDetails>> =
        combine(selectedType, selectedFolderId, searchQuery, selectedTagIds, combine(tags, folders) { t, f -> t to f }) { type, folderId, query, tagIds, (allTags, allFolders) ->
            // Ignore selected tags that have since been deleted
            val existingTagIds = allTags.map { it.id }.toSet()
            // A folder shows what is in its subfolders too; a deleted one no longer filters
            val folderIds = folderId
                ?.takeIf { id -> allFolders.any { it.id == id } }
                ?.let { FolderTree(allFolders).withDescendants(it) }
                .orEmpty()
            FeedFilter(type, folderIds, query, tagIds.filterTo(mutableSetOf()) { it in existingTagIds })
        }
            .distinctUntilChanged()
            .flatMapLatest { f ->
                repository.getFilteredItemsFlow(f.type, f.folderIds, f.query, f.tagIds)
                    // Locked private items show only as placeholders in the plain feed: a filter
                    // or search they match would tell something about them
                    .combine(PrivateItems.unlocked) { list, unlocked ->
                        if (unlocked || !f.narrows) list else list.filterNot { it.item.isPrivate }
                    }
            }
            .combine(combine(pinnedOnly, unreadOnly, sortOrder, PrivateItems.unlocked, ::FeedView)) { list, view ->
                val (onlyPinned, onlyUnread, order, unlocked) = view
                list.filter { (!onlyPinned || it.item.isPinned) && (!onlyUnread || it.item.isUnread) }
                    .filter { unlocked || !it.item.isPrivate || !(onlyPinned || onlyUnread) }
                    .sortedWith(compareByDescending<ArchiveItemWithDetails> { it.item.isPinned }.then(order.comparator()))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trashedItems: StateFlow<List<ArchiveItemWithDetails>> = repository.getTrashedItemsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Links and PDFs with highlights, newest change first: the "Evidenziazioni" screen. */
    val highlightedItems: StateFlow<List<ArchiveItem>> = repository.getHighlightedItemsFlow()
        .combine(PrivateItems.unlocked) { list, unlocked -> if (unlocked) list else list.filterNot { it.isPrivate } }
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

    /** Puts the item in the archive or takes it back out, whatever its state now. */
    fun setArchived(item: ArchiveItem, archived: Boolean) {
        viewModelScope.launch { repository.setItemsArchived(listOf(item.id), archived) }
    }

    /** Moves the item to the trash: its files stay until it is deleted for good. */
    fun deleteItem(itemWithDetails: ArchiveItemWithDetails) {
        deleteItems(listOf(itemWithDetails))
    }

    /** Marks a link or PDF as read (or back to "Da leggere"). */
    fun setRead(item: ArchiveItem, read: Boolean) {
        viewModelScope.launch { repository.updateItem(item.copy(readAt = if (read) System.currentTimeMillis() else null)) }
    }

    /** A link or PDF was opened: it no longer counts as to be read. */
    fun markOpened(item: ArchiveItem) {
        if (item.isUnread) setRead(item, true)
    }

    // Trash

    fun restoreItems(items: List<ArchiveItem>) {
        viewModelScope.launch {
            repository.setItemsTrashed(items.map { it.id }, trashed = false)
            items.forEach { reminderScheduler.schedule(it.copy(deletedAt = null)) }
        }
    }

    /** Deletes items in the trash for good, with their media files. */
    fun deleteForever(items: List<ArchiveItem>) {
        viewModelScope.launch { deleteWithFiles(items) }
    }

    /** Deletes for good what has been in the trash longer than [ArchiveItem.TRASH_DAYS]. */
    fun purgeExpiredTrash() {
        viewModelScope.launch {
            val cutoff = System.currentTimeMillis() - ArchiveItem.TRASH_DAYS * 24 * 60 * 60 * 1000L
            deleteWithFiles(repository.getTrashedBefore(cutoff))
        }
    }

    // Remembered so the sync deletes them on the other devices too
    private suspend fun deleteWithFiles(items: List<ArchiveItem>) {
        repository.deleteItems(items)
        val now = System.currentTimeMillis()
        deletedItems.record(items.map { DeletedItem.of(it, now) })
        items.forEach { reminderScheduler.cancel(it.id) }
        items.filter { it.itemType in MEDIA_TYPES }.forEach { fileStorageManager.deleteFile(it.contentUrl) }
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

    /** Replaces the highlights of a link's offline copy, like [savePdfHighlights]. */
    fun saveArticleHighlights(itemId: Long, highlights: List<ArticleHighlight>) {
        viewModelScope.launch {
            highlightsMutex.withLock {
                val item = repository.getItemWithDetailsById(itemId)?.item ?: return@withLock
                repository.updateItem(item.copy(highlightsJson = ArticleHighlight.toJson(highlights)))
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

    /** Moves the items to the trash; their reminders stop until they are restored. */
    fun deleteItems(items: List<ArchiveItemWithDetails>) {
        val toTrash = items.map { it.item }
        viewModelScope.launch {
            repository.setItemsTrashed(toTrash.map { it.id }, trashed = true)
            toTrash.forEach { reminderScheduler.cancel(it.id) }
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
        private val resurfacePreferences: ResurfacePreferences,
        private val reminderScheduler: ReminderScheduler,
        private val deletedItems: DeletedItems
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, fileStorageManager, uiPreferences, resurfacePreferences, reminderScheduler, deletedItems) as T
        }
    }

    private data class FeedFilter(
        val type: ItemType?,
        val folderIds: Set<Long>,
        val query: String,
        val tagIds: Set<Long>
    ) {
        /** Anything that narrows the feed down. */
        val narrows: Boolean get() = type != null || folderIds.isNotEmpty() || query.isNotBlank() || tagIds.isNotEmpty()
    }

    private data class FeedView(val pinnedOnly: Boolean, val unreadOnly: Boolean, val order: SortOrder, val privateUnlocked: Boolean)

    private companion object {
        val MEDIA_TYPES = setOf(ItemType.PHOTO, ItemType.VIDEO, ItemType.AUDIO, ItemType.DRAWING, ItemType.PDF)

        /** Titles in dictionary order: accents and case don't push an item to the end. */
        val titleCollator: Collator = Collator.getInstance(Locale.ITALIAN).apply { strength = Collator.PRIMARY }

        fun SortOrder.comparator(): Comparator<ArchiveItemWithDetails> = when (this) {
            SortOrder.NEWEST -> compareByDescending { it.item.createdAt }
            SortOrder.OLDEST -> compareBy { it.item.createdAt }
            SortOrder.UPDATED -> compareByDescending { it.item.updatedAt }
            SortOrder.TITLE -> Comparator { a, b -> titleCollator.compare(a.item.title, b.item.title) }
            SortOrder.TYPE -> compareBy<ArchiveItemWithDetails> { it.item.itemType.ordinal }.thenByDescending { it.item.createdAt }
        }
    }
}
