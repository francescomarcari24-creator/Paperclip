package com.project.paperclip.desktop.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.desktop.resurface.Resurface
import com.project.paperclip.desktop.resurface.ResurfaceSettings
import com.project.paperclip.desktop.security.PrivateItems

/** "Riscopri" above the plain feed (phone: `ResurfaceSection`): today's old items, put away with "Visti". */
@Composable
fun ResurfaceRow(items: List<ArchiveItem>, onOpen: (ArchiveItem) -> Unit) {
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Riscopri", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { Resurface.dismissAll() }) { Text("Visti tutti") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items.forEach { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.width(260.dp).clickable { onOpen(item) }
                ) {
                    Row(Modifier.padding(start = 14.dp, top = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(item.itemType.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${item.itemType.label} · ${formatDate(item.createdAt)}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { Resurface.dismiss(item.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Visto", modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        item.title.ifBlank { item.itemType.label },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                    )
                }
            }
        }
    }
}

/** One highlight in the list, whichever kind. */
private data class HighlightEntry(val item: ArchiveItem, val text: String, val note: String?, val color: Long, val where: String?)

/**
 * "Evidenziazioni" (phone: `ui/highlights/`): every highlight of articles and PDFs, newest item
 * first; a click opens it in its reader.
 */
@Composable
fun HighlightsPane(state: ArchiveState, onOpen: (ArchiveItem) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val items by remember { state.repository.highlightedItems() }.collectAsState(initial = emptyList())
    val unlocked by PrivateItems.unlocked.collectAsState()
    val groups = remember(items, unlocked) {
        items.filter { unlocked || !it.isPrivate }.mapNotNull { item ->
            val entries = when (item.itemType) {
                ItemType.LINK -> ArticleHighlight.sorted(ArticleHighlight.fromJson(item.highlightsJson))
                    .map { HighlightEntry(item, it.text, it.note, it.highlightColor.argb, null) }
                ItemType.PDF -> PdfHighlight.sorted(PdfHighlight.fromJson(item.highlightsJson)).filter { !it.text.isNullOrBlank() }
                    .map { HighlightEntry(item, it.text!!, null, it.highlightColor.argb, "Pagina ${it.page + 1}") }
                else -> emptyList()
            }
            entries.takeIf { it.isNotEmpty() }?.let { item to it }
        }
    }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Evidenziazioni", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Chiudi") }
        }
        HorizontalDivider()
        if (groups.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Nessuna evidenziazione. Seleziona del testo nella copia offline di un link o in un PDF per evidenziarlo.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            items(groups, key = { it.first.id }) { (item, entries) ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onOpen(item) }) {
                        Icon(item.itemType.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(8.dp))
                    entries.forEach { entry ->
                        Row(Modifier.fillMaxWidth().clickable { onOpen(item) }.padding(vertical = 6.dp)) {
                            Box(Modifier.width(4.dp).height(40.dp).background(Color(entry.color)))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                                entry.note?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                                }
                                entry.where?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Riscopri" settings (phone: the same choices). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResurfaceSettingsCard() {
    val settings by Resurface.settings.collectAsState()
    SettingsCard("Riscopri", "Ogni giorno qualche elemento vecchio torna in cima al feed, perché l'archivio non diventi un posto dove le cose si dimenticano.") {
        SwitchRow("Mostra Riscopri", checked = settings.enabled, onChange = { Resurface.setSettings(settings.copy(enabled = it)) })
        if (settings.enabled) {
            Spacer(Modifier.height(8.dp))
            Text("Quanti al giorno", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResurfaceSettings.COUNT_OPTIONS.forEach { n ->
                    FilterChip(selected = settings.count == n, onClick = { Resurface.setSettings(settings.copy(count = n)) }, label = { Text("$n") })
                }
            }
            Text("Salvati da almeno", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResurfaceSettings.AGE_OPTIONS.forEach { (days, label) ->
                    FilterChip(selected = settings.minAgeDays == days, onClick = { Resurface.setSettings(settings.copy(minAgeDays = days)) }, label = { Text(label) })
                }
            }
            Text("Tipi", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ItemType.entries.forEach { type ->
                    FilterChip(
                        selected = type in settings.types,
                        onClick = {
                            val types = if (type in settings.types) settings.types - type else settings.types + type
                            if (types.isNotEmpty()) Resurface.setSettings(settings.copy(types = types))
                        },
                        label = { Text(type.label) }
                    )
                }
            }
            SwitchRow("Anche gli archiviati", checked = settings.includeArchived, onChange = { Resurface.setSettings(settings.copy(includeArchived = it)) })
        }
    }
}
