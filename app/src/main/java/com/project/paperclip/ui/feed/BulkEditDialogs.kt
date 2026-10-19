package com.project.paperclip.ui.feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import com.project.paperclip.ui.components.AppTopBar
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.ui.components.FOLDER_INDENT
import androidx.compose.ui.unit.Dp
import com.project.paperclip.data.model.Tag

/** Picks the folder the selected items move to; "Nessuna cartella" takes them out of any folder. */
@Composable
fun MoveToFolderDialog(
    count: Int,
    folders: List<Folder>,
    onSelect: (Folder?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sposta ${itemsLabel(count)}") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                DialogRow(icon = Icons.Outlined.FolderOff, label = "Nessuna cartella", onClick = { onSelect(null) })
                if (folders.isEmpty()) {
                    Text(
                        text = "Nessuna cartella creata: puoi crearne da Cartelle & Etichette.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                FolderTree(folders).entries.forEach { (folder, depth) ->
                    DialogRow(
                        icon = Icons.Outlined.Folder,
                        label = folder.name,
                        onClick = { onSelect(folder) },
                        indent = FOLDER_INDENT * depth
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

/**
 * Adds or removes tags on all the selected items at once. A checkbox is full when every selected
 * item has the tag, half when only some do; tapping it gives the tag to all of them, or removes it
 * from all of them when they all have it.
 */
@Composable
fun BulkTagDialog(
    tags: List<Tag>,
    selectedItems: List<ArchiveItemWithDetails>,
    onSetTag: (tag: Tag, add: Boolean) -> Unit,
    onCreateTag: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newTagName by remember { mutableStateOf("") }
    val createTag = {
        if (newTagName.isNotBlank()) {
            onCreateTag(newTagName)
            newTagName = ""
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Etichette di ${itemsLabel(selectedItems.size)}") },
        text = {
            Column {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (tags.isEmpty()) {
                        Text(
                            text = "Nessuna etichetta creata: aggiungine una qui sotto.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    tags.forEach { tag ->
                        val withTag = selectedItems.count { item -> item.tags.any { it.id == tag.id } }
                        val state = when (withTag) {
                            0 -> ToggleableState.Off
                            selectedItems.size -> ToggleableState.On
                            else -> ToggleableState.Indeterminate
                        }
                        val toggle = { onSetTag(tag, state != ToggleableState.On) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = toggle)
                                .padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TriStateCheckbox(state = state, onClick = toggle)
                            Text("#${tag.name}", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it },
                        label = { Text("Nuova etichetta") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { createTag() }),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = createTag, enabled = newTagName.isNotBlank()) {
                        Icon(Icons.Default.Add, contentDescription = "Crea e assegna")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fatto") } }
    )
}

@Composable
private fun DialogRow(icon: ImageVector, label: String, onClick: () -> Unit, indent: Dp = 0.dp) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp + indent, end = 12.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * Top bar shown while items are selected, in the feed and in the archive: count, select all,
 * move to folder, tags, plus any [extraActions] of the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionTopBar(
    count: Int,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    onMoveClick: () -> Unit,
    onTagClick: () -> Unit,
    onDeleteClick: () -> Unit,
    extraActions: @Composable RowScope.() -> Unit = {}
) {
    AppTopBar(
        navigationIcon = {
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, contentDescription = "Annulla selezione")
            }
        },
        title = {
            Text(
                text = if (count == 1) "1 selezionato" else "$count selezionati",
                style = MaterialTheme.typography.titleLarge
            )
        },
        actions = {
            IconButton(onClick = onSelectAll) {
                Icon(Icons.Default.SelectAll, contentDescription = "Seleziona tutti")
            }
            extraActions()
            IconButton(onClick = onMoveClick) {
                Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Sposta in cartella")
            }
            IconButton(onClick = onTagClick) {
                Icon(Icons.AutoMirrored.Filled.Label, contentDescription = "Etichette")
            }
            IconButton(onClick = onDeleteClick) {
                Icon(Icons.Default.Delete, contentDescription = "Elimina", tint = MaterialTheme.colorScheme.error)
            }
        },
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
    )
}

/** Asks before deleting the selected items: deletion can't be undone and removes their files too. */
@Composable
fun BulkDeleteDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Elimina ${itemsLabel(count)}") },
        text = {
            Text(
                (if (count == 1) "L'elemento selezionato verrà spostato nel cestino."
                else "I $count elementi selezionati verranno spostati nel cestino.") +
                    " Potrai ripristinarli per ${ArchiveItem.TRASH_DAYS} giorni."
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Elimina", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

/** Confirmation after moving [count] items to [folder] (null: out of any folder). */
fun moveMessage(count: Int, folder: Folder?): String {
    val one = count == 1
    return if (folder != null) {
        "${if (one) "Spostato" else "Spostati"} in \"${folder.name}\""
    } else {
        if (one) "Tolto dalla cartella" else "Tolti dalle cartelle"
    }
}

/** Confirmation after moving [count] items to the trash. */
fun trashMessage(count: Int): String =
    if (count == 1) "Spostato nel cestino" else "$count elementi spostati nel cestino"

/** "1 elemento" / "3 elementi". */
fun itemsLabel(count: Int): String = if (count == 1) "1 elemento" else "$count elementi"
