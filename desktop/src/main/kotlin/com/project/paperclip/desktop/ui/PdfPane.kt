package com.project.paperclip.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.HighlightColor
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.data.model.PdfRect
import com.project.paperclip.desktop.reader.PdfFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A PDF item, read in the app: its pages, with the highlights made on the phone, and new text
 * highlights made by dragging over the text (then a color). Clicking a highlight changes its
 * color or deletes it. Highlights are saved on the item and sync with the phone.
 */
@Composable
fun PdfPane(state: ArchiveState, itemId: Long, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val repository = state.repository
    val details by remember(itemId) { repository.item(itemId) }.collectAsState(initial = null)
    val item = details?.item
    val file = remember(item?.contentUrl) { MediaFiles.resolve(item?.contentUrl) }
    val scope = rememberCoroutineScope()

    val pdf by produceState<Result<PdfFile>?>(null, file) {
        value = file?.let { f -> withContext(Dispatchers.IO) { runCatching { PdfFile(f) } } }
    }
    // Closes the document this effect was started with, not whatever `pdf` holds by then
    val openedDoc = pdf
    DisposableEffect(openedDoc) { onDispose { openedDoc?.getOrNull()?.let { runCatching { it.close() } } } }

    val highlights = remember(item?.highlightsJson) { PdfHighlight.fromJson(item?.highlightsJson) }
    // The text being selected: page, first and last character
    var selection by remember { mutableStateOf<Triple<Int, Int, Int>?>(null) }
    var opened by remember { mutableStateOf<PdfHighlight?>(null) }

    fun save(list: List<PdfHighlight>) {
        val current = item ?: return
        scope.launch { repository.update(current.copy(highlightsJson = PdfHighlight.toJson(list))) }
    }

    Column(modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { state.open(itemId) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Indietro (Esc)") }
                val doc = pdf?.getOrNull()
                val sel = selection
                if (sel != null && doc != null) {
                    Text("Evidenzia:", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(8.dp))
                    HighlightColor.entries.forEach { color ->
                        Box(
                            Modifier.padding(4.dp).size(26.dp).clip(CircleShape).background(Color(color.argb))
                                .border(1.dp, Color.Black.copy(alpha = 0.2f), CircleShape)
                                .clickable {
                                    doc.selection(sel.first, sel.second, sel.third)?.let { (text, rects) ->
                                        save(highlights + PdfHighlight.textHighlight(sel.first, color, text, rects))
                                    }
                                    selection = null
                                }
                        )
                    }
                    TextButton(onClick = { selection = null }) { Text("Annulla") }
                } else {
                    Text(
                        item?.title.orEmpty() + if (doc != null) " · ${doc.pageCount} pagine" else "",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(8.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Trascina sul testo per evidenziarlo",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
        }

        val result = pdf
        when {
            file == null -> Message("Il file del PDF non è su questo PC: arriva con la sincronizzazione.")
            result == null -> Message("Apertura del PDF…")
            result.isFailure -> Message("Il PDF non si apre: ${result.exceptionOrNull()?.message}")
            else -> {
                val doc = result.getOrThrow()
                BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                    val pageWidth = (maxWidth - 32.dp).coerceAtMost(1000.dp)
                    LazyColumn(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items((0 until doc.pageCount).toList()) { page ->
                            PdfPageView(
                                doc, page, pageWidth.value,
                                highlights = highlights.filter { it.page == page },
                                selection = selection?.takeIf { it.first == page },
                                onSelect = { from, to -> selection = if (from < 0) null else Triple(page, from, to) },
                                onOpen = { opened = it }
                            )
                        }
                    }
                }
            }
        }
    }

    opened?.let { highlight ->
        AlertDialog(
            onDismissRequest = { opened = null },
            title = { Text("Evidenziazione") },
            text = {
                Column {
                    highlight.text?.let { Text("“$it”", maxLines = 6) }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HighlightColor.entries.forEach { color ->
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(Color(color.argb))
                                    .border(if (color == highlight.highlightColor) 3.dp else 1.dp, if (color == highlight.highlightColor) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.2f), CircleShape)
                                    .clickable {
                                        save(highlights.map { if (it.id == highlight.id) it.withColor(color) else it })
                                        opened = null
                                    }
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { opened = null }) { Text("Chiudi") } },
            dismissButton = {
                TextButton(onClick = {
                    save(highlights.filterNot { it.id == highlight.id })
                    opened = null
                    onMessage("Evidenziazione eliminata")
                }) { Text("Elimina", color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One page, [widthDp] wide, with its highlights and the text being selected. */
@Composable
private fun PdfPageView(
    doc: PdfFile,
    page: Int,
    widthDp: Float,
    highlights: List<PdfHighlight>,
    selection: Triple<Int, Int, Int>?,
    onSelect: (from: Int, to: Int) -> Unit,
    onOpen: (PdfHighlight) -> Unit,
) {
    val (pointsW, pointsH) = remember(doc, page) { doc.pageSize(page) }
    val density = LocalDensity.current.density
    // Pixels of the image per page point
    val scale = widthDp * density / pointsW
    val image by produceState<ImageBitmap?>(null, doc, page, scale) {
        value = withContext(Dispatchers.IO) { runCatching { doc.render(page, scale) }.getOrNull() }
    }
    val selectionRects = remember(selection) {
        selection?.let { doc.selection(page, it.second, it.third)?.second }.orEmpty()
    }
    var dragStart by remember { mutableStateOf(-1) }

    Box(Modifier.width(widthDp.dp).aspectRatio(pointsW / pointsH).background(Color.White)) {
        image?.let { Image(it, contentDescription = "Pagina ${page + 1}", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize()) }
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(doc, page, highlights) {
                    detectTapGestures { offset ->
                        val x = offset.x / scale
                        val y = offset.y / scale
                        val hit = highlights.lastOrNull { it.hitTest(x, y, 6f) }
                        if (hit != null) onOpen(hit) else onSelect(-1, -1)
                    }
                }
                .pointerInput(doc, page) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            dragStart = doc.nearestChar(page, offset.x / scale, offset.y / scale)
                        },
                        onDrag = { change, _ ->
                            val end = doc.nearestChar(page, change.position.x / scale, change.position.y / scale)
                            if (dragStart >= 0 && end >= 0) onSelect(dragStart, end)
                        }
                    )
                }
        ) {
            fun rect(r: PdfRect) = Pair(Offset(r.left * scale, r.top * scale), Size((r.right - r.left) * scale, (r.bottom - r.top) * scale))
            highlights.forEach { h ->
                val color = Color(h.highlightColor.argb)
                if (h.isFreehand) {
                    val points = h.strokePoints
                    val path = Path().apply {
                        moveTo(points[0] * scale, points[1] * scale)
                        var i = 2
                        while (i + 1 < points.size) { lineTo(points[i] * scale, points[i + 1] * scale); i += 2 }
                    }
                    drawPath(path, color, style = Stroke(width = h.strokeWidth * scale, cap = StrokeCap.Round), blendMode = BlendMode.Multiply)
                } else {
                    h.lineRects.forEach { r -> val (o, s) = rect(r); drawRect(color, o, s, blendMode = BlendMode.Multiply) }
                }
            }
            selectionRects.forEach { r -> val (o, s) = rect(r); drawRect(Color(0x553B82F6), o, s) }
        }
    }
}
