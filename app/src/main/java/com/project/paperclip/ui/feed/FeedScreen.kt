package com.project.paperclip.ui.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Sync
import com.project.paperclip.ui.components.AppSnackbar
import com.project.paperclip.ui.components.AppSnackbarVisuals
import com.project.paperclip.ui.components.SnackbarTone
import com.project.paperclip.ui.components.showAppSnackbar
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.linkcheck.LinkChecker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import com.project.paperclip.ui.video.InAppVideoViewerScreen
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import com.project.paperclip.data.local.SortOrder
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.ui.components.folderMenuItemPadding
import com.project.paperclip.data.model.Tag
import com.project.paperclip.ui.components.FEED_COLUMN_MIN_WIDTH
import com.project.paperclip.ui.components.FeedCard
import com.project.paperclip.ui.components.MicFilled
import com.project.paperclip.ui.components.MicOutlined
import com.project.paperclip.ui.viewmodel.MainViewModel
import com.project.paperclip.util.AudioPlayerManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: MainViewModel,
    audioPlayerManager: AudioPlayerManager,
    onAddNewItemClick: () -> Unit,
    onItemClick: (Long) -> Unit,
    onEditItemClick: (Long) -> Unit,
    onManageFoldersTagsClick: () -> Unit,
    onOpenArchivedClick: () -> Unit,
    onOpenSettingsClick: () -> Unit
) {
    // The feed shows a gated copy of the items: a new list is applied only once the
    // previous fade has finished (StateFlow is conflated, so rapid changes collapse into the latest one)
    var items by remember { mutableStateOf(viewModel.items.value) }
    val listState = rememberLazyStaggeredGridState()
    LaunchedEffect(viewModel) {
        fun currentFilter() = listOf(
            viewModel.selectedType.value,
            viewModel.selectedFolderId.value,
            viewModel.selectedTagIds.value,
            viewModel.pinnedOnly.value,
            viewModel.unreadOnly.value,
            viewModel.sortOrder.value,
            viewModel.searchQuery.value
        )
        var lastFilter = currentFilter()
        viewModel.items.collect { newItems ->
            val keysChanged = newItems.map { it.item.id } != items.map { it.item.id }
            val filter = currentFilter()
            val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
            // Lazy lists keep their position by item key, so items inserted above the first
            // visible one would stay offscreen. Ask for the top in the same frame as the data
            // change: unlike a later scrollToItem, this doesn't reset the running item animations
            if (keysChanged && (filter != lastFilter || atTop)) listState.requestScrollToItem(0)
            lastFilter = filter
            items = newItems
            if (keysChanged) delay(FEED_ANIM_MS.toLong())
        }
    }
    val folders by viewModel.folders.collectAsState()
    val selectedType by viewModel.selectedType.collectAsState()
    val selectedFolderId by viewModel.selectedFolderId.collectAsState()
    val tags by viewModel.tags.collectAsState()
    val selectedTagIds by viewModel.selectedTagIds.collectAsState()
    val pinnedOnly by viewModel.pinnedOnly.collectAsState()
    val unreadOnly by viewModel.unreadOnly.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()

    val showFilters by viewModel.showFilters.collectAsState()
    var activeVideoUrl by remember { mutableStateOf<Pair<String, String>?>(null) }

    if (activeVideoUrl != null) {
        InAppVideoViewerScreen(
            videoPath = activeVideoUrl!!.first,
            title = activeVideoUrl!!.second,
            onBackClick = { activeVideoUrl = null }
        )
        return
    }

    // Multi-selection: only items still shown count (a filter or a move can hide selected ones)
    val selectedIds by viewModel.selectedItemIds.collectAsState()
    val visibleIds = remember(items) { items.map { it.item.id }.toSet() }
    val selection = remember(selectedIds, visibleIds) { selectedIds.filterTo(mutableSetOf()) { it in visibleIds } }
    val selectionMode = selection.isNotEmpty()
    val resurfaced by viewModel.resurfaced.collectAsState()
    // Only on the plain feed: under a search or a filter it would be in the way
    val showResurfaced = resurfaced.isNotEmpty() && !selectionMode && searchQuery.isBlank() &&
        selectedType == null && selectedFolderId == null
    var showMoveDialog by remember { mutableStateOf(false) }
    var showTagDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Links found broken by the weekly check (LinkChecker), by item id
    val brokenLinks by remember { LinkChecker.brokenFlow(context.applicationContext) }.collectAsState(initial = emptyMap())
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    BackHandler(enabled = selectionMode) { viewModel.clearSelection() }
    // The top bar's sync button and the feed pulled down from its top
    val manualSync = rememberManualSync(onResult = { message ->
        snackbarScope.launch { snackbarHostState.showAppSnackbar(AppSnackbarVisuals(message, icon = Icons.Default.Sync)) }
    })
    val pullState = rememberPullToRefreshState()

    /** Shown after a swipe: the action is already done, "Annulla" reverts it. */
    fun offerUndo(message: String, trash: Boolean, undo: () -> Unit) {
        snackbarScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showAppSnackbar(
                AppSnackbarVisuals(
                    message = message,
                    actionLabel = "Annulla",
                    // The icon and colors of the swipe that did it
                    icon = if (trash) Icons.Default.Delete else Icons.Default.Archive,
                    tone = if (trash) SnackbarTone.DELETE else SnackbarTone.ARCHIVE
                )
            )
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) { AppSnackbar(it) } },
        topBar = {
            if (selectionMode) {
                SelectionTopBar(
                    count = selection.size,
                    onClear = viewModel::clearSelection,
                    onSelectAll = { viewModel.selectItems(visibleIds) },
                    onMoveClick = { showMoveDialog = true },
                    onTagClick = { showTagDialog = true },
                    onDeleteClick = { showDeleteDialog = true }
                )
            } else AppTopBar(
                title = {
                    // One line: with all the actions there is little room, so it shrinks instead of wrapping
                    val titleStyle = MaterialTheme.typography.titleLarge
                    Text(
                        text = "Paperclip",
                        style = titleStyle.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        autoSize = TextAutoSize.StepBased(
                            minFontSize = 14.sp,
                            maxFontSize = titleStyle.fontSize,
                            stepSize = 0.5.sp
                        )
                    )
                },
                actions = {
                    ThinSwitch(
                        checked = showFilters,
                        onCheckedChange = viewModel::setShowFilters,
                        contentDescription = "Mostra filtri"
                    )
                    ManualSyncButton(manualSync)
                    IconButton(onClick = onManageFoldersTagsClick) {
                        Icon(Icons.AutoMirrored.Filled.Label, contentDescription = "Cartelle & Etichette")
                    }
                    IconButton(onClick = onOpenArchivedClick) {
                        Icon(Icons.Default.Archive, contentDescription = "Archivio Storico")
                    }
                    IconButton(onClick = onOpenSettingsClick) {
                        Icon(Icons.Default.Settings, contentDescription = "Impostazioni")
                    }
                },
                containerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
            )
        },
        floatingActionButton = {
            if (!selectionMode) {
                FloatingActionButton(
                    onClick = onAddNewItemClick,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Aggiungi elemento")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Search Field
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { viewModel.searchQuery.value = it },
                placeholder = { Text("Cerca nell'archivio...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.searchQuery.value = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Cancella")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    focusedContainerColor = MaterialTheme.colorScheme.surface
                ),
                singleLine = true
            )

            AnimatedVisibility(
                visible = showFilters,
                enter = expandVertically(
                    animationSpec = tween(FILTERS_ANIM_MS, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top
                ) + fadeIn(tween(FILTERS_ANIM_MS / 2, delayMillis = FILTERS_ANIM_MS / 2)),
                exit = fadeOut(tween(FILTERS_ANIM_MS / 2)) + shrinkVertically(
                    animationSpec = tween(FILTERS_ANIM_MS, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top
                )
            ) {
                Column {
                    // Type Filter Chips Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterPill(
                            selected = selectedType == null,
                            onClick = { viewModel.selectedType.value = null },
                            label = "Tutti",
                            leadingIcon = if (selectedType == null) Icons.Filled.Apps else Icons.Outlined.Apps
                        )
                        FilterPill(
                            selected = pinnedOnly,
                            onClick = { viewModel.pinnedOnly.value = !pinnedOnly },
                            label = "Fissati",
                            leadingIcon = if (pinnedOnly) Icons.Filled.PushPin else Icons.Outlined.PushPin
                        )
                        FilterPill(
                            selected = unreadOnly,
                            onClick = { viewModel.unreadOnly.value = !unreadOnly },
                            label = "Da leggere",
                            leadingIcon = if (unreadOnly) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
                        )
                        TYPE_FILTERS.forEach { (type, label, icon, selectedIcon) ->
                            FilterPill(
                                selected = selectedType == type,
                                onClick = { viewModel.selectedType.value = if (selectedType == type) null else type },
                                label = label,
                                leadingIcon = if (selectedType == type) selectedIcon else icon
                            )
                        }
                    }

                    // Folder and tag pickers
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FolderPicker(
                            folders = folders,
                            selectedFolderId = selectedFolderId,
                            onSelect = { viewModel.selectedFolderId.value = it },
                            modifier = Modifier.weight(1f)
                        )
                        TagPicker(
                            tags = tags,
                            selectedTagIds = selectedTagIds,
                            onToggle = viewModel::toggleTagFilter,
                            onClear = { viewModel.selectedTagIds.value = emptySet() },
                            modifier = Modifier.weight(1f)
                        )
                        SortPicker(selected = sortOrder, onSelect = viewModel::setSortOrder)
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Pulled down from the top of the list: syncs with the paired devices, like the sync button
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pullToRefresh(
                        isRefreshing = manualSync.syncing,
                        state = pullState,
                        enabled = manualSync.available && !selectionMode,
                        onRefresh = manualSync::start
                    )
            ) {
                // Main Feed List: cross-fade between the empty state and the list
                Crossfade(
                    targetState = items.isEmpty(),
                    animationSpec = tween(FEED_ANIM_MS),
                    label = "feedContent"
                ) { isEmpty ->
                    if (isEmpty) {
                        // Scrollable only so it can be pulled down: a new device starts out empty
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillParentMaxSize()
                                        .padding(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "Nessun elemento nell'archivio",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "Tocca '+' per aggiungere link, immagini, audio, note o checklist.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // Board layout: one column on phones, more on tablets as the width allows
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Adaptive(FEED_COLUMN_MIN_WIDTH),
                            state = listState,
                            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 88.dp, top = 4.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (showResurfaced) {
                                item(key = "resurface", span = StaggeredGridItemSpan.FullLine) {
                                    ResurfaceSection(
                                        items = resurfaced,
                                        onItemClick = onItemClick,
                                        onDismiss = viewModel::dismissResurfaced,
                                        onDismissAll = viewModel::dismissAllResurfaced,
                                        modifier = Modifier.animateItem()
                                    )
                                }
                            }
                            items(
                                items = items,
                                key = { it.item.id }
                            ) { itemWithDetails ->
                                // Fade cards in and out when filters add or remove them
                                Box(
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(FEED_ANIM_MS),
                                        placementSpec = tween(FEED_ANIM_MS, easing = FastOutSlowInEasing),
                                        fadeOutSpec = tween(FEED_ANIM_MS)
                                    )
                                ) {
                                    val itemId = itemWithDetails.item.id
                                    SwipeableCard(
                                        enabled = !selectionMode,
                                        onTrash = {
                                            viewModel.deleteItem(itemWithDetails)
                                            offerUndo("Spostato nel cestino", trash = true) { viewModel.restoreItems(listOf(itemWithDetails.item)) }
                                        },
                                        onArchive = {
                                            viewModel.setArchived(itemWithDetails.item, archived = true)
                                            offerUndo("Archiviato", trash = false) { viewModel.setArchived(itemWithDetails.item, archived = false) }
                                        }
                                    ) {
                                    FeedCard(
                                        itemWithDetails = itemWithDetails,
                                        audioPlayerManager = audioPlayerManager,
                                        onCardClick = {
                                            if (selectionMode) viewModel.toggleItemSelection(itemId) else onItemClick(itemId)
                                        },
                                        onLongClick = { viewModel.toggleItemSelection(itemId) },
                                        selectionMode = selectionMode,
                                        isSelected = itemId in selection,
                                        onTogglePin = { viewModel.togglePin(itemWithDetails) },
                                        onToggleArchive = { viewModel.toggleArchive(itemWithDetails) },
                                        onDeleteItem = {
                                            viewModel.deleteItem(itemWithDetails)
                                            Toast.makeText(context, "Spostato nel cestino", Toast.LENGTH_SHORT).show()
                                        },
                                        onEditItem = { onEditItemClick(itemId) },
                                        onToggleRead = { viewModel.setRead(itemWithDetails.item, itemWithDetails.item.isUnread) },
                                        onOpened = { viewModel.markOpened(itemWithDetails.item) },
                                        linkBroken = brokenLinks[itemWithDetails.item.id].let { it != null && it == itemWithDetails.item.contentUrl },
                                        onChecklistToggle = { checklistItemId, isChecked ->
                                            viewModel.updateChecklistItem(itemWithDetails, checklistItemId, isChecked)
                                        },
                                        onOpenVideo = { url, title ->
                                            activeVideoUrl = Pair(url, title)
                                        }
                                    )
                                    }
                                }
                            }
                        }
                    }
                }
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = manualSync.syncing,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }
    }

    if (showMoveDialog) {
        MoveToFolderDialog(
            count = selection.size,
            folders = folders,
            onSelect = { folder ->
                viewModel.moveItemsToFolder(selection, folder?.id)
                Toast.makeText(context, moveMessage(selection.size, folder), Toast.LENGTH_SHORT).show()
                showMoveDialog = false
                viewModel.clearSelection()
            },
            onDismiss = { showMoveDialog = false }
        )
    }

    if (showDeleteDialog) {
        BulkDeleteDialog(
            count = selection.size,
            onConfirm = {
                viewModel.deleteItems(items.filter { it.item.id in selection })
                Toast.makeText(context, trashMessage(selection.size), Toast.LENGTH_SHORT).show()
                showDeleteDialog = false
                viewModel.clearSelection()
            },
            onDismiss = { showDeleteDialog = false }
        )
    }

    if (showTagDialog) {
        BulkTagDialog(
            tags = tags,
            selectedItems = items.filter { it.item.id in selection },
            onSetTag = { tag, add -> viewModel.setTagForItems(selection, tag.id, add) },
            onCreateTag = { name -> viewModel.createTagForItems(selection, name) },
            onDismiss = { showTagDialog = false }
        )
    }
}

