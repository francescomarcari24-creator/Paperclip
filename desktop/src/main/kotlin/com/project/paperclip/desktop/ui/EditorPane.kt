package com.project.paperclip.desktop.ui

import com.project.paperclip.desktop.reminder.ReminderTimes
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationAdd
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.util.LinkPreviewFetcher
import com.project.paperclip.util.RichText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Creates or edits an item, like the phone's AddEditItemScreen: title, the content of its type
 * (Markdown note, checklist, link), folder, tags, pinned. Saving keeps createdAt (sync matches
 * items on title and createdAt) and sets updatedAt.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorPane(
    state: ArchiveState,
    itemId: Long?,
    newType: ItemType,
    onDone: (savedId: Long?) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val repository = state.repository
    val scope = rememberCoroutineScope()
    val tree by state.folderTree.collectAsState()
    val allTags by state.tags.collectAsState()

    var loaded by remember(itemId) { mutableStateOf(itemId == null) }
    var original by remember(itemId) { mutableStateOf<ArchiveItem?>(null) }
    var title by remember(itemId) { mutableStateOf(TextFieldValue("")) }
    var body by remember(itemId) { mutableStateOf(TextFieldValue("")) }
    var url by remember(itemId) { mutableStateOf("") }
    val checklist = remember(itemId) { mutableStateListOf<ChecklistItem>() }
    var folderId by remember(itemId) {
        mutableStateOf((state.section.value as? Section.InFolder)?.folderId)
    }
    val tagIds = remember(itemId) { mutableStateListOf<Long>() }
    var pinned by remember(itemId) { mutableStateOf(false) }
    var private by remember(itemId) { mutableStateOf(false) }
    // Reminder set with the item (phone: "Promemoria" row in the editor), saved with it
    var reminderMinutes by remember(itemId) { mutableStateOf<Int?>(null) }
    var reminderDays by remember(itemId) { mutableStateOf(0) }
    var reminderOpen by remember(itemId) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var duplicate by remember { mutableStateOf<ArchiveItem?>(null) }
    val titleFocus = remember { FocusRequester() }

    LaunchedEffect(itemId) {
        if (itemId == null) {
            if (newType == ItemType.CHECKLIST) checklist += ChecklistItem(text = "")
            titleFocus.requestFocus()
            return@LaunchedEffect
        }
        val details = repository.item(itemId).first() ?: return@LaunchedEffect
        val item = details.item
        original = item
        title = TextFieldValue(item.title)
        body = TextFieldValue(item.description.orEmpty())
        url = item.contentUrl.orEmpty().takeIf { item.itemType == ItemType.LINK }.orEmpty()
        checklist.clear()
        checklist += DesktopRepository.checklistFromJson(item.checklistJson)
        folderId = item.folderId
        tagIds.clear()
        tagIds += details.tags.map { it.id }
        pinned = item.isPinned
        private = item.isPrivate
        reminderMinutes = item.reminderMinutes
        reminderDays = item.reminderDays
        loaded = true
    }

    val type = original?.itemType ?: newType

    suspend fun save(allowDuplicate: Boolean) {
        val base = original
        var finalTitle = title.text.trim()
        var description = body.text.trimEnd().ifEmpty { null }
        var preview = base?.previewImageUrl
        val link = url.trim()
        if (type == ItemType.LINK) {
            if (link.isEmpty()) {
                onMessage("Inserisci l'indirizzo del link")
                return
            }
            if (!allowDuplicate) {
                repository.findLinkDuplicate(link, excludeId = base?.id ?: 0)?.let {
                    duplicate = it
                    return
                }
            }
            // New link, or its address changed: fetch the page's title, description and image
            if (base == null || base.contentUrl != link) {
                val meta = runCatching { LinkPreviewFetcher.fetchMetadata(link) }.getOrNull()
                if (meta != null) {
                    if (finalTitle.isEmpty()) finalTitle = meta.title
                    if (description == null) description = meta.description
                    preview = meta.imageUrl
                }
            }
        }
        if (finalTitle.isEmpty()) {
            finalTitle = when (type) {
                ItemType.NOTE -> RichText.strip(body.text).lineSequence().firstOrNull { it.isNotBlank() }?.take(60)
                ItemType.CHECKLIST -> checklist.firstOrNull { it.text.isNotBlank() }?.text?.take(60)
                ItemType.LINK -> link
                else -> null
            } ?: type.label
        }
        val now = System.currentTimeMillis()
        val entries = checklist.filter { it.text.isNotBlank() }
        val item = (base ?: ArchiveItem(title = finalTitle, itemType = type, createdAt = now)).copy(
            title = finalTitle,
            description = description,
            contentUrl = if (type == ItemType.LINK) link else base?.contentUrl,
            previewImageUrl = preview,
            checklistJson = if (type == ItemType.CHECKLIST) DesktopRepository.checklistToJson(entries) else base?.checklistJson,
            folderId = folderId,
            isPinned = pinned,
            isPrivate = private,
            reminderMinutes = reminderMinutes,
            reminderDays = if (reminderMinutes == null) 0 else reminderDays,
            updatedAt = now,
        )
        val id = repository.saveItemWithTags(item, tagIds.toList())
        onMessage(if (base == null) "Salvato" else "Modifiche salvate")
        onDone(id)
    }

    fun requestSave(allowDuplicate: Boolean = false) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                save(allowDuplicate)
            } finally {
                saving = false
            }
        }
    }

    Column(
        modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.S) {
                requestSave(); true
            } else false
        }
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (itemId == null) "Nuovo: " else "Modifica: ") + type.label.lowercase(),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            if (saving) CircularProgressIndicator(Modifier.padding(end = 12.dp).width(20.dp).height(20.dp), strokeWidth = 2.dp)
            TextButton(onClick = { onDone(itemId) }) { Text("Annulla") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { requestSave() }, enabled = loaded && !saving) { Text("Salva (Ctrl+S)") }
        }
        HorizontalDivider()
        if (!loaded) return@Column

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Titolo") },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth().focusRequester(titleFocus)
            )
            Spacer(Modifier.height(16.dp))

            when (type) {
                ItemType.LINK -> {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("Indirizzo") },
                        placeholder = { Text("https://…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Titolo, descrizione e immagine vengono presi dalla pagina se li lasci vuoti.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    PlainBodyField(body, { body = it }, "Descrizione")
                }
                ItemType.NOTE -> NoteField(body) { body = it }
                ItemType.CHECKLIST -> ChecklistEditor(checklist)
                else -> PlainBodyField(body, { body = it }, "Descrizione")
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))

            FolderPicker(tree, folderId) { folderId = it }
            Spacer(Modifier.height(16.dp))
            TagPicker(allTags, tagIds, onCreate = { name ->
                scope.launch {
                    val existing = allTags.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    val id = existing?.id ?: repository.saveTag(Tag(name = name))
                    if (id !in tagIds) tagIds += id
                }
            })
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.PushPin, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text("Fissato in cima", modifier = Modifier.weight(1f))
                Switch(checked = pinned, onCheckedChange = { pinned = it })
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Privato")
                    Text(
                        "Nascosto finché non sblocchi con Windows Hello (sul telefono, con il blocco schermo)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = private, onCheckedChange = { private = it })
            }
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { reminderOpen = true }.padding(vertical = 4.dp)
            ) {
                val minutes = reminderMinutes
                Icon(
                    if (minutes != null) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationAdd,
                    contentDescription = null,
                    tint = if (minutes != null) MaterialTheme.colorScheme.primary else LocalContentColor.current
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Promemoria")
                    Text(
                        if (minutes != null) ReminderTimes.describe(minutes, reminderDays)
                        else "Nessuno: clicca per ricevere una notifica con titolo e descrizione",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (minutes != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (reminderOpen) {
        ReminderDialog(
            initialMinutes = reminderMinutes,
            initialDays = reminderDays,
            onConfirm = { minutes, days ->
                reminderOpen = false
                reminderMinutes = minutes
                reminderDays = days
            },
            onRemove = reminderMinutes?.let {
                {
                    reminderOpen = false
                    reminderMinutes = null
                    reminderDays = 0
                }
            },
            onDismiss = { reminderOpen = false }
        )
    }

    duplicate?.let { existing ->
        AlertDialog(
            onDismissRequest = { duplicate = null },
            title = { Text("Link già salvato") },
            text = { Text("Questo link è già nell'archivio: \"${existing.title}\". Salvarlo di nuovo?") },
            confirmButton = { TextButton(onClick = { duplicate = null; requestSave(allowDuplicate = true) }) { Text("Salva comunque") } },
            dismissButton = {
                TextButton(onClick = { duplicate = null; state.open(existing.id) }) { Text("Apri quello salvato") }
            }
        )
    }
}

@Composable
private fun PlainBodyField(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)
    )
}

/** The note with the phone's Markdown subset, shown formatted while editing, and its toolbar. */
@Composable
private fun NoteField(value: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FormatButton("G", "Grassetto (Ctrl+B)", fontWeight = FontWeight.Bold) { onChange(RichTextEditing.wrap(value, "**")) }
            FormatButton("C", "Corsivo (Ctrl+I)", fontStyle = FontStyle.Italic) { onChange(RichTextEditing.wrap(value, "*")) }
            FormatButton("S", "Barrato", decoration = TextDecoration.LineThrough) { onChange(RichTextEditing.wrap(value, "~~")) }
            FormatButton("</>", "Codice") { onChange(RichTextEditing.wrap(value, "`")) }
            FormatButton("T1", "Titolo") { onChange(RichTextEditing.toggleLinePrefix(value, "# ")) }
            FormatButton("T2", "Sottotitolo") { onChange(RichTextEditing.toggleLinePrefix(value, "## ")) }
            FormatButton("•", "Elenco") { onChange(RichTextEditing.toggleLinePrefix(value, "- ")) }
            FormatButton("❝", "Citazione") { onChange(RichTextEditing.toggleLinePrefix(value, "> ")) }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text("Nota") },
            visualTransformation = RichText.editorTransformation,
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp).onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.B -> { onChange(RichTextEditing.wrap(value, "**")); true }
                    Key.I -> { onChange(RichTextEditing.wrap(value, "*")); true }
                    else -> false
                }
            }
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FormatButton(
    label: String,
    hint: String,
    fontWeight: FontWeight? = null,
    fontStyle: FontStyle? = null,
    decoration: TextDecoration? = null,
    onClick: () -> Unit,
) {
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(hint) } },
        state = androidx.compose.material3.rememberTooltipState()
    ) {
        OutlinedButton(onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
            Text(label, fontWeight = fontWeight, fontStyle = fontStyle, textDecoration = decoration)
        }
    }
}

