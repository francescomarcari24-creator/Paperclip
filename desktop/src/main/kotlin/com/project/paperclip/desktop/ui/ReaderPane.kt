package com.project.paperclip.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FormatColorText
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import com.project.paperclip.desktop.readaloud.ReadAloud
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.data.model.HighlightColor
import com.project.paperclip.desktop.DesktopSettings
import com.project.paperclip.desktop.reader.Article
import com.project.paperclip.desktop.reader.ArticleLayout
import kotlinx.coroutines.launch

/** Look of the reader, kept in the desktop's settings (the phone has its own ReaderSettings). */
private enum class ReaderTheme(val label: String, val background: Color?, val text: Color?) {
    APP("Come l'app", null, null),
    LIGHT("Chiaro", Color(0xFFFFFFFF), Color(0xFF1C1B1F)),
    SEPIA("Seppia", Color(0xFFF4ECD8), Color(0xFF3B2F20)),
    DARK("Scuro", Color(0xFF121212), Color(0xFFE6E1E5)),
}

private enum class ReaderFont(val label: String, val family: FontFamily) {
    SERIF("Con grazie", FontFamily.Serif),
    SANS("Senza grazie", FontFamily.SansSerif),
}

/**
 * The offline copy of a link, as the phone's offline reader: the article without scripts, its
 * highlights (select text, then a color or "Nota"; click a highlight to change it) and the
 * reading settings. Highlights are saved on the item and sync with the phone.
 */
