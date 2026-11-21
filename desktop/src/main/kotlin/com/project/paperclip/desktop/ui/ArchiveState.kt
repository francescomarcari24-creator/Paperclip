package com.project.paperclip.desktop.ui

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.desktop.resurface.Resurface
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.DesktopSettings
import com.project.paperclip.desktop.SortOrder
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.security.PrivateItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

/** What the sidebar shows in the feed. */
sealed interface Section {
    data object All : Section
    data object Pinned : Section
    data object Unread : Section
    data object Archive : Section
    data object Trash : Section
    data class InFolder(val folderId: Long) : Section
}

/** What the right pane shows. */
sealed interface Pane {
    data object Empty : Pane
    data class Detail(val itemId: Long) : Pane
    /** The editor: a new item of [type], or the item [itemId] (type taken from it). */
    data class Editor(val itemId: Long?, val type: ItemType) : Pane
    /** Pairing and sync with the user's other devices. */
    data object Devices : Pane
    /** The offline copy of a link, with its highlights. */
    data class Reader(val itemId: Long) : Pane
    /** A PDF, with its highlights. */
    data class Pdf(val itemId: Long) : Pane
    /** "Impostazioni". */
    data object Settings : Pane
    /** "Evidenziazioni": every highlight. */
    data object Highlights : Pane
    /** A new drawing ([itemId] null), a drawing to change, or a photo to draw on. */
    data class Drawing(val itemId: Long?) : Pane
    /** A recording from the microphone. */
    data object Recorder : Pane
}