private const val FILTERS_ANIM_MS = 250
private const val FEED_ANIM_MS = 180

private val MENU_SHAPE = RoundedCornerShape(16.dp)
private val PILL_SHAPE = RoundedCornerShape(8.dp)

/**
 * Looks like a Material 3 FilterChip, but without its internal transitions and animated content:
 * nine FilterChips cost ~5-6ms of composition in the first frame of returning to the feed.
 */
@Composable
private fun FilterPill(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(PILL_SHAPE)
            .then(
                if (selected) Modifier.background(colors.secondaryContainer)
                else Modifier.border(1.dp, colors.outlineVariant, PILL_SHAPE)
            )
            .selectable(selected = selected, role = Role.Button, onClick = onClick)
            .padding(start = if (leadingIcon != null) 8.dp else 16.dp, end = if (trailingIcon != null) 8.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Weight only when there is an icon to push to the end: pills in the horizontally
            // scrolling row get unbounded width, where a weighted child is measured at zero width
            modifier = if (trailingIcon != null) Modifier.weight(1f) else Modifier
        )
        if (trailingIcon != null) {
            Icon(trailingIcon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
        }
    }
}

/** Display-only checkbox with rounded corners; the enclosing menu item handles the click. */
@Composable
private fun RoundedCheckbox(checked: Boolean) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(6.dp)
    val fillColor by animateColorAsState(
        targetValue = if (checked) colors.primary else Color.Transparent,
        animationSpec = tween(FILTERS_ANIM_MS / 2),
        label = "checkboxFill"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) colors.primary else colors.onSurfaceVariant,
        animationSpec = tween(FILTERS_ANIM_MS / 2),
        label = "checkboxBorder"
    )

    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(shape)
            .background(fillColor)
            .border(2.dp, borderColor, shape),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = checked,
            enter = fadeIn(tween(FILTERS_ANIM_MS / 2)) + scaleIn(tween(FILTERS_ANIM_MS / 2)),
            exit = fadeOut(tween(FILTERS_ANIM_MS / 2)) + scaleOut(tween(FILTERS_ANIM_MS / 2))
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = colors.onPrimary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun FolderPicker(
    folders: List<Folder>,
    selectedFolderId: Long?,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedFolder = folders.find { it.id == selectedFolderId }

    Box(modifier = modifier) {
        FilterPill(
            selected = selectedFolder != null,
            onClick = { expanded = true },
            label = selectedFolder?.name ?: "Cartella",
            leadingIcon = if (selectedFolder != null) Icons.Filled.Folder else Icons.Outlined.Folder,
            trailingIcon = Icons.Default.ArrowDropDown,
            modifier = Modifier.fillMaxWidth()
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = MENU_SHAPE
        ) {
            DropdownMenuItem(
                text = { Text("Tutte le cartelle") },
                onClick = { onSelect(null); expanded = false },
                leadingIcon = {
                    Icon(
                        imageVector = if (selectedFolderId == null) Icons.Filled.FolderCopy else Icons.Outlined.FolderCopy,
                        contentDescription = null
                    )
                },
                trailingIcon = { if (selectedFolderId == null) Icon(Icons.Default.Check, contentDescription = null) }
            )
            if (folders.isEmpty()) {
                DropdownMenuItem(text = { Text("Nessuna cartella creata") }, onClick = {}, enabled = false)
            }
            FolderTree(folders).entries.forEach { (folder, depth) ->
                DropdownMenuItem(
                    text = { Text(folder.name) },
                    onClick = { onSelect(folder.id); expanded = false },
                    contentPadding = folderMenuItemPadding(depth),
                    leadingIcon = {
                        Icon(
                            imageVector = if (folder.id == selectedFolderId) Icons.Filled.Folder else Icons.Outlined.Folder,
                            contentDescription = null
                        )
                    },
                    trailingIcon = { if (folder.id == selectedFolderId) Icon(Icons.Default.Check, contentDescription = null) }
                )
            }
        }
    }
}

@Composable
private fun TagPicker(
    tags: List<Tag>,
    selectedTagIds: Set<Long>,
    onToggle: (Long) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedTags = tags.filter { it.id in selectedTagIds }
    val label = when (selectedTags.size) {
        0 -> "Etichette"
        1 -> selectedTags.first().name
        else -> "${selectedTags.size} etichette"
    }

    Box(modifier = modifier) {
        FilterPill(
            selected = selectedTags.isNotEmpty(),
            onClick = { expanded = true },
            label = label,
            leadingIcon = if (selectedTags.isNotEmpty()) Icons.AutoMirrored.Filled.Label else Icons.AutoMirrored.Outlined.Label,
            trailingIcon = Icons.Default.ArrowDropDown,
            modifier = Modifier.fillMaxWidth()
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = MENU_SHAPE
        ) {
            DropdownMenuItem(
                text = { Text("Tutte le etichette") },
                onClick = { onClear(); expanded = false },
                leadingIcon = {
                    Icon(
                        imageVector = if (selectedTags.isEmpty()) Icons.AutoMirrored.Filled.Label else Icons.AutoMirrored.Outlined.Label,
                        contentDescription = null
                    )
                },
                trailingIcon = { if (selectedTags.isEmpty()) Icon(Icons.Default.Check, contentDescription = null) }
            )
            if (tags.isEmpty()) {
                DropdownMenuItem(text = { Text("Nessuna etichetta creata") }, onClick = {}, enabled = false)
            }
            // Multi-select: the menu stays open while toggling tags
            tags.forEach { tag ->
                DropdownMenuItem(
                    text = { Text(tag.name) },
                    onClick = { onToggle(tag.id) },
                    leadingIcon = {
                        RoundedCheckbox(checked = tag.id in selectedTagIds)
                    }
                )
            }
        }
    }
}

/** Icon-only pill opening the feed order; highlighted when it isn't the default (newest first). */
@Composable
private fun SortPicker(selected: SortOrder, onSelect: (SortOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val custom = selected != SortOrder.NEWEST
    Box {
        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 32.dp)
                .clip(PILL_SHAPE)
                .then(
                    if (custom) Modifier.background(colors.secondaryContainer)
                    else Modifier.border(1.dp, colors.outlineVariant, PILL_SHAPE)
                )
                .selectable(selected = custom, role = Role.Button, onClick = { expanded = true })
                .semantics { contentDescription = "Ordina: ${selected.label}" },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Filled.Sort,
                contentDescription = null,
                tint = if (custom) colors.onSecondaryContainer else colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = MENU_SHAPE
        ) {
            SortOrder.entries.forEach { order ->
                DropdownMenuItem(
                    text = { Text(order.label) },
                    onClick = { onSelect(order); expanded = false },
                    trailingIcon = { if (order == selected) Icon(Icons.Default.Check, contentDescription = null) }
                )
            }
        }
    }
}

@Composable
private fun ThinSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    contentDescription: String
) {
    val trackWidth = 34.dp
    val thumbSize = 12.dp
    val padding = 3.dp
    val colors = MaterialTheme.colorScheme
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) trackWidth - thumbSize - padding * 2 else 0.dp,
        animationSpec = tween(FILTERS_ANIM_MS, easing = FastOutSlowInEasing),
        label = "thumbOffset"
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.primary else colors.surfaceVariant,
        animationSpec = tween(FILTERS_ANIM_MS),
        label = "trackColor"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) colors.onPrimary else colors.outline,
        animationSpec = tween(FILTERS_ANIM_MS),
        label = "thumbColor"
    )

    // Keeps a 48dp touch target around the thin track
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .toggleable(
                value = checked,
                interactionSource = null,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = trackWidth, height = thumbSize + padding * 2)
                .clip(CircleShape)
                .background(trackColor)
                .padding(padding)
        ) {
            Box(
                modifier = Modifier
                    // Lambda overload: the animation only re-lays out, it doesn't recompose
                    .offset { IntOffset(thumbOffset.roundToPx(), 0) }
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

private data class TypeFilter(
    val type: ItemType,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector
)

// Same icons as the type selection screen: outlined, filled when the filter is selected
private val TYPE_FILTERS = listOf(
    TypeFilter(ItemType.LINK, "Link", Icons.Outlined.Link, Icons.Filled.Link),
    TypeFilter(ItemType.PHOTO, "Immagini", Icons.Outlined.PhotoCamera, Icons.Filled.PhotoCamera),
    TypeFilter(ItemType.VIDEO, "Video", Icons.Outlined.Videocam, Icons.Filled.Videocam),
    TypeFilter(ItemType.AUDIO, "Audio", MicOutlined, MicFilled),
    TypeFilter(ItemType.PDF, "PDF", Icons.Outlined.PictureAsPdf, Icons.Filled.PictureAsPdf),
    TypeFilter(ItemType.CHECKLIST, "Checklist", Icons.Outlined.Checklist, Icons.Filled.Checklist),
    TypeFilter(ItemType.DRAWING, "Disegni", Icons.Outlined.Brush, Icons.Filled.Brush),
    TypeFilter(ItemType.NOTE, "Note", Icons.AutoMirrored.Outlined.Notes, Icons.AutoMirrored.Filled.Notes)
)