@Composable
private fun ChecklistEditor(entries: MutableList<ChecklistItem>) {
    val focus = remember { mutableStateMapOfFocus() }
    var focusIndex by remember { mutableStateOf(-1) }
    Column {
        entries.forEachIndexed { index, entry ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = entry.isChecked, onCheckedChange = { entries[index] = entry.copy(isChecked = it) })
                val requester = focus.getOrPut(entry.id) { FocusRequester() }
                OutlinedTextField(
                    value = entry.text,
                    onValueChange = { entries[index] = entry.copy(text = it.replace("\n", "")) },
                    singleLine = true,
                    placeholder = { Text("Elemento") },
                    modifier = Modifier.weight(1f).focusRequester(requester).onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                            entries.add(index + 1, ChecklistItem(text = ""))
                            focusIndex = index + 1
                            true
                        } else if (event.type == KeyEventType.KeyDown && event.key == Key.Backspace && entry.text.isEmpty() && entries.size > 1) {
                            entries.removeAt(index)
                            focusIndex = (index - 1).coerceAtLeast(0)
                            true
                        } else false
                    }
                )
                IconButton(onClick = { entries.removeAt(index) }) { Icon(Icons.Outlined.Close, contentDescription = "Rimuovi") }
            }
        }
        TextButton(onClick = { entries += ChecklistItem(text = ""); focusIndex = entries.lastIndex }) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Aggiungi elemento")
        }
    }
    LaunchedEffect(focusIndex, entries.size) {
        entries.getOrNull(focusIndex)?.let { focus[it.id]?.let { requester -> runCatching { requester.requestFocus() } } }
    }
}

