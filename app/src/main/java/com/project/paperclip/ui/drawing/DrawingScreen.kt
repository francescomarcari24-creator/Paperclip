package com.project.paperclip.ui.drawing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.project.paperclip.util.TextScanner
import android.graphics.Paint
import android.graphics.Rect
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.project.paperclip.ui.components.AppTopBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.project.paperclip.util.FileStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A stroke in normalized coordinates: points are fractions of the canvas side, the width is a
 * fraction of it too, so the same strokes render identically on screen and in the exported PNG.
 */
internal data class DrawStroke(
    val points: List<Offset>,
    val color: Int,
    val width: Float
)

/**
 * Strokes of the drawing being edited. Held by the caller's ViewModel so they survive rotation
 * (tablets ignore the portrait lock) without going through the saved-state Bundle, which a large
 * drawing would overflow.
 */
class DrawingState {
    internal val strokes = mutableStateListOf<DrawStroke>()
    internal val redoStack = mutableStateListOf<DrawStroke>()
    /** Clearing also hides the drawing being edited, which is otherwise the canvas background. */
    internal var baseCleared by mutableStateOf(false)

    fun reset() {
        strokes.clear()
        redoStack.clear()
        baseCleared = false
    }
}

/** Square canvas exported at this size: small drawings, consistent across devices. */
private const val DRAWING_SIZE_PX = 1080
private const val CANVAS_COLOR = android.graphics.Color.WHITE

private val PALETTE = listOf(
    Color(0xFF1C1B1F),
    Color(0xFFE53935),
    Color(0xFFFB8C00),
    Color(0xFFFDD835),
    Color(0xFF43A047),
    Color(0xFF1E88E5),
    Color(0xFF8E24AA),
    Color(0xFF6D4C41)
)

// Brush widths as fractions of the canvas side
private val BRUSH_SIZES = listOf(0.006f, 0.014f, 0.03f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrawingScreen(
    state: DrawingState,
    fileStorageManager: FileStorageManager,
    existingDrawingPath: String?,
    onDrawingSaved: (String) -> Unit,
    onCancelClick: () -> Unit,
    /**
     * A photo to draw on instead of a blank sheet: the canvas takes its proportions, the eraser
     * is left out (it would paint white over the picture) and the result is a new JPEG.
     */
    photoPath: String? = null
) {
    val onPhoto = photoPath != null
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val strokes = state.strokes
    val redoStack = state.redoStack
    var currentPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var colorIndex by rememberSaveable { mutableIntStateOf(0) }
    var sizeIndex by rememberSaveable { mutableIntStateOf(1) }
    var isEraser by rememberSaveable { mutableStateOf(false) }
    var baseCleared by state::baseCleared
    var showDiscardDialog by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    var baseImage by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(existingDrawingPath, photoPath) {
        baseImage = if (photoPath != null) {
            // Upright (EXIF) and no larger than the exported photo
            FileStorageManager.resolveMediaFile(context, photoPath)
                ?.let { TextScanner.loadBitmap(context, Uri.fromFile(it), PHOTO_MAX_SIDE_PX) }
                ?.asImageBitmap()
        } else existingDrawingPath?.let { path ->
            withContext(Dispatchers.IO) {
                FileStorageManager.resolveMediaFile(context, path)
                    ?.let { BitmapFactory.decodeFile(it.absolutePath) }
                    ?.asImageBitmap()
            }
        }
    }
    // Height over width of the canvas: square for a drawing, the photo's own for a photo
    val heightRatio = baseImage?.takeIf { onPhoto }?.let { it.height.toFloat() / it.width } ?: 1f

    val hasChanges = strokes.isNotEmpty() || baseCleared
    val strokeColor = if (isEraser) CANVAS_COLOR else PALETTE[colorIndex].toArgb()
    val strokeWidth = BRUSH_SIZES[sizeIndex] * if (isEraser) 2f else 1f

    val requestClose = { if (hasChanges) showDiscardDialog = true else onCancelClick() }
    BackHandler(onBack = requestClose)

    // Undo, redo and clear: in the top bar when there is room, below the sheet in portrait
    val historyActions: @Composable () -> Unit = {
        IconButton(
            onClick = { redoStack.add(strokes.removeAt(strokes.lastIndex)) },
            enabled = strokes.isNotEmpty()
        ) {
            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Annulla")
        }
        IconButton(
            onClick = { strokes.add(redoStack.removeAt(redoStack.lastIndex)) },
            enabled = redoStack.isNotEmpty()
        ) {
            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Ripeti")
        }
        IconButton(
            onClick = {
                strokes.clear()
                redoStack.clear()
                // The photo itself stays: only the strokes go
                if (!onPhoto) baseCleared = true
            },
            enabled = strokes.isNotEmpty() || (!onPhoto && baseImage != null && !baseCleared)
        ) {
            Icon(Icons.Default.Delete, contentDescription = "Cancella tutto")
        }
    }
    val colorSwatches: @Composable (swatchSize: Dp) -> Unit = { swatchSize ->
        PALETTE.forEachIndexed { index, color ->
            ColorSwatch(
                color = color,
                size = swatchSize,
                selected = !isEraser && index == colorIndex,
                onClick = {
                    colorIndex = index
                    isEraser = false
                }
            )
        }
    }
    val brushTools: @Composable () -> Unit = {
        if (!onPhoto) {
            ToolButton(selected = isEraser, onClick = { isEraser = true }) {
                Icon(Icons.Default.CleaningServices, contentDescription = "Gomma")
            }
        }
        BRUSH_SIZES.forEachIndexed { index, _ ->
            ToolButton(selected = index == sizeIndex, onClick = { sizeIndex = index }) {
                Icon(
                    Icons.Default.Brush,
                    contentDescription = "Spessore ${index + 1}",
                    modifier = Modifier.size((14 + index * 6).dp)
                )
            }
        }
    }

    BoxWithConstraints {
        // On a phone in portrait the history buttons would squeeze the title onto two lines
        val portrait = maxHeight > maxWidth

        Scaffold(
            topBar = {
                AppTopBar(
                    title = { Text(if (onPhoto) "Disegna sulla foto" else "Disegno") },
                    navigationIcon = {
                        IconButton(onClick = requestClose) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                        }
                    },
                    actions = {
                        if (!portrait) historyActions()
                        Button(
                            onClick = {
                                isSaving = true
                                scope.launch {
                                    val path = withContext(Dispatchers.IO) {
                                        val base = baseImage
                                        if (onPhoto && base != null) {
                                            exportPhoto(fileStorageManager, base, strokes.toList())
                                        } else exportDrawing(
                                            fileStorageManager = fileStorageManager,
                                            base = baseImage?.takeIf { !baseCleared },
                                            strokes = strokes.toList()
                                        )
                                    }
                                    isSaving = false
                                    if (path != null) {
                                        onDrawingSaved(path)
                                    } else {
                                        Toast.makeText(context, "Impossibile salvare il disegno", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            enabled = hasChanges && !isSaving,
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text(if (isSaving) "Salvataggio..." else "Fatto")
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Square sheet, as large as the screen allows
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .aspectRatio(1f / heightRatio, matchHeightConstraintsFirst = heightRatio >= 1f)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                            .background(Color(CANVAS_COLOR))
                            .clipToBounds()
                            .pointerInput(strokeColor, strokeWidth) {
                                val side = size.width.toFloat()
                                // Both axes as fractions of the width: the same unit for strokes
                                fun normalize(offset: Offset) = Offset(
                                    (offset.x / side).coerceIn(0f, 1f),
                                    (offset.y / side).coerceIn(0f, heightRatio)
                                )
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    val points = mutableListOf(normalize(down.position))
                                    currentPoints = points.toList()
                                    do {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (change.pressed) {
                                            points += normalize(change.position)
                                            currentPoints = points.toList()
                                            change.consume()
                                        }
                                    } while (change.pressed)
                                    strokes.add(DrawStroke(points.toList(), strokeColor, strokeWidth))
                                    redoStack.clear()
                                    currentPoints = emptyList()
                                }
                            }
                    ) {
                        val side = size.width
                        baseImage?.takeIf { !baseCleared }?.let { image ->
                            drawImage(
                                image = image,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(image.width, image.height),
                                dstSize = IntSize(side.toInt(), size.height.toInt())
                            )
                        }
                        strokes.forEach { drawStroke(it, side) }
                        if (currentPoints.isNotEmpty()) {
                            drawStroke(DrawStroke(currentPoints, strokeColor, strokeWidth), side)
                        }
                    }
                }

                // Tools: colors, eraser, brush size (and history in portrait)
                if (portrait) {
                    // Spread over the full width: everything fits on a phone without scrolling
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        colorSwatches(36.dp)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        brushTools()
                        VerticalDivider(modifier = Modifier.height(24.dp))
                        historyActions()
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        colorSwatches(40.dp)
                        brushTools()
                    }
                }
            }
        }

    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Scartare il disegno?") },
            text = { Text("Le modifiche al disegno andranno perse.") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    onCancelClick()
                }) {
                    Text("Scarta", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Continua a disegnare")
                }
            }
        )
    }
}

@Composable
private fun ColorSwatch(color: Color, selected: Boolean, onClick: () -> Unit, size: Dp = 40.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .padding(if (selected) 6.dp else 3.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun ToolButton(selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

private fun DrawScope.drawStroke(stroke: DrawStroke, side: Float) {
    val color = Color(stroke.color)
    val width = stroke.width * side
    if (stroke.points.size == 1) {
        drawCircle(color, radius = width / 2, center = stroke.points[0] * side)
        return
    }
    val path = Path().apply {
        stroke.points.forEachIndexed { i, p ->
            if (i == 0) moveTo(p.x * side, p.y * side) else lineTo(p.x * side, p.y * side)
        }
    }
    drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Renders the drawing to a PNG in the media folder and returns its path, or null on failure. */
private fun exportDrawing(
    fileStorageManager: FileStorageManager,
    base: ImageBitmap?,
    strokes: List<DrawStroke>
): String? {
    val side = DRAWING_SIZE_PX.toFloat()
    val bitmap = createBitmap(DRAWING_SIZE_PX, DRAWING_SIZE_PX)
    return try {
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(CANVAS_COLOR)
        base?.let {
            val src = it.asAndroidBitmap()
            canvas.drawBitmap(src, null, Rect(0, 0, DRAWING_SIZE_PX, DRAWING_SIZE_PX), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        strokes.forEach { stroke ->
            paint.color = stroke.color
            paint.strokeWidth = stroke.width * side
            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                paint.style = Paint.Style.FILL
                canvas.drawCircle(p.x * side, p.y * side, paint.strokeWidth / 2, paint)
                paint.style = Paint.Style.STROKE
            } else {
                val path = android.graphics.Path()
                stroke.points.forEachIndexed { i, p ->
                    if (i == 0) path.moveTo(p.x * side, p.y * side) else path.lineTo(p.x * side, p.y * side)
                }
                canvas.drawPath(path, paint)
            }
        }
        val file = fileStorageManager.createDrawingOutputFile()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        file.absolutePath
    } catch (e: Exception) {
        e.printStackTrace()
        null
    } finally {
        bitmap.recycle()
    }
}

/** Longest side of a photo drawn on: the photo is loaded and saved at most this large. */
private const val PHOTO_MAX_SIDE_PX = 2560
private const val PHOTO_JPEG_QUALITY = 92

/**
 * The photo with the strokes on it, as a new JPEG in the media folder; returns its path, or null
 * on failure. Strokes are in fractions of the width on both axes, as on screen.
 */
private fun exportPhoto(fileStorageManager: FileStorageManager, base: ImageBitmap, strokes: List<DrawStroke>): String? {
    val source = base.asAndroidBitmap()
    val bitmap = source.copy(Bitmap.Config.ARGB_8888, true) ?: return null
    return try {
        val canvas = android.graphics.Canvas(bitmap)
        val side = bitmap.width.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        strokes.forEach { stroke ->
            paint.color = stroke.color
            paint.strokeWidth = stroke.width * side
            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                paint.style = Paint.Style.FILL
                canvas.drawCircle(p.x * side, p.y * side, paint.strokeWidth / 2, paint)
                paint.style = Paint.Style.STROKE
            } else {
                val path = android.graphics.Path()
                stroke.points.forEachIndexed { i, p ->
                    if (i == 0) path.moveTo(p.x * side, p.y * side) else path.lineTo(p.x * side, p.y * side)
                }
                canvas.drawPath(path, paint)
            }
        }
        val file = fileStorageManager.createPhotoOutputFile()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, PHOTO_JPEG_QUALITY, it) }
        file.absolutePath
    } catch (e: Exception) {
        e.printStackTrace()
        null
    } finally {
        bitmap.recycle()
    }
}