@Composable
fun ReaderPane(state: ArchiveState, itemId: Long, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val repository = state.repository
    val details by remember(itemId) { repository.item(itemId) }.collectAsState(initial = null)
    val content by remember(itemId) { repository.content(itemId) }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val item = details?.item

    var fontSize by remember { mutableStateOf(DesktopSettings.get("readerSize")?.toFloatOrNull() ?: 18f) }
    var font by remember { mutableStateOf(DesktopSettings.get("readerFont")?.let { runCatching { ReaderFont.valueOf(it) }.getOrNull() } ?: ReaderFont.SERIF) }
    var theme by remember { mutableStateOf(DesktopSettings.get("readerTheme")?.let { runCatching { ReaderTheme.valueOf(it) }.getOrNull() } ?: ReaderTheme.APP) }
    val background = theme.background ?: MaterialTheme.colorScheme.surface
    val textColor = theme.text ?: MaterialTheme.colorScheme.onSurface
    val secondary = textColor.copy(alpha = 0.65f)
    val link = if (theme == ReaderTheme.DARK || (theme == ReaderTheme.APP && background.luminance() < 0.5f)) Color(0xFF9FC1FF) else Color(0xFF1A5FB4)

    val article = remember(content?.articleJson) { Article.fromJson(content?.articleJson) }
    val layout = remember(article, link, secondary) {
        article?.let { ArticleLayout.of(it, item?.contentUrl ?: "about:blank", link, secondary) }
    }
    val highlights = remember(item?.highlightsJson) { ArticleHighlight.sorted(ArticleHighlight.fromJson(item?.highlightsJson)) }
    val located = remember(layout, highlights) { layout?.let { l -> highlights.mapNotNull { h -> l.locate(h)?.let { h to it } } }.orEmpty() }

    // The selection in each text block, by block index
    val selections = remember(layout) { mutableStateMapOf<Int, TextRange>() }
    var activeBlock by remember(layout) { mutableStateOf(-1) }
    var opened by remember { mutableStateOf<ArticleHighlight?>(null) }
    var noteFor by remember { mutableStateOf<ArticleHighlight?>(null) }
    var showList by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    fun save(list: List<ArticleHighlight>) {
        val current = item ?: return
        scope.launch { repository.update(current.copy(highlightsJson = ArticleHighlight.toJson(list))) }
    }

    fun selectedHighlight(): ArticleHighlight? {
        val l = layout ?: return null
        val block = l.blocks.getOrNull(activeBlock) as? ArticleLayout.Block.Text ?: return null
        val sel = selections[activeBlock] ?: return null
        if (sel.collapsed) return null
        return block.sourceRange(sel.min, sel.max)?.let { l.newHighlight(it) }
    }

    fun clearSelection() {
        selections.clear()
        activeBlock = -1
    }

    fun addHighlight(color: HighlightColor, withNote: Boolean) {
        val new = selectedHighlight()?.withColor(color) ?: return
        save(highlights + new)
        clearSelection()
        if (withNote) noteFor = new
    }

    Column(modifier.fillMaxSize().background(background)) {
        // Toolbar: back, settings, and the highlighter when text is selected
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { state.open(itemId) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Indietro (Esc)") }
                val selecting = activeBlock >= 0 && selections[activeBlock]?.collapsed == false
                if (selecting) {
                    Text("Evidenzia:", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(8.dp))
                    HighlightColor.entries.forEach { color ->
                        Box(
                            Modifier.padding(4.dp).size(26.dp).clip(CircleShape).background(Color(color.argb))
                                .border(1.dp, Color.Black.copy(alpha = 0.2f), CircleShape)
                                .clickable { addHighlight(color, withNote = false) }
                        )
                    }
                    TextButton(onClick = { addHighlight(HighlightColor.YELLOW, withNote = true) }) { Text("Nota") }
                } else {
                    Text(
                        if (highlights.isEmpty()) "Seleziona del testo per evidenziarlo" else "${highlights.size} evidenziazioni",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable(enabled = highlights.isNotEmpty()) { showList = !showList }.padding(8.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                val speaking by ReadAloud.speaking.collectAsState()
                IconButton(onClick = {
                    if (speaking == itemId) ReadAloud.stop()
                    else layout?.let { l -> ReadAloud.speak(itemId, (article?.title.orEmpty() + "\n" + l.fullText).trim()) }
                }) {
                    Icon(
                        if (speaking == itemId) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
                        contentDescription = if (speaking == itemId) "Ferma la lettura" else "Leggi ad alta voce"
                    )
                }
                IconButton(onClick = { fontSize = (fontSize - 1).coerceAtLeast(12f); DesktopSettings.set("readerSize", fontSize.toString()) }) {
                    Icon(Icons.Outlined.TextDecrease, contentDescription = "Testo più piccolo")
                }
                IconButton(onClick = { fontSize = (fontSize + 1).coerceAtMost(32f); DesktopSettings.set("readerSize", fontSize.toString()) }) {
                    Icon(Icons.Outlined.TextIncrease, contentDescription = "Testo più grande")
                }
                IconButton(onClick = {
                    font = ReaderFont.entries[(font.ordinal + 1) % ReaderFont.entries.size]
                    DesktopSettings.set("readerFont", font.name)
                }) { Icon(Icons.Outlined.FormatColorText, contentDescription = "Carattere: ${font.label}") }
                IconButton(onClick = {
                    theme = ReaderTheme.entries[(theme.ordinal + 1) % ReaderTheme.entries.size]
                    DesktopSettings.set("readerTheme", theme.name)
                }) { Icon(Icons.Outlined.Palette, contentDescription = "Sfondo: ${theme.label}") }
            }
        }

        if (showList && located.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                LazyColumn(contentPadding = PaddingValues(8.dp)) {
                    itemsIndexed(located) { _, (h, range) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val index = layout?.blocks?.indexOfFirst { it is ArticleLayout.Block.Text && it.displayIndexOf(range.first) >= 0 } ?: -1
                                if (index >= 0) scope.launch { listState.animateScrollToItem(index + 1) }
                                showList = false
                            }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(Color(h.highlightColor.argb)))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(h.text, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                                h.note?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
        }

        if (item == null) return@Column
        if (layout == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Questo link non ha una copia offline. La crea il telefono, poi arriva con la sincronizzazione.", color = secondary)
            }
            return@Column
        }

        val bodyStyle = TextStyle(color = textColor, fontSize = fontSize.sp, lineHeight = (fontSize * 1.6f).sp, fontFamily = font.family)
        LazyColumn(
            state = listState,
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(vertical = 24.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 32.dp)) {
                    Text(article?.title?.ifBlank { item.title } ?: item.title, style = bodyStyle.copy(fontSize = (fontSize * 1.6f).sp, lineHeight = (fontSize * 2f).sp, fontFamily = FontFamily.SansSerif))
                    listOfNotNull(article?.siteName, article?.byline).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, style = bodyStyle.copy(color = secondary, fontSize = (fontSize * 0.8f).sp, fontFamily = FontFamily.SansSerif))
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
            itemsIndexed(layout.blocks) { index, block ->
                Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp)) {
                    when (block) {
                        is ArticleLayout.Block.Text -> {
                            val painted = remember(block, located) { paint(block, located) }
                            val selection = selections[index] ?: TextRange.Zero
                            val style = when (block.kind) {
                                ArticleLayout.Kind.CODE -> bodyStyle.copy(fontFamily = FontFamily.Monospace, fontSize = (fontSize * 0.85f).sp)
                                ArticleLayout.Kind.QUOTE -> bodyStyle.copy(color = secondary)
                                ArticleLayout.Kind.BODY -> bodyStyle
                            }
                            val field = Modifier.fillMaxWidth().let {
                                when (block.kind) {
                                    ArticleLayout.Kind.QUOTE -> it.border(width = 0.dp, color = Color.Transparent).padding(start = 16.dp)
                                    ArticleLayout.Kind.CODE -> it.clip(RoundedCornerShape(6.dp)).background(textColor.copy(alpha = 0.06f)).padding(12.dp)
                                    ArticleLayout.Kind.BODY -> it
                                }
                            }
                            Row {
                                if (block.kind == ArticleLayout.Kind.QUOTE) Box(Modifier.width(3.dp).height(1.dp))
                                BasicTextField(
                                    value = TextFieldValue(painted, selection),
                                    onValueChange = { value ->
                                        val sel = value.selection
                                        // Selecting here ends the selection in other blocks
                                        if (activeBlock != index) selections.clear()
                                        activeBlock = index
                                        selections[index] = sel
                                        // A click (no drag) on a highlight opens it
                                        if (sel.collapsed) {
                                            val source = block.offsets.getOrElse(sel.start) { -1 }.takeIf { it >= 0 }
                                                ?: block.offsets.getOrElse(sel.start - 1) { -1 }
                                            located.firstOrNull { (_, range) -> source >= range.first && source < range.last + 1 }?.let { (h, _) ->
                                                opened = h
                                            }
                                        }
                                    },
                                    readOnly = true,
                                    textStyle = style,
                                    cursorBrush = SolidColor(Color.Transparent),
                                    modifier = field
                                )
                            }
                        }
                        is ArticleLayout.Block.Image -> Column {
                            ArchiveImage(block.src, maxSide = 1400, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().heightIn(max = 600.dp))
                            block.caption?.let { Text(it, style = bodyStyle.copy(color = secondary, fontSize = (fontSize * 0.8f).sp)) }
                        }
                        ArticleLayout.Block.Rule -> HorizontalDivider(color = secondary)
                    }
                }
            }
        }
    }

    opened?.let { highlight ->
        HighlightDialog(
            highlight = highlight,
            onColor = { color -> save(highlights.map { if (it.id == highlight.id) it.withColor(color) else it }); opened = null },
            onNote = { opened = null; noteFor = highlight },
            onDelete = { save(highlights.filterNot { it.id == highlight.id }); opened = null; onMessage("Evidenziazione eliminata") },
            onDismiss = { opened = null }
        )
    }

    noteFor?.let { highlight ->
        NoteDialog(
            initial = highlights.firstOrNull { it.id == highlight.id }?.note ?: highlight.note.orEmpty(),
            quote = highlight.text,
            onSave = { note ->
                val updated = highlight.copy(note = note.trim().ifEmpty { null })
                val list = if (highlights.any { it.id == highlight.id }) highlights.map { if (it.id == highlight.id) updated else it } else highlights + updated
                save(list)
                noteFor = null
            },
            onDismiss = { noteFor = null }
        )
    }
}

