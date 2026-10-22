package com.project.paperclip.wear.ui

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star as StarOutlined
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.project.paperclip.wear.PhoneClient
import com.project.paperclip.wear.WearItemDetail
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * An item opened from the feed, with the phone's detail actions except sharing: checklist
 * entries, editing, pin, reminder, archive and delete. Every change is applied on the phone,
 * then the item is reloaded from it.
 */
@Composable
fun ItemDetailScreen(
    itemId: Long,
    phoneClient: PhoneClient,
    onOpenReminder: () -> Unit,
    onChanged: () -> Unit,
    onClosed: () -> Unit,
    /** This checklist is the one the "Elenco" tile shows. */
    inTile: Boolean = false,
    onSetInTile: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reloadKey by remember { mutableIntStateOf(0) }
    var item by remember { mutableStateOf<WearItemDetail?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    // The phone is reading this item aloud (asked from here)
    var reading by remember { mutableStateOf(false) }

    LaunchedEffect(itemId, reloadKey) {
        item = phoneClient.loadItem(itemId)
        loaded = true
    }

    /** Sends a change; on success reloads the item (or closes it) and refreshes the feed. */
    fun change(op: String, closeAfter: Boolean = false, fields: JSONObject.() -> Unit = {}) {
        scope.launch {
            if (phoneClient.update(itemId, op, fields)) {
                onChanged()
                if (closeAfter) onClosed() else reloadKey++
            } else {
                Toast.makeText(context, "Telefono non raggiungibile", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val editTitle = rememberTextInput { text -> change("title") { put("title", text) } }
    val editText = rememberTextInput { text -> change("description") { put("description", text) } }
    val addCheck = rememberTextInput { text -> change("addCheck") { put("text", text) } }

    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        val current = item
        when {
            !loaded -> CenteredMessage { CircularProgressIndicator() }
            current == null -> CenteredMessage { Text("Elemento non disponibile", textAlign = TextAlign.Center) }
            else -> TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
                item { ListHeader { Text(current.title, textAlign = TextAlign.Center) } }
                item {
                    Text(
                        text = typeLabel(current.type) + " · " + DATE_FORMAT.format(Date(current.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                current.site?.let { site ->
                    item {
                        Text(
                            site,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (current.type == "AUDIO") {
                    item { AudioPlayButton(current.id, current.audioDurationMs, phoneClient) }
                    // Made on the phone (its audio detail): read here instead of listening
                    current.transcript?.let { transcript ->
                        item { ListHeader { Text("Trascrizione") } }
                        item {
                            Text(
                                transcript,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                if (current.type == "PHOTO") {
                    item { PhotoView(current.id, phoneClient) }
                }
                current.description?.let { description ->
                    item {
                        Text(
                            description,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                items(current.checklist, key = { it.id }) { check ->
                    CheckboxButton(
                        checked = check.checked,
                        onCheckedChange = { checked ->
                            // Shown at once; the reload from the phone confirms it
                            item = current.copy(checklist = current.checklist.map {
                                if (it.id == check.id) it.copy(checked = checked) else it
                            })
                            change("check") { put("checkId", check.id); put("checked", checked) }
                        },
                        label = { Text(check.text) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (current.type == "CHECKLIST") {
                    item {
                        FilledTonalButton(
                            onClick = { addCheck("Nuova voce") },
                            icon = { Icon(Icons.Default.Add, contentDescription = null) },
                            label = { Text("Aggiungi voce") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        // The "Elenco" tile: entries ticked from the tiles, without opening the app
                        FilledTonalButton(
                            onClick = {
                                onSetInTile(!inTile)
                                Toast.makeText(
                                    context,
                                    if (inTile) "Il riquadro mostrerà la prima checklist del feed" else "Mostrata nel riquadro Elenco",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            icon = { Icon(if (inTile) Icons.Default.Close else Icons.AutoMirrored.Filled.List, contentDescription = null) },
                            label = { Text(if (inTile) "Togli dal riquadro" else "Mostra nel riquadro") },
                            secondaryLabel = { Text("Riquadro Elenco") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                item { ListHeader { Text("Azioni") } }
                if (current.type == "NOTE") {
                    item {
                        FilledTonalButton(
                            onClick = { editText("Nuovo testo della nota") },
                            icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            label = { Text("Modifica testo") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (current.unread || current.type == "LINK") {
                    item {
                        FilledTonalButton(
                            onClick = { change("read") { put("read", current.unread) } },
                            icon = { Icon(Icons.Default.Check, contentDescription = null) },
                            label = { Text(if (current.unread) "Segna come letto" else "Segna da leggere") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                // A link: its offline copy, read by the phone
                if (current.type == "NOTE" || current.type == "CHECKLIST" || current.hasArticle) {
                    item {
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    val ok = phoneClient.update(itemId, if (reading) "readAloudStop" else "readAloud")
                                    if (ok) reading = !reading
                                    else Toast.makeText(context, "Telefono non raggiungibile", Toast.LENGTH_SHORT).show()
                                }
                            },
                            icon = { Icon(if (reading) Icons.Default.Close else Icons.Default.PlayArrow, contentDescription = null) },
                            label = { Text(if (reading) "Ferma lettura" else "Leggi sul telefono") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                item {
                    FilledTonalButton(
                        onClick = { editTitle("Nuovo titolo") },
                        icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        label = { Text("Modifica titolo") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = { change("pin") { put("pinned", !current.pinned) } },
                        icon = { Icon(if (current.pinned) Icons.Default.Star else Icons.Outlined.StarOutlined, contentDescription = null) },
                        label = { Text(if (current.pinned) "Rimuovi dai fissati" else "Fissa in alto") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = onOpenReminder,
                        icon = { Icon(Icons.Default.Notifications, contentDescription = null) },
                        label = { Text("Promemoria") },
                        secondaryLabel = {
                            Text(current.reminderMinutes?.let { describeReminder(it, current.reminderDays) } ?: "Nessuno")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = { change("archive", closeAfter = true) },
                        icon = { Icon(ArchiveIcon, contentDescription = null) },
                        label = { Text("Archivia") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Button(
                        onClick = { showDeleteDialog = true },
                        icon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        label = { Text("Elimina") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            iconColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    AlertDialog(
        visible = showDeleteDialog,
        onDismissRequest = { showDeleteDialog = false },
        title = { Text("Eliminare l'elemento?") },
        text = { Text("Finirà nel cestino del telefono, da cui si può recuperare.") },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(onClick = {
                showDeleteDialog = false
                change("delete", closeAfter = true)
            })
        },
        dismissButton = {
            AlertDialogDefaults.DismissButton(onClick = { showDeleteDialog = false })
        }
    )
}

private val DATE_FORMAT = SimpleDateFormat("d MMM yyyy", Locale.ITALIAN)
