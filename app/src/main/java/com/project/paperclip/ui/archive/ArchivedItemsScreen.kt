package com.project.paperclip.ui.archive

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.linkcheck.LinkChecker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.project.paperclip.ui.components.FEED_COLUMN_MIN_WIDTH
import com.project.paperclip.ui.components.FeedCard
import com.project.paperclip.ui.feed.BulkDeleteDialog
import com.project.paperclip.ui.feed.BulkTagDialog
import com.project.paperclip.ui.feed.MoveToFolderDialog
import com.project.paperclip.ui.feed.SelectionTopBar
import com.project.paperclip.ui.feed.moveMessage
import com.project.paperclip.ui.feed.trashMessage
import com.project.paperclip.ui.video.InAppVideoViewerScreen
import com.project.paperclip.ui.viewmodel.MainViewModel
import com.project.paperclip.util.AudioPlayerManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchivedItemsScreen(
    viewModel: MainViewModel,
    audioPlayerManager: AudioPlayerManager,
    onBackClick: () -> Unit,
    onItemClick: (Long) -> Unit,
    onEditItemClick: (Long) -> Unit,
    onOpenTrashClick: () -> Unit
) {
    val archivedItems by viewModel.archivedItems.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val tags by viewModel.tags.collectAsState()
    var activeVideoUrl by remember { mutableStateOf<Pair<String, String>?>(null) }

    // The selection is shared with the feed: start and leave the archive with none.
    // A rotation also disposes the screen, but the selection must survive it.
    val activity = LocalActivity.current
    DisposableEffect(Unit) {
        onDispose {
            if (activity?.isChangingConfigurations != true) viewModel.clearSelection()
        }
    }

    if (activeVideoUrl != null) {
        InAppVideoViewerScreen(
            videoPath = activeVideoUrl!!.first,
            title = activeVideoUrl!!.second,
            onBackClick = { activeVideoUrl = null }
        )
        return
    }

    // Only archived items still shown count: a restore removes them from this list
    val selectedIds by viewModel.selectedItemIds.collectAsState()
    val visibleIds = remember(archivedItems) { archivedItems.map { it.item.id }.toSet() }
    val selection = remember(selectedIds, visibleIds) { selectedIds.filterTo(mutableSetOf()) { it in visibleIds } }
    val selectionMode = selection.isNotEmpty()
    var showMoveDialog by remember { mutableStateOf(false) }
    var showTagDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Links found broken by the weekly check (LinkChecker), by item id
    val brokenLinks by remember { LinkChecker.brokenFlow(context.applicationContext) }.collectAsState(initial = emptyMap())
    BackHandler(enabled = selectionMode) { viewModel.clearSelection() }

    Scaffold(
        topBar = {
            if (selectionMode) {
                SelectionTopBar(
                    count = selection.size,
                    onClear = viewModel::clearSelection,
                    onSelectAll = { viewModel.selectItems(visibleIds) },
                    onMoveClick = { showMoveDialog = true },
                    onTagClick = { showTagDialog = true },
                    onDeleteClick = { showDeleteDialog = true },
                    extraActions = {
                        IconButton(onClick = {
                            viewModel.setItemsArchived(selection, archived = false)
                            val message = if (selection.size == 1) "Ripristinato nel feed" else "Ripristinati nel feed"
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            viewModel.clearSelection()
                        }) {
                            Icon(Icons.Default.Unarchive, contentDescription = "Ripristina nel feed")
                        }
                    }
                )
            } else {
                AppTopBar(
                    title = { Text("Archivio Storico (${archivedItems.size})") },
                    navigationIcon = {
                        IconButton(onClick = onBackClick) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenTrashClick) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Cestino")
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (archivedItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Nessun elemento nell'archivio storico",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Gli elementi che archivi dalla schermata di dettaglio compariranno qui.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            } else {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Adaptive(FEED_COLUMN_MIN_WIDTH),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = archivedItems,
                        key = { it.item.id }
                    ) { itemWithDetails ->
                        val itemId = itemWithDetails.item.id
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
                                Toast.makeText(context, trashMessage(1), Toast.LENGTH_SHORT).show()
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
                viewModel.deleteItems(archivedItems.filter { it.item.id in selection })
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
            selectedItems = archivedItems.filter { it.item.id in selection },
            onSetTag = { tag, add -> viewModel.setTagForItems(selection, tag.id, add) },
            onCreateTag = { name -> viewModel.createTagForItems(selection, name) },
            onDismiss = { showTagDialog = false }
        )
    }
}
