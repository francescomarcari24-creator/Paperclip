package com.project.paperclip.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.DesktopSettings
import com.project.paperclip.desktop.SortOrder
import com.project.paperclip.desktop.security.PrivateItems
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.util.LinkUrls
import com.project.paperclip.util.RichText

/** Same as FEED_COLUMN_MIN_WIDTH in :app: columns are added as the pane widens. */
private val FEED_COLUMN_MIN_WIDTH = 260.dp

@Composable
fun FeedPane(
    state: ArchiveState,
    searchFocus: FocusRequester,
    syncing: Boolean,
    onSyncNow: () -> Unit,
    onEmptyTrash: () -> Unit,
    onShareItems: (Set<Long>) -> Unit = {},
    onMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val items by state.items.collectAsState()
    val section by state.section.collectAsState()
    val tree by state.folderTree.collectAsState()
    val pane by state.pane.collectAsState()
    val openId = when (val p = pane) {
        is Pane.Detail -> p.itemId
        is Pane.Editor -> p.itemId
        is Pane.Reader -> p.itemId
        is Pane.Pdf -> p.itemId
        is Pane.Drawing -> p.itemId
        else -> null
    }

    Column(modifier.fillMaxSize()) {
        val selectedIds by state.selected.collectAsState()
        val broken by state.brokenLinks.collectAsState()
        FeedToolbar(state, searchFocus, syncing, onSyncNow)
        if (selectedIds.isNotEmpty()) BulkBar(state, onShareItems, onMessage)
        if (section == Section.Trash && items.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Gli elementi restano nel cestino per ${com.project.paperclip.data.model.ArchiveItem.TRASH_DAYS} giorni, poi vengono eliminati.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onEmptyTrash) { Text("Svuota cestino") }
            }
        }
        // Riscopri only above the plain feed, as on the phone
        val resurfaced by state.resurfaced.collectAsState()
        val query by state.query.collectAsState()
        val tagFilter by state.tagFilter.collectAsState()
        val typeFilter by state.typeFilter.collectAsState()
        if (section == Section.All && query.isBlank() && tagFilter.isEmpty() && typeFilter == null) {
            ResurfaceRow(resurfaced) { state.open(it.id) }
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    emptyMessage(section, state.query.value.isNotBlank()),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Adaptive(FEED_COLUMN_MIN_WIDTH),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalItemSpacing = 12.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.item.id }) { details ->
                    val id = details.item.id
                    ItemCard(
                        details, tree,
                        selected = id == openId || id in selectedIds,
                        checked = id in selectedIds,
                        broken = broken[id]?.let { it == details.item.contentUrl } == true,
                    ) { ctrl, shift -> state.click(id, ctrl, shift) }
                }
            }
        }
    }
}

private fun emptyMessage(section: Section, searching: Boolean) = when {
    searching -> "Nessun risultato"
    section == Section.Trash -> "Il cestino è vuoto"
    section == Section.Archive -> "Nessun elemento archiviato"
    section == Section.Pinned -> "Nessun elemento fissato"
    section == Section.Unread -> "Niente da leggere"
    section is Section.InFolder -> "La cartella è vuota"
    else -> "L'archivio è vuoto. Crea un elemento, importa un backup o sincronizza il telefono."
}

@Composable
private fun FeedToolbar(state: ArchiveState, searchFocus: FocusRequester, syncing: Boolean, onSyncNow: () -> Unit) {
    val query by state.query.collectAsState()
    val type by state.typeFilter.collectAsState()
    val order by state.sortOrder.collectAsState()
    var sortMenu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { state.query.value = it },
                placeholder = { Text("Cerca nell'archivio (Ctrl+F)") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { state.query.value = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Cancella") }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.weight(1f).focusRequester(searchFocus)
            )
            Spacer(Modifier.width(8.dp))
            if (syncing) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onSyncNow) {
                    Icon(androidx.compose.material.icons.Icons.Outlined.Sync, contentDescription = "Sincronizza ora")
                }
            }
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Ordina") }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    SortOrder.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(if (option == order) "✓  ${option.label}" else "     ${option.label}") },
                            onClick = { sortMenu = false; DesktopSettings.setSortOrder(option) }
                        )
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ItemType.entries.forEach { option ->
                FilterChip(
                    selected = type == option,
                    onClick = { state.typeFilter.value = if (type == option) null else option },
                    label = { Text(option.label) },
                    leadingIcon = { Icon(option.icon, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
        }
    }
}

/** A feed card, close to the phone's: type and state, title, a preview of the content, folder and tags. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemCard(
    details: ArchiveItemWithDetails,
    tree: FolderTree,
    selected: Boolean,
    checked: Boolean = false,
    broken: Boolean = false,
    onClick: (ctrl: Boolean, shift: Boolean) -> Unit,
) {
    val item = details.item
    val windowInfo = LocalWindowInfo.current
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth().clickable {
            onClick(windowInfo.keyboardModifiers.isCtrlPressed, windowInfo.keyboardModifiers.isShiftPressed)
        },
    ) {
        // Locked private items show nothing of themselves (Windows Hello unlocks them)
        val unlocked by PrivateItems.unlocked.collectAsState()
        if (item.isPrivate && !unlocked) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text("Elemento privato", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Card
        }
        val image = when (item.itemType) {
            ItemType.PHOTO, ItemType.DRAWING -> item.contentUrl
            ItemType.LINK -> item.previewImageUrl
            else -> null
        }
        image?.takeIf { it.isNotBlank() }?.let {
            ArchiveImage(it, maxSide = 600, modifier = Modifier.fillMaxWidth().height(150.dp))
        }
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(item.itemType.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    listOfNotNull(item.itemType.label, "Da leggere".takeIf { item.isUnread }, formatDate(item.createdAt)).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (item.isPinned) Icon(Icons.Outlined.PushPin, contentDescription = "Fissato", modifier = Modifier.size(16.dp))
                if (checked) Icon(Icons.Outlined.CheckCircle, contentDescription = "Selezionato", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (broken) {
                Text("Non raggiungibile", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            }
            val preview: AnnotatedString? = when (item.itemType) {
                ItemType.LINK -> (item.description?.takeIf { it.isNotBlank() } ?: LinkUrls.normalize(item.contentUrl))?.let(::AnnotatedString)
                ItemType.CHECKLIST -> DesktopRepository.checklistFromJson(item.checklistJson)
                    .takeIf { it.isNotEmpty() }
                    ?.let { entries -> AnnotatedString(entries.take(6).joinToString("\n") { (if (it.isChecked) "☑ " else "☐ ") + it.text }) }
                else -> item.description?.takeIf { it.isNotBlank() }?.let { remember(it) { RichText.render(it) } }
            }
            if (preview != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val folderId = item.folderId
            if ((folderId != null && details.folder != null) || details.tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (folderId != null && details.folder != null) {
                        Text(
                            "📁 " + tree.pathLabel(folderId),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    details.tags.forEach { tag ->
                        Text("#${tag.name}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
        }
    }
}