private fun mutableStateMapOfFocus() = mutableMapOf<String, FocusRequester>()

@Composable
private fun FolderPicker(tree: com.project.paperclip.data.model.FolderTree, folderId: Long?, onChange: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Icon(Icons.Outlined.Folder, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(folderId?.let { tree.pathLabel(it) }?.ifEmpty { null } ?: "Nessuna cartella")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Nessuna cartella") }, onClick = { open = false; onChange(null) })
            tree.entries.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(entry.folder.name, modifier = Modifier.padding(start = (entry.depth * 16).dp)) },
                    onClick = { open = false; onChange(entry.folder.id) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagPicker(allTags: List<Tag>, selected: MutableList<Long>, onCreate: (String) -> Unit) {
    var newTag by remember { mutableStateOf("") }
    Text("Tag", style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        allTags.forEach { tag ->
            FilterChip(
                selected = tag.id in selected,
                onClick = { if (tag.id in selected) selected.remove(tag.id) else selected.add(tag.id) },
                label = { Text("#${tag.name}") }
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = newTag,
            onValueChange = { newTag = it.replace("\n", "") },
            placeholder = { Text("Nuovo tag") },
            singleLine = true,
            modifier = Modifier.width(240.dp).onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && newTag.isNotBlank()) {
                    onCreate(newTag.trim().removePrefix("#")); newTag = ""; true
                } else false
            }
        )
        Spacer(Modifier.width(8.dp))
        TextButton(enabled = newTag.isNotBlank(), onClick = { onCreate(newTag.trim().removePrefix("#")); newTag = "" }) { Text("Aggiungi") }
    }
}

/** What the note toolbar does to the text: the same markers the phone's RichTextToolbar writes. */
object RichTextEditing {
    /** Wraps the selection in [marker], or removes it when already wrapped; with no selection, inserts a pair. */
    fun wrap(value: TextFieldValue, marker: String): TextFieldValue {
        val text = value.text
        val start = value.selection.min
        val end = value.selection.max
        val before = text.substring(0, start)
        val selected = text.substring(start, end)
        val after = text.substring(end)
        if (before.endsWith(marker) && after.startsWith(marker)) {
            val newText = before.dropLast(marker.length) + selected + after.drop(marker.length)
            return TextFieldValue(newText, TextRange(start - marker.length, end - marker.length))
        }
        val newText = before + marker + selected + marker + after
        return TextFieldValue(newText, TextRange(start + marker.length, end + marker.length))
    }

    /** Adds [prefix] at the start of each selected line, or removes it when every line has it. */
    fun toggleLinePrefix(value: TextFieldValue, prefix: String): TextFieldValue {
        val text = value.text
        val lineStart = text.lastIndexOf('\n', value.selection.min - 1) + 1
        val lineEnd = text.indexOf('\n', value.selection.max).let { if (it == -1) text.length else it }
        val lines = text.substring(lineStart, lineEnd).split('\n')
        val others = listOf("# ", "## ", "- ", "> ").filter { it != prefix }
        val remove = lines.all { it.startsWith(prefix) }
        val changed = lines.joinToString("\n") { line ->
            if (remove) line.removePrefix(prefix)
            else prefix + (others.firstOrNull { line.startsWith(it) }?.let { line.removePrefix(it) } ?: line)
        }
        val newText = text.substring(0, lineStart) + changed + text.substring(lineEnd)
        // Cursor at the end of the changed lines
        return TextFieldValue(newText, TextRange(lineStart + changed.length))
    }
}
