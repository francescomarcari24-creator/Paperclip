package com.project.paperclip.ui.highlights

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.ui.components.readableWidth
import com.project.paperclip.ui.reader.HighlightCard
import com.project.paperclip.ui.viewmodel.MainViewModel

/** One highlight as this screen lists it, from an article or a PDF. */
private data class HighlightEntry(
    val key: String,
    val color: Color,
    val text: String,
    val note: String?,
    val caption: String?
)

private data class HighlightGroup(val item: ArchiveItem, val entries: List<HighlightEntry>)

/**
 * Every highlight of the archive, grouped by item, newest change first; searchable by text
 * and note. Tapping one opens its item.
 */
@Composable
fun HighlightsScreen(
    viewModel: MainViewModel,
    onBackClick: () -> Unit,
    onItemClick: (Long) -> Unit
) {
    val items by viewModel.highlightedItems.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val groups = remember(items) { items.mapNotNull(::groupOf) }
    val shown = remember(groups, query) {
        val q = query.trim()
        if (q.isEmpty()) groups else groups.mapNotNull { group ->
            val titleMatches = group.item.title.contains(q, ignoreCase = true)
            val entries = if (titleMatches) group.entries else group.entries.filter {
                it.text.contains(q, ignoreCase = true) || it.note?.contains(q, ignoreCase = true) == true
            }
            entries.takeIf { it.isNotEmpty() }?.let { group.copy(entries = it) }
        }
    }
    val total = groups.sumOf { it.entries.size }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Evidenziazioni ($total)") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (groups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Nessuna evidenziazione.\nSeleziona del testo nella copia offline di un link o in un PDF per evidenziarlo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .readableWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Cerca nelle evidenziazioni...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Cancella")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            shown.forEach { group ->
                item(key = "item-${group.item.id}") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onItemClick(group.item.id) }
                            .padding(top = 12.dp, bottom = 4.dp)
                    ) {
                        Icon(
                            if (group.item.itemType == ItemType.PDF) Icons.Default.PictureAsPdf else Icons.Default.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = group.item.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                items(group.entries, key = { it.key }) { entry ->
                    HighlightCard(
                        color = entry.color,
                        text = entry.text,
                        note = entry.note,
                        caption = entry.caption,
                        onClick = { onItemClick(group.item.id) }
                    )
                }
            }
        }
    }
}

/** The highlights of an item in reading order; PDF strokes have no text and are left out. */
private fun groupOf(item: ArchiveItem): HighlightGroup? {
    val entries = when (item.itemType) {
        ItemType.LINK -> ArticleHighlight.sorted(ArticleHighlight.fromJson(item.highlightsJson)).map {
            HighlightEntry("${item.id}-${it.id}", Color(it.highlightColor.argb), it.text, it.note, null)
        }
        ItemType.PDF -> PdfHighlight.sorted(PdfHighlight.fromJson(item.highlightsJson)).mapNotNull { h ->
            h.text?.let { HighlightEntry("${item.id}-${h.id}", Color(h.highlightColor.argb), it, null, "Pagina ${h.page + 1}") }
        }
        else -> emptyList()
    }
    return entries.takeIf { it.isNotEmpty() }?.let { HighlightGroup(item, it) }
}
