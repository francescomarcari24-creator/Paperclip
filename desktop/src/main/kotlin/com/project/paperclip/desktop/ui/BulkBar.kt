package com.project.paperclip.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Actions on the selected items (phone: the selection bar and `BulkEditDialogs`): move to a
 * folder, add or remove a tag, pin, archive, trash, share. Esc or the cross ends the selection.
 */
@Composable
fun BulkBar(state: ArchiveState, onShare: (Set<Long>) -> Unit, onMessage: (String) -> Unit) {
    val selected by state.selected.collectAsState()
    val section by state.section.collectAsState()
    val tree by state.folderTree.collectAsState()
    val tags by state.tags.collectAsState()
    val scope = rememberCoroutineScope()
    val repository = state.repository
    var folderMenu by remember { mutableStateOf(false) }
    var addTagMenu by remember { mutableStateOf(false) }
    var removeTagMenu by remember { mutableStateOf(false) }
    val ids = selected
    val count = ids.size

    fun act(message: String, block: suspend () -> Unit) {
        scope.launch {
            block()
            onMessage(message)
        }
    }

    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = MaterialTheme.shapes.large) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { state.clearSelection() }) { Icon(Icons.Outlined.Close, contentDescription = "Annulla la selezione (Esc)") }
            Text(if (count == 1) "1 selezionato" else "$count selezionati", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { state.selectAll() }) { Icon(Icons.Outlined.SelectAll, contentDescription = "Seleziona tutti") }
            if (section == Section.Trash) {
                IconButton(onClick = {
                    act("Ripristinati: $count") { repository.setItemsTrashed(ids, false) }
                    state.clearSelection()
                }) { Icon(Icons.Outlined.RestoreFromTrash, contentDescription = "Ripristina") }
                return@Row
            }
            Box {
                IconButton(onClick = { folderMenu = true }) { Icon(Icons.Outlined.DriveFileMove, contentDescription = "Sposta in una cartella") }
                DropdownMenu(expanded = folderMenu, onDismissRequest = { folderMenu = false }) {
                    DropdownMenuItem(text = { Text("Nessuna cartella") }, onClick = {
                        folderMenu = false
                        act("Tolti dalla cartella") { repository.moveItemsToFolder(ids, null) }
                    })
                    tree.entries.forEach { entry ->
                        DropdownMenuItem(
                            text = { Text(entry.folder.name, modifier = Modifier.padding(start = (entry.depth * 16).dp)) },
                            onClick = {
                                folderMenu = false
                                act("Spostati in ${entry.folder.name}") { repository.moveItemsToFolder(ids, entry.folder.id) }
                            }
                        )
                    }
                }
            }
            Box {
                IconButton(onClick = { addTagMenu = true }) { Icon(Icons.Outlined.LocalOffer, contentDescription = "Aggiungi o togli un tag") }
                DropdownMenu(expanded = addTagMenu, onDismissRequest = { addTagMenu = false }) {
                    if (tags.isEmpty()) DropdownMenuItem(text = { Text("Nessun tag: creane uno dall'editor") }, onClick = { addTagMenu = false })
                    tags.forEach { tag ->
                        DropdownMenuItem(text = { Text("Aggiungi #${tag.name}") }, onClick = {
                            addTagMenu = false
                            act("Aggiunto #${tag.name}") { repository.addTagToItems(ids, tag.id) }
                        })
                    }
                    if (tags.isNotEmpty()) {
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Togli un tag…") }, onClick = { addTagMenu = false; removeTagMenu = true })
                    }
                }
                DropdownMenu(expanded = removeTagMenu, onDismissRequest = { removeTagMenu = false }) {
                    tags.forEach { tag ->
                        DropdownMenuItem(text = { Text("Togli #${tag.name}") }, onClick = {
                            removeTagMenu = false
                            act("Tolto #${tag.name}") { repository.removeTagFromItems(ids, tag.id) }
                        })
                    }
                }
            }
            IconButton(onClick = { act("Fissati: $count") { repository.setItemsPinned(ids, true) } }) {
                Icon(Icons.Outlined.PushPin, contentDescription = "Fissa")
            }
            if (section == Section.Archive) {
                IconButton(onClick = {
                    act("Tolti dall'archivio: $count") { repository.setItemsArchived(ids, false) }
                    state.clearSelection()
                }) { Icon(Icons.Outlined.Unarchive, contentDescription = "Togli dall'archivio") }
            } else {
                IconButton(onClick = {
                    act("Archiviati: $count") { repository.setItemsArchived(ids, true) }
                    state.clearSelection()
                }) { Icon(Icons.Outlined.Archive, contentDescription = "Archivia") }
            }
            IconButton(onClick = { onShare(ids) }) { Icon(Icons.Outlined.Share, contentDescription = "Condividi come file .paperclip") }
            IconButton(onClick = {
                act("Spostati nel cestino: $count") { repository.setItemsTrashed(ids, true) }
                state.clearSelection()
                state.closePane()
            }) { Icon(Icons.Outlined.Delete, contentDescription = "Sposta nel cestino") }
            Spacer(Modifier.width(4.dp))
        }
    }
}