/** [block]'s text with the highlights painted on, like the phone's <mark> (dark text on the color). */
private fun paint(block: ArticleLayout.Block.Text, located: List<Pair<ArticleHighlight, IntRange>>): AnnotatedString {
    if (located.isEmpty()) return block.text
    val offsets = block.offsets
    // For layout characters (line breaks, bullets): the real characters around them
    val prevReal = IntArray(offsets.size)
    val nextReal = IntArray(offsets.size)
    var last = -1
    for (i in offsets.indices) { if (offsets[i] >= 0) last = offsets[i]; prevReal[i] = last }
    last = -1
    for (i in offsets.indices.reversed()) { if (offsets[i] >= 0) last = offsets[i]; nextReal[i] = last }
    val builder = AnnotatedString.Builder(block.text)
    located.forEach { (h, range) ->
        fun inside(i: Int): Boolean = if (offsets[i] >= 0) offsets[i] in range else prevReal[i] in range && nextReal[i] in range
        var runStart = -1
        for (i in 0..offsets.size) {
            val isIn = i < offsets.size && inside(i)
            if (isIn && runStart < 0) runStart = i
            if (!isIn && runStart >= 0) {
                builder.addStyle(
                    SpanStyle(
                        background = Color(h.highlightColor.argb),
                        color = Color(0xFF1B1B1B),
                        textDecoration = if (!h.note.isNullOrBlank()) TextDecoration.Underline else null
                    ),
                    runStart, i
                )
                runStart = -1
            }
        }
    }
    return builder.toAnnotatedString()
}

@Composable
private fun HighlightDialog(
    highlight: ArticleHighlight,
    onColor: (HighlightColor) -> Unit,
    onNote: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Evidenziazione") },
        text = {
            Column {
                Text("“${highlight.text}”", maxLines = 6, style = MaterialTheme.typography.bodyMedium)
                highlight.note?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HighlightColor.entries.forEach { color ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(Color(color.argb))
                                .border(if (color == highlight.highlightColor) 3.dp else 1.dp, if (color == highlight.highlightColor) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.2f), CircleShape)
                                .clickable { onColor(color) }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onNote) { Text(if (highlight.note.isNullOrBlank()) "Aggiungi nota" else "Modifica nota") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Elimina", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Chiudi") }
            }
        }
    )
}

@Composable
private fun NoteDialog(initial: String, quote: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nota") },
        text = {
            Column {
                Text("“$quote”", maxLines = 4, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Salva") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue
