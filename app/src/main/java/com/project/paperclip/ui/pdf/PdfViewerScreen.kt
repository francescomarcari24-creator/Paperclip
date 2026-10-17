package com.project.paperclip.ui.pdf

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.project.paperclip.ui.components.AppTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.project.paperclip.data.model.HighlightColor
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.util.FileStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * In-app PDF reader: pages in a vertical list, pinch or double tap to zoom. With
 * [onHighlightsChange] it also highlights: dragging selects text (Android 15+), or draws a
 * freehand marker stroke on pages without text. Tapping a highlight edits or deletes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    pdfPath: String,
    title: String?,
    onBackClick: () -> Unit,
    /** Zero-based page shown first, e.g. the page of a highlight picked from the list. */
    initialPage: Int = 0,
    highlights: List<PdfHighlight> = emptyList(),
    /** Null: read-only reader (e.g. preview in the form), without highlighting tools. */
    onHighlightsChange: ((List<PdfHighlight>) -> Unit)? = null
) {
    val context = LocalContext.current
    val canHighlight = onHighlightsChange != null

    // Kept here so quick successive edits build on each other, not on the saved (older) list
    var localHighlights by remember(pdfPath) { mutableStateOf(highlights) }
    fun applyHighlights(newList: List<PdfHighlight>) {
        localHighlights = newList
        onHighlightsChange?.invoke(newList)
    }

    // Undo/redo of this session's edits; each step keeps the whole list, which is small
    val undoStack = remember(pdfPath) { mutableStateListOf<List<PdfHighlight>>() }
    val redoStack = remember(pdfPath) { mutableStateListOf<List<PdfHighlight>>() }
    fun updateHighlights(newList: List<PdfHighlight>) {
        undoStack.add(localHighlights)
        if (undoStack.size > MAX_UNDO_STEPS) undoStack.removeAt(0)
        redoStack.clear()
        applyHighlights(newList)
    }
    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.add(localHighlights)
        applyHighlights(previous)
    }
    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.add(localHighlights)
        applyHighlights(next)
    }

    var highlightMode by rememberSaveable { mutableStateOf(false) }
    var highlightColor by rememberSaveable { mutableStateOf(HighlightColor.YELLOW) }
    var tappedHighlightId by remember { mutableStateOf<String?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }

    BackHandler {
        if (highlightMode) highlightMode = false else onBackClick()
    }

    var loadState by remember(pdfPath) { mutableStateOf<PdfLoadState>(PdfLoadState.Loading) }
    LaunchedEffect(pdfPath) {
        val document = withContext(Dispatchers.IO) {
            val file = FileStorageManager.resolveMediaFile(context, pdfPath) ?: return@withContext null
            runCatching { PdfDocumentRenderer(file) }.onFailure { it.printStackTrace() }.getOrNull()
        }
        if (document == null) {
            loadState = PdfLoadState.Error
            return@LaunchedEffect
        }
        try {
            loadState = PdfLoadState.Ready(document)
            awaitCancellation()
        } finally {
            document.close()
        }
    }

    val listState = rememberLazyListState()
    val readyDocument = (loadState as? PdfLoadState.Ready)?.document
    val pageCount = readyDocument?.pageSizes?.size ?: 0
    val currentPage by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }

    // The list only has items once the document is open: jump to the requested page then
    var initialPageApplied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pageCount) {
        if (pageCount > 0 && !initialPageApplied) {
            initialPageApplied = true
            if (initialPage in 1 until pageCount) listState.scrollToItem(initialPage)
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = {
                    Column {
                        Text(
                            text = title ?: "Documento PDF",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (pageCount > 0) {
                            Text(
                                text = "Pagina $currentPage di $pageCount",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.Default.Close, contentDescription = "Chiudi")
                    }
                },
                actions = {
                    // While highlighting, undo/redo take the place of export and open, so the title keeps its room
                    if (canHighlight && readyDocument != null && highlightMode) {
                        IconButton(onClick = ::undo, enabled = undoStack.isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Annulla")
                        }
                        IconButton(onClick = ::redo, enabled = redoStack.isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Ripeti")
                        }
                    }
                    if (canHighlight && readyDocument != null) {
                        FilledIconToggleButton(
                            checked = highlightMode,
                            onCheckedChange = { highlightMode = it }
                        ) {
                            Icon(Icons.Default.BorderColor, contentDescription = "Evidenzia")
                        }
                        if (!highlightMode) {
                            IconButton(onClick = { showExportDialog = true }) {
                                Icon(Icons.Default.SaveAlt, contentDescription = "Esporta PDF evidenziato")
                            }
                        }
                    }
                    if (!highlightMode) {
                        IconButton(onClick = { openPdfExternally(context, pdfPath) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Apri con un'altra app")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (highlightMode && readyDocument != null) {
                HighlightToolbar(
                    selectedColor = highlightColor,
                    onColorSelected = { highlightColor = it },
                    supportsText = readyDocument.supportsTextSelection,
                    onDone = { highlightMode = false }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            when (val state = loadState) {
                PdfLoadState.Loading -> CircularProgressIndicator()
                PdfLoadState.Error -> Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Impossibile aprire il PDF: il file manca, è danneggiato o protetto da password.",
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = { openPdfExternally(context, pdfPath) }) {
                        Text("Apri con un'altra app")
                    }
                }
                is PdfLoadState.Ready -> ZoomablePages(
                    document = state.document,
                    listState = listState,
                    highlights = localHighlights,
                    highlightMode = highlightMode,
                    highlightColor = highlightColor,
                    onAddHighlight = { updateHighlights(localHighlights + it) },
                    onHighlightTap = { if (canHighlight) tappedHighlightId = it.id }
                )
            }
        }
    }

    val tappedHighlight = localHighlights.firstOrNull { it.id == tappedHighlightId }
    if (tappedHighlight != null) {
        HighlightDialog(
            highlight = tappedHighlight,
            onColorChange = { color ->
                updateHighlights(localHighlights.map { if (it.id == tappedHighlight.id) it.withColor(color) else it })
            },
            onDelete = {
                updateHighlights(localHighlights.filterNot { it.id == tappedHighlight.id })
                tappedHighlightId = null
            },
            onDismiss = { tappedHighlightId = null }
        )
    }

    if (showExportDialog) {
        PdfExportDialog(
            pdfPath = pdfPath,
            title = title ?: "Documento",
            highlights = localHighlights,
            onDismiss = { showExportDialog = false }
        )
    }
}

@Composable
private fun ZoomablePages(
    document: PdfDocumentRenderer,
    listState: LazyListState,
    highlights: List<PdfHighlight>,
    highlightMode: Boolean,
    highlightColor: HighlightColor,
    onAddHighlight: (PdfHighlight) -> Unit,
    onHighlightTap: (PdfHighlight) -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val highlightsByPage = remember(highlights) { highlights.groupBy { it.page } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = if (scale > 1f) 1f else DOUBLE_TAP_ZOOM
                        offsetX = 0f
                        offsetY = 0f
                    }
                )
            }
            // Initial pass, before the list: pinches and drags while zoomed are handled here,
            // a single-finger drag at normal size is left to the list to scroll (with fling).
            // While highlighting, a single finger always marks the page: two fingers move it
            .pointerInput(highlightMode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val isPinch = event.changes.count { it.pressed } > 1
                        if (isPinch || (scale > 1f && !highlightMode)) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                            val pan = event.calculatePan()
                            val maxX = size.width * (scale - 1f) / 2f
                            val maxY = size.height * (scale - 1f) / 2f
                            offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                            // Vertical moves past the edge of the zoomed view scroll the pages
                            val targetY = offsetY + pan.y
                            offsetY = targetY.coerceIn(-maxY, maxY)
                            val leftover = targetY - offsetY
                            if (leftover != 0f) listState.dispatchRawDelta(-leftover / scale)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        // Pages are capped in width on tablets; rendered a bit larger than shown, so they stay
        // readable when zoomed
        val pageWidth = minOf(maxWidth, MAX_PAGE_WIDTH)
        val renderWidthPx = with(LocalDensity.current) {
            (pageWidth.toPx() * RENDER_SCALE).roundToInt().coerceAtMost(MAX_RENDER_WIDTH_PX)
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                    translationY = offsetY
                }
        ) {
            items(document.pageSizes.size) { index ->
                PdfPage(
                    document = document,
                    index = index,
                    renderWidthPx = renderWidthPx,
                    highlights = highlightsByPage[index].orEmpty(),
                    highlightMode = highlightMode,
                    highlightColor = highlightColor,
                    onAddHighlight = onAddHighlight,
                    onHighlightTap = onHighlightTap
                )
            }
        }
    }
}

@Composable
private fun PdfPage(
    document: PdfDocumentRenderer,
    index: Int,
    renderWidthPx: Int,
    highlights: List<PdfHighlight>,
    highlightMode: Boolean,
    highlightColor: HighlightColor,
    onAddHighlight: (PdfHighlight) -> Unit,
    onHighlightTap: (PdfHighlight) -> Unit
) {
    val pageSize = document.pageSizes[index]
    val bitmap by produceState<Bitmap?>(null, document, index, renderWidthPx) {
        value = document.render(index, renderWidthPx)
    }
    val pageHasText by produceState(false, document, index) {
        value = document.hasText(index)
    }
    val scope = rememberCoroutineScope()

    // Highlight being drawn: a text selection between two points, or a freehand stroke
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragEnd by remember { mutableStateOf<Offset?>(null) }
    var textDraft by remember { mutableStateOf<PdfTextSelection?>(null) }
    val strokeDraft = remember { mutableStateListOf<Float>() }

    // Live preview of the selection; a newer drag position cancels the pending lookup
    LaunchedEffect(document, index) {
        snapshotFlow { dragStart?.let { start -> dragEnd?.let { end -> start to end } } }
            .collectLatest { points ->
                textDraft = points?.let { (start, end) -> document.selectText(index, start, end) }
            }
    }

    val currentHighlights by rememberUpdatedState(highlights)
    val currentOnTap by rememberUpdatedState(onHighlightTap)

    Box(
        modifier = Modifier
            .widthIn(max = MAX_PAGE_WIDTH)
            .fillMaxWidth()
            .aspectRatio(pageSize.width.toFloat() / pageSize.height)
            .background(Color.White)
            // Taps on a highlight open it; nothing is consumed, so scrolling and double tap still work
            .pointerInput(pageSize) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    val isTap = up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis &&
                        (up.position - down.position).getDistance() < viewConfiguration.touchSlop
                    if (!isTap) return@awaitEachGesture
                    val point = toPagePoint(up.position, size, pageSize)
                    currentHighlights.lastOrNull { it.hitTest(point.x, point.y, HIT_TOLERANCE) }?.let(currentOnTap)
                }
            }
            .then(
                if (highlightMode) {
                    Modifier.pointerInput(pageHasText, highlightColor) {
                        detectDragGestures(
                            onDragStart = { position ->
                                val point = toPagePoint(position, size, pageSize)
                                if (pageHasText) {
                                    dragStart = point
                                    dragEnd = point
                                } else {
                                    strokeDraft.clear()
                                    strokeDraft.add(point.x)
                                    strokeDraft.add(point.y)
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val point = toPagePoint(change.position, size, pageSize)
                                if (pageHasText) {
                                    dragEnd = point
                                } else if (strokeDraft.size >= 2) {
                                    val dx = point.x - strokeDraft[strokeDraft.size - 2]
                                    val dy = point.y - strokeDraft[strokeDraft.size - 1]
                                    if (dx * dx + dy * dy >= MIN_STROKE_STEP * MIN_STROKE_STEP) {
                                        strokeDraft.add(point.x)
                                        strokeDraft.add(point.y)
                                    }
                                }
                            },
                            onDragEnd = {
                                val start = dragStart
                                val end = dragEnd
                                if (pageHasText && start != null && end != null) {
                                    scope.launch {
                                        document.selectText(index, start, end)?.let { selection ->
                                            onAddHighlight(
                                                PdfHighlight.textHighlight(index, highlightColor, selection.text, selection.rects)
                                            )
                                        }
                                        dragStart = null
                                        dragEnd = null
                                    }
                                } else if (strokeDraft.size >= 4) {
                                    onAddHighlight(
                                        PdfHighlight.freehand(index, highlightColor, strokeDraft.toList(), FREEHAND_WIDTH)
                                    )
                                    strokeDraft.clear()
                                }
                            },
                            onDragCancel = {
                                dragStart = null
                                dragEnd = null
                                strokeDraft.clear()
                            }
                        )
                    }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Pagina ${index + 1}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds
            )
        }
        Canvas(modifier = Modifier.matchParentSize()) {
            val scaleX = size.width / pageSize.width
            val scaleY = size.height / pageSize.height
            highlights.forEach { drawHighlight(it, scaleX, scaleY) }
            textDraft?.let { draft ->
                val color = Color(highlightColor.argb)
                draft.rects.forEach { rect ->
                    drawRect(
                        color = color,
                        topLeft = Offset(rect.left * scaleX, rect.top * scaleY),
                        size = Size((rect.right - rect.left) * scaleX, (rect.bottom - rect.top) * scaleY),
                        blendMode = BlendMode.Multiply
                    )
                }
            }
            if (strokeDraft.size >= 4) {
                drawStroke(strokeDraft, FREEHAND_WIDTH, Color(highlightColor.argb), scaleX, scaleY)
            }
        }
    }
}

/** Multiplied over the page, like a highlighter: the text below stays black. */
private fun DrawScope.drawHighlight(highlight: PdfHighlight, scaleX: Float, scaleY: Float) {
    val color = Color(highlight.highlightColor.argb)
    if (highlight.isFreehand) {
        drawStroke(highlight.strokePoints, highlight.strokeWidth, color, scaleX, scaleY)
        return
    }
    highlight.lineRects.forEach { rect ->
        drawRect(
            color = color,
            topLeft = Offset(rect.left * scaleX, rect.top * scaleY),
            size = Size((rect.right - rect.left) * scaleX, (rect.bottom - rect.top) * scaleY),
            blendMode = BlendMode.Multiply
        )
    }
}

private fun DrawScope.drawStroke(points: List<Float>, width: Float, color: Color, scaleX: Float, scaleY: Float) {
    val path = Path().apply {
        moveTo(points[0] * scaleX, points[1] * scaleY)
        var i = 2
        while (i + 1 < points.size) {
            lineTo(points[i] * scaleX, points[i + 1] * scaleY)
            i += 2
        }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = width * scaleX, cap = StrokeCap.Round, join = StrokeJoin.Round),
        blendMode = BlendMode.Multiply
    )
}

/** From a position inside the page box (px) to page coordinates (PDF points). */
private fun toPagePoint(position: Offset, boxSize: IntSize, pageSize: IntSize) = Offset(
    x = position.x * pageSize.width / boxSize.width.coerceAtLeast(1),
    y = position.y * pageSize.height / boxSize.height.coerceAtLeast(1)
)