/**
 * The window's state, the desktop counterpart of the phone's MainViewModel: sidebar section,
 * search, tag and type filters, feed order, and the item open in the right pane. The feed
 * follows the phone's rules (`MainViewModel.items`): pinned on top in every order, a folder
 * includes its subfolders, private items never show their content on the desktop.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveState(val repository: DesktopRepository, val scope: CoroutineScope) {

    val section = MutableStateFlow<Section>(Section.All)
    val query = MutableStateFlow("")
    val tagFilter = MutableStateFlow<Set<Long>>(emptySet())
    val typeFilter = MutableStateFlow<ItemType?>(null)
    val pane = MutableStateFlow<Pane>(Pane.Empty)
    /** Items selected with Ctrl/Shift+click for a bulk action (phone: long press). */
    val selected = MutableStateFlow<Set<Long>>(emptySet())
    /** Links found broken by the weekly check: item id to the URL it was found broken at. */
    val brokenLinks = MutableStateFlow<Map<Long, String>>(emptyMap())
    /** Where a Shift+click range starts. */
    private var anchor: Long? = null
    val sortOrder: StateFlow<SortOrder> = DesktopSettings.sortOrder

    val folders: StateFlow<List<Folder>> = repository.folders()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val folderTree: StateFlow<FolderTree> = folders.map { FolderTree(it) }
        .stateIn(scope, SharingStarted.Eagerly, FolderTree(emptyList()))

    val tags: StateFlow<List<Tag>> = repository.tags()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private data class Filter(
        val section: Section,
        val folderIds: Set<Long>,
        val query: String,
        val tagIds: Set<Long>,
        val type: ItemType?
    ) {
        /** A search or filter narrows the feed: private items would give away that they match. */
        val narrows get() = query.isNotBlank() || tagIds.isNotEmpty() || type != null ||
            section == Section.Pinned || section == Section.Unread
    }

    private val filter = combine(section, query, tagFilter, typeFilter, folders) { section, query, tagIds, type, folders ->
        val tree = FolderTree(folders)
        val folderIds = (section as? Section.InFolder)?.folderId
            ?.takeIf { id -> folders.any { it.id == id } }
            ?.let { tree.withDescendants(it) }
            .orEmpty()
        val existingTags = tags.value.map { it.id }.toSet()
        Filter(section, folderIds, query.trim(), tagIds.filterTo(mutableSetOf()) { existingTags.isEmpty() || it in existingTags }, type)
    }.distinctUntilChanged()

    val items: StateFlow<List<ArchiveItemWithDetails>> = filter
        .combine(PrivateItems.unlocked) { f, unlocked -> f to unlocked }
        .flatMapLatest { (f, unlocked) ->
            val source = when (f.section) {
                Section.Archive -> repository.archivedItems().map { list -> list.filter { it.matches(f) } }
                Section.Trash -> repository.trashedItems().map { list -> list.filter { it.matches(f) } }
                else -> repository.filteredItems(f.type, f.folderIds, f.query.ifBlank { null }, f.tagIds)
            }
            source.map { list ->
                list.filter { details ->
                    val item = details.item
                    when (f.section) {
                        Section.Pinned -> item.isPinned
                        Section.Unread -> item.isUnread
                        else -> true
                    } && !(item.isPrivate && f.narrows && !unlocked)
                }
            }
        }
        .combine(sortOrder) { list, order ->
            if (section.value == Section.Trash) list.sortedByDescending { it.item.deletedAt ?: 0 }
            else list.sortedWith(compareByDescending<ArchiveItemWithDetails> { it.item.isPinned }.then(order.comparator()))
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Today's "Riscopri" picks, shown above the plain feed (phone: `MainViewModel` with `ResurfacePreferences`). */
    val resurfaced: StateFlow<List<ArchiveItem>> = combine(Resurface.settings, Resurface.day, repository.activeItems()) { settings, _, all ->
        if (!settings.enabled) return@combine emptyList()
        Resurface.ensureToday(all)
        val byId = all.associateBy { it.id }
        Resurface.day.value.visibleIds.mapNotNull { byId[it] }.filter { !it.isPrivate && it.deletedAt == null }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Archive and trash have no SQL filter: their search, tags and type are applied here. */
    private fun ArchiveItemWithDetails.matches(f: Filter): Boolean {
        val q = f.query
        val text = q.isEmpty() || listOfNotNull(item.title, item.description, item.contentUrl, item.checklistJson)
            .any { it.contains(q, ignoreCase = true) }
        val tagged = f.tagIds.all { id -> this.tags.any { it.id == id } }
        return text && tagged && (f.type == null || item.itemType == f.type)
    }

    fun select(section: Section) {
        this.section.value = section
        clearSelection()
    }

    /** A card clicked: Ctrl adds or removes it, Shift selects the range from the last one, a plain click opens it. */
    fun click(itemId: Long, ctrl: Boolean, shift: Boolean) {
        val ids = items.value.map { it.item.id }
        when {
            shift && anchor != null && anchor in ids -> {
                val from = ids.indexOf(anchor!!)
                val to = ids.indexOf(itemId)
                selected.value = selected.value + ids.subList(minOf(from, to), maxOf(from, to) + 1)
            }
            ctrl || shift || selected.value.isNotEmpty() -> {
                selected.value = selected.value.let { if (itemId in it) it - itemId else it + itemId }
                anchor = itemId
            }
            else -> {
                anchor = itemId
                open(itemId)
            }
        }
    }

    fun selectAll() {
        selected.value = items.value.map { it.item.id }.toSet()
    }

    fun clearSelection() {
        selected.value = emptySet()
    }

    fun open(itemId: Long) {
        pane.value = Pane.Detail(itemId)
    }

    fun edit(itemId: Long, type: ItemType) {
        pane.value = Pane.Editor(itemId, type)
    }

    fun create(type: ItemType) {
        pane.value = when (type) {
            // Made with their own tools, as on the phone
            ItemType.DRAWING -> Pane.Drawing(null)
            ItemType.AUDIO -> Pane.Recorder
            else -> Pane.Editor(null, type)
        }
    }

    fun closePane() {
        pane.value = Pane.Empty
    }

    fun toggleTag(tagId: Long) {
        tagFilter.value = tagFilter.value.let { if (tagId in it) it - tagId else it + tagId }
    }

    fun launch(block: suspend DesktopRepository.() -> Unit) {
        scope.launch { repository.block() }
    }

    companion object {
        private val titleCollator: Collator = Collator.getInstance(Locale.ITALIAN).apply { strength = Collator.PRIMARY }

        fun SortOrder.comparator(): Comparator<ArchiveItemWithDetails> = when (this) {
            SortOrder.NEWEST -> compareByDescending { it.item.createdAt }
            SortOrder.OLDEST -> compareBy { it.item.createdAt }
            SortOrder.UPDATED -> compareByDescending { it.item.updatedAt }
            SortOrder.TITLE -> Comparator { a, b -> titleCollator.compare(a.item.title, b.item.title) }
            SortOrder.TYPE -> compareBy<ArchiveItemWithDetails> { it.item.itemType.ordinal }.thenByDescending { it.item.createdAt }
        }
    }
}
