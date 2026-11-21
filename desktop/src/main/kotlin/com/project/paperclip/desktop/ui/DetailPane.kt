package com.project.paperclip.desktop.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import com.project.paperclip.desktop.readaloud.ReadAloud
import com.project.paperclip.desktop.organize.LinkChecker
import com.project.paperclip.desktop.readaloud.ReadAloudText
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NotificationAdd
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Surface
import com.project.paperclip.desktop.reminder.ReminderTimes
import com.project.paperclip.desktop.security.PrivateItems
import com.project.paperclip.desktop.security.WindowsHello
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.util.LinkUrls
import com.project.paperclip.util.RichText
import kotlinx.coroutines.launch

/** The open item: its content as each type shows it, and the phone detail's actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailPane(
    state: ArchiveState,
    itemId: Long,
    onReadOffline: (ArchiveItem) -> Unit,
    onOpenPdf: (ArchiveItem) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    onShare: (ArchiveItem) -> Unit = {},
) {
    val repository = state.repository
    val details by remember(itemId) { repository.item(itemId) }.collectAsState(initial = null)
    val content by remember(itemId) { repository.content(itemId) }.collectAsState(initial = null)
    val tree by state.folderTree.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmDelete by remember(itemId) { mutableStateOf(false) }
    var reminderOpen by remember(itemId) { mutableStateOf(false) }
    val unlocked by PrivateItems.unlocked.collectAsState()
    val speaking by ReadAloud.speaking.collectAsState()
    val brokenLinks by state.brokenLinks.collectAsState()
    val brokenUrl = brokenLinks[itemId]

    val current: ArchiveItemWithDetails = details ?: run {
        Box(modifier.fillMaxSize())
        return
    }
    val item = current.item
    val inTrash = item.deletedAt != null

    fun act(block: suspend DesktopRepository.() -> Unit) {
        scope.launch { repository.block() }
    }

    Column(modifier.fillMaxSize()) {
        // Actions
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (inTrash) {
                Action("Ripristina", Icons.Outlined.RestoreFromTrash) {
                    act { setTrashed(item, false) }
                    onMessage("Elemento ripristinato")
                }
                Action("Elimina definitivamente", Icons.Outlined.DeleteForever) { confirmDelete = true }
            } else if (!item.isPrivate || unlocked) {
                Action("Modifica (Ctrl+E)", Icons.Outlined.Edit) { state.edit(item.id, item.itemType) }
                if (item.itemType == ItemType.DRAWING || item.itemType == ItemType.PHOTO) {
                    Action(if (item.itemType == ItemType.PHOTO) "Disegna sulla foto" else "Modifica il disegno", Icons.Outlined.Brush) {
                        state.pane.value = Pane.Drawing(item.id)
                    }
                }
                Action(
                    item.reminderMinutes?.let { "Promemoria: " + ReminderTimes.describe(it, item.reminderDays) } ?: "Promemoria",
                    if (item.reminderMinutes != null) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationAdd,
                    active = item.reminderMinutes != null
                ) { reminderOpen = true }
                Action(if (item.isPinned) "Togli dai fissati" else "Fissa", Icons.Outlined.PushPin, active = item.isPinned) {
                    act { setPinned(item, !item.isPinned) }
                }
                Action(if (item.isArchived) "Togli dall'archivio" else "Archivia", if (item.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive) {
                    act { setArchived(item, !item.isArchived) }
                    onMessage(if (item.isArchived) "Tolto dall'archivio" else "Archiviato")
                }
                if (item.hasReadState) {
                    Action(
                        if (item.isUnread) "Segna come letto" else "Segna da leggere",
                        if (item.isUnread) Icons.Outlined.MarkEmailRead else Icons.Outlined.MarkEmailUnread
                    ) { act { setRead(item, item.isUnread) } }
                }
                val readable = item.itemType == ItemType.NOTE || item.itemType == ItemType.CHECKLIST ||
                    (item.itemType == ItemType.LINK && content?.articleJson != null)
                if (readable) {
                    Action(
                        if (speaking == item.id) "Ferma la lettura" else "Leggi ad alta voce",
                        if (speaking == item.id) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
                        active = speaking == item.id
                    ) {
                        if (speaking == item.id) ReadAloud.stop() else ReadAloud.speak(item.id, ReadAloudText.of(item, content))
                    }
                }
                Action("Condividi come file .paperclip", Icons.Outlined.Share) { onShare(item) }
                Action("Sposta nel cestino (Canc)", Icons.Outlined.Delete) {
                    act { setTrashed(item, true) }
                    state.closePane()
                    onMessage("Spostato nel cestino")
                }
            }
            Spacer(Modifier.weight(1f))
            Action("Chiudi (Esc)", Icons.Outlined.Close) { state.closePane() }
        }
        HorizontalDivider()

        if (item.isPrivate && !unlocked) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("Elemento privato", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Si apre dopo la verifica con Windows Hello (volto, impronta o PIN di Windows).",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = {
                    scope.launch {
                        when (PrivateItems.unlock()) {
                            WindowsHello.Result.VERIFIED -> {}
                            WindowsHello.Result.CANCELED -> onMessage("Verifica annullata")
                            WindowsHello.Result.NOT_AVAILABLE -> onMessage("Windows Hello non è configurato: impostalo in Impostazioni di Windows → Account → Opzioni di accesso")
                            WindowsHello.Result.FAILED -> onMessage("Verifica non riuscita")
                        }
                    }
                }) {
                    Icon(Icons.Outlined.LockOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Sblocca con Windows Hello")
                }
            }
            return@Column
        }
        item.reminderMinutes?.let { minutes ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Promemoria: " + ReminderTimes.describe(minutes, item.reminderDays),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).clickable { reminderOpen = true }
                )
            }
        }

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(item.itemType.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    listOfNotNull(
                        item.itemType.label,
                        "Da leggere".takeIf { item.isUnread },
                        "Archiviato".takeIf { item.isArchived },
                        "Nel cestino".takeIf { inTrash },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            SelectionContainer { Text(item.title, style = MaterialTheme.typography.headlineSmall) }
            Spacer(Modifier.height(4.dp))
            Text(
                "Creato ${formatDate(item.createdAt)}" + if (item.updatedAt - item.createdAt > 60_000) " · modificato ${formatDate(item.updatedAt)}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (item.folderId != null && current.folder != null || current.tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val folderId = item.folderId
                    if (folderId != null && current.folder != null) {
                        AssistChip(onClick = { state.select(Section.InFolder(folderId)) }, label = { Text(tree.pathLabel(folderId)) })
                    }
                    current.tags.forEach { tag ->
                        AssistChip(onClick = { state.toggleTag(tag.id) }, label = { Text("#${tag.name}") })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            when (item.itemType) {
                ItemType.LINK -> if (brokenUrl != null && brokenUrl == item.contentUrl) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Questa pagina non è più raggiungibile", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (content?.articleJson != null) "Ne hai una copia offline. Puoi cercarne una copia anche nell'Internet Archive."
                                else "Puoi cercarne una copia nell'Internet Archive.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            TextButton(onClick = { scope.launch { MediaFiles.browse(LinkChecker.waybackUrl(item.contentUrl.orEmpty())) } }) { Text("Apri l'Internet Archive") }
                        }
                    }
                }
                else -> {}
            }
            when (item.itemType) {
                ItemType.LINK -> LinkContent(item, hasOfflineCopy = content?.articleJson != null,
                    onOpen = { scope.launch { if (MediaFiles.browse(item.contentUrl.orEmpty())) repository.markOpened(item) } },
                    onReadOffline = { onReadOffline(item) })
                ItemType.CHECKLIST -> ChecklistContent(item) { entries -> act { setChecklist(item, entries) } }
                ItemType.PHOTO, ItemType.DRAWING -> item.contentUrl?.let {
                    ArchiveImage(
                        it, maxSide = 1600,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 2000.dp).clickable {
                            MediaFiles.resolve(it)?.let { file -> scope.launch { MediaFiles.openWithSystem(file) } }
                        }
                    )
                }
                else -> {}
            }

            val file = MediaFiles.resolve(item.contentUrl)
            if (item.itemType in setOf(ItemType.AUDIO, ItemType.VIDEO, ItemType.PDF, ItemType.PHOTO, ItemType.DRAWING)) {
                Spacer(Modifier.height(12.dp))
                if (file == null) {
                    Text(
                        "Il file non è su questo PC: arriva con la sincronizzazione o con un backup.",
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (item.itemType == ItemType.PDF) {
                            FilledTonalButton(onClick = { onOpenPdf(item) }) {
                                Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Leggi qui")
                            }
                        }
                        OutlinedButton(onClick = {
                            scope.launch { if (MediaFiles.openWithSystem(file)) repository.markOpened(item) }
                        }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when (item.itemType) {
                                    ItemType.AUDIO -> "Ascolta"
                                    ItemType.VIDEO -> "Guarda"
                                    else -> "Apri con…"
                                }
                            )
                        }
                        OutlinedButton(onClick = { scope.launch { MediaFiles.reveal(file) } }) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Mostra in Esplora file")
                        }
                    }
                    item.audioDurationMs?.takeIf { item.itemType == ItemType.AUDIO }?.let { ms ->
                        Spacer(Modifier.height(4.dp))
                        Text("Durata ${ms / 60000}:${"%02d".format((ms / 1000) % 60)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            val description = item.description?.takeIf { it.isNotBlank() && item.itemType != ItemType.LINK }
            if (description != null) {
                Spacer(Modifier.height(16.dp))
                SelectionContainer {
                    Text(remember(description) { RichText.render(description) }, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (item.itemType == ItemType.LINK && !item.description.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                SelectionContainer {
                    Text(item.description.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content?.text?.takeIf { it.isNotBlank() && item.itemType in setOf(ItemType.PHOTO, ItemType.AUDIO) }?.let { text ->
                Spacer(Modifier.height(16.dp))
                Text(
                    if (item.itemType == ItemType.AUDIO) "Trascrizione" else "Testo nella foto",
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(4.dp))
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }

    if (reminderOpen) {
        ReminderDialog(
            initialMinutes = item.reminderMinutes,
            initialDays = item.reminderDays,
            onConfirm = { minutes, days ->
                reminderOpen = false
                act { update(item.copy(reminderMinutes = minutes, reminderDays = days)) }
                onMessage("Promemoria: " + ReminderTimes.describe(minutes, days))
            },
            onRemove = item.reminderMinutes?.let {
                {
                    reminderOpen = false
                    act { update(item.copy(reminderMinutes = null, reminderDays = 0)) }
                    onMessage("Promemoria rimosso")
                }
            },
            onDismiss = { reminderOpen = false }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Eliminare definitivamente?") },
            text = { Text("\"${item.title}\" e i suoi file verranno eliminati. Non si può annullare.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    act { deleteForever(listOf(item)) }
                    state.closePane()
                    onMessage("Eliminato definitivamente")
                }) { Text("Elimina", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annulla") } }
        )
    }
}

@Composable
private fun LinkContent(item: ArchiveItem, hasOfflineCopy: Boolean, onOpen: () -> Unit, onReadOffline: () -> Unit) {
    item.previewImageUrl?.takeIf { it.isNotBlank() }?.let {
        ArchiveImage(it, maxSide = 1200, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp))
        Spacer(Modifier.height(12.dp))
    }
    Text(
        LinkUrls.normalize(item.contentUrl) ?: item.contentUrl.orEmpty(),
        color = MaterialTheme.colorScheme.primary,
        textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable(onClick = onOpen)
    )
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onOpen) {
            Icon(Icons.Outlined.OpenInBrowser, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Apri nel browser")
        }
        if (hasOfflineCopy) {
            OutlinedButton(onClick = onReadOffline) {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Copia offline")
            }
        }
    }
}

@Composable
private fun ChecklistContent(item: ArchiveItem, onChange: (List<com.project.paperclip.data.model.ChecklistItem>) -> Unit) {
    val entries = remember(item.checklistJson) { DesktopRepository.checklistFromJson(item.checklistJson) }
    if (entries.isEmpty()) {
        Text("La lista è vuota", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val done = entries.count { it.isChecked }
    Text("$done di ${entries.size} completati", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    entries.forEachIndexed { index, entry ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable {
                onChange(entries.toMutableList().also { it[index] = entry.copy(isChecked = !entry.isChecked) })
            }
        ) {
            Checkbox(checked = entry.isChecked, onCheckedChange = null, modifier = Modifier.padding(8.dp))
            Text(
                entry.text,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (entry.isChecked) TextDecoration.LineThrough else null,
                color = if (entry.isChecked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun Action(label: String, icon: ImageVector, active: Boolean = false, onClick: () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState()
    ) {
        IconButton(onClick = onClick) {
            Icon(icon, contentDescription = label, tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