/** Colors and hint shown at the bottom while highlighting. */
@Composable
private fun HighlightToolbar(
    selectedColor: HighlightColor,
    onColorSelected: (HighlightColor) -> Unit,
    supportsText: Boolean,
    onDone: () -> Unit
) {
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HighlightColorPicker(
                    selected = selectedColor,
                    onSelected = onColorSelected,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDone) {
                    Text("Fine")
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (supportsText) {
                    "Trascina sul testo per evidenziarlo; sulle pagine scansionate disegni a mano libera. Due dita per scorrere."
                } else {
                    "Trascina sulla pagina per evidenziare a mano libera. Due dita per scorrere."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun HighlightColorPicker(
    selected: HighlightColor,
    onSelected: (HighlightColor) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HighlightColor.entries.forEach { color ->
            val isSelected = color == selected
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(Color(color.argb), CircleShape)
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape
                    )
                    .clickable { onSelected(color) },
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = color.label,
                        tint = Color.Black.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/** Details of a tapped highlight: its text, color change, copy and delete. */
@Composable
private fun HighlightDialog(
    highlight: PdfHighlight,
    onColorChange: (HighlightColor) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Evidenziazione · pagina ${highlight.page + 1}") },
        text = {
            Column {
                Text(
                    text = highlight.text?.let { "“$it”" } ?: "Evidenziazione a mano libera",
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = if (highlight.text == null) FontStyle.Italic else FontStyle.Normal,
                    modifier = Modifier
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                )
                Spacer(modifier = Modifier.height(16.dp))
                HighlightColorPicker(selected = highlight.highlightColor, onSelected = onColorChange)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Chiudi") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) {
                    Text("Elimina", color = MaterialTheme.colorScheme.error)
                }
                highlight.text?.let { text ->
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("Evidenziazione", text))
                        Toast.makeText(context, "Testo copiato", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Copia")
                    }
                }
            }
        }
    )
}

/** Opens the PDF in another app (reader, printing, annotation) through the FileProvider. */
fun openPdfExternally(context: Context, path: String) {
    val file = FileStorageManager.resolveMediaFile(context, path)
    if (file == null) {
        Toast.makeText(context, "File PDF non trovato", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/pdf")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, "Apri PDF con..."))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Nessuna app trovata per aprire il PDF", Toast.LENGTH_SHORT).show()
    }
}

private sealed interface PdfLoadState {
    data object Loading : PdfLoadState
    data object Error : PdfLoadState
    data class Ready(val document: PdfDocumentRenderer) : PdfLoadState
}

private const val MAX_ZOOM = 4f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val RENDER_SCALE = 1.5f
private const val MAX_RENDER_WIDTH_PX = 2000
private val MAX_PAGE_WIDTH = 900.dp

/** Freehand marker width, in PDF points (about a line of body text). */
private const val FREEHAND_WIDTH = 14f
/** Minimum distance between stored stroke points, in PDF points. */
private const val MIN_STROKE_STEP = 1.5f
/** Extra reach around freehand strokes when tapping them, in PDF points. */
private const val HIT_TOLERANCE = 4f
/** Highlight edits that can be undone while the PDF is open. */
private const val MAX_UNDO_STEPS = 100
