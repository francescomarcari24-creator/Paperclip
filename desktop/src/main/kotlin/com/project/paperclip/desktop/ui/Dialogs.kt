package com.project.paperclip.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree

/**
 * Creates a folder (inside [parent] if given) or edits [editing]: name and parent. A folder
 * can't move inside itself or its subfolders. Deleting moves its content up one level.
 */
@Composable
fun FolderDialog(
    tree: FolderTree,
    editing: Folder?,
    parent: Folder?,
    onSave: (Folder) -> Unit,
    onDelete: (Folder) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(editing?.name.orEmpty()) }
    var parentId by remember { mutableStateOf(editing?.parentId ?: parent?.id) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val excluded = editing?.let { tree.withDescendants(it.id) }.orEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "Nuova cartella" else "Modifica cartella") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it.replace("\n", "") }, label = { Text("Nome") }, singleLine = true)
                Spacer(Modifier.height(12.dp))
                Text("Dentro a", style = MaterialTheme.typography.labelLarge)
                Box {
                    OutlinedButton(onClick = { menu = true }) {
                        Text(parentId?.let { tree.pathLabel(it) }?.ifEmpty { null } ?: "Nessuna (livello principale)")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Nessuna (livello principale)") }, onClick = { menu = false; parentId = null })
                        tree.entries.filter { it.folder.id !in excluded }.forEach { entry ->
                            DropdownMenuItem(
                                text = { Text(entry.folder.name, modifier = Modifier.padding(start = (entry.depth * 16).dp)) },
                                onClick = { menu = false; parentId = entry.folder.id }
                            )
                        }
                    }
                }
                if (editing != null) {
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { confirmDelete = true }) { Text("Elimina cartella", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val folder = editing?.copy(name = name.trim(), parentId = parentId) ?: Folder(name = name.trim(), parentId = parentId)
                onSave(folder)
            }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )

    if (confirmDelete && editing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Eliminare \"${editing.name}\"?") },
            text = { Text("Le sue sottocartelle e i suoi elementi passano nella cartella che la contiene. Gli elementi non vengono eliminati.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(editing) }) { Text("Elimina", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annulla") } }
        )
    }
}

/** Asks the password of an encrypted backup. */
@Composable
fun PasswordDialog(wrongPassword: Boolean, onConfirm: (CharArray) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Backup protetto") },
        text = {
            Column {
                Text("Inserisci la password del backup.")
                Spacer(Modifier.height(12.dp))
                OutlinedSecureTextField(
                    state = state,
                    label = { Text("Password") },
                    isError = wrongPassword,
                    supportingText = if (wrongPassword) {
                        { Text("Password errata") }
                    } else null
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(state.text.toString().toCharArray()) }) { Text("Ripristina") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

/** A yes/no question before something that can't be undone. */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}
