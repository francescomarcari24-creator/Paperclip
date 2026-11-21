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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.DesktopStorage
import com.project.paperclip.desktop.backup.BackupArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.util.UUID

/** A stroke in fractions of the canvas width and height (phone: `DrawStroke`, normalized by the side). */
data class DrawStroke(val points: List<Offset>, val color: Int, val width: Float)

/** The phone's drawing tools (ui/drawing/DrawingScreen.kt). */
object DrawingTools {
    /** A new drawing is a square PNG of this size on white, as on the phone. */
    const val SIZE_PX = 1080
    const val PHOTO_JPEG_QUALITY = 92
    val PALETTE = listOf(
        Color(0xFF1C1B1F), Color(0xFFE53935), Color(0xFFFB8C00), Color(0xFFFDD835),
        Color(0xFF43A047), Color(0xFF1E88E5), Color(0xFF8E24AA), Color(0xFF6D4C41)
    )
    /** Brush widths as fractions of the canvas width. */
    val BRUSH_SIZES = listOf(0.006f, 0.014f, 0.03f)

    /**
     * Renders [strokes] over [base] (the drawing being edited, or the photo) and writes a new
     * file in the media folder: a PNG for a drawing, a JPEG at the photo's size for a photo.
     * Returns the stored path.
     */
    fun export(base: SkiaImage?, strokes: List<DrawStroke>, photo: Boolean): String {
        val width = if (photo && base != null) base.width else SIZE_PX
        val height = if (photo && base != null) base.height else SIZE_PX
        val surface = Surface.makeRasterN32Premul(width, height)
        val canvas = surface.canvas
        canvas.clear(Color.White.toArgb())
        base?.let { canvas.drawImageRect(it, Rect.makeWH(width.toFloat(), height.toFloat())) }
        val paint = Paint().apply {
            isAntiAlias = true
            strokeCap = PaintStrokeCap.ROUND
            strokeJoin = PaintStrokeJoin.ROUND
        }
        strokes.forEach { stroke ->
            paint.color = stroke.color
            paint.strokeWidth = stroke.width * width
            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                paint.mode = PaintMode.FILL
                canvas.drawCircle(p.x * width, p.y * height, paint.strokeWidth / 2, paint)
            } else {
                paint.mode = PaintMode.STROKE
                // Segments with round caps: the same line as a path with round joins
                stroke.points.zipWithNext { a, b ->
                    canvas.drawLine(a.x * width, a.y * height, b.x * width, b.y * height, paint)
                }
            }
        }
        val image = surface.makeImageSnapshot()
        val (format, quality, extension, prefix) = if (photo) listOf(EncodedImageFormat.JPEG, PHOTO_JPEG_QUALITY, "jpg", "photo")
        else listOf(EncodedImageFormat.PNG, 100, "png", "drawing")
        val name = "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID()}.$extension"
        val bytes = image.encodeToData(format as EncodedImageFormat, quality as Int)!!.bytes
        File(DesktopStorage.mediaDir, name).writeBytes(bytes)
        return BackupArchive.localMediaPath(DesktopStorage.mediaDir, name)
    }
}

/**
 * Drawing (phone: `DrawingScreen`): a new drawing, an existing one to change ([itemId] of a
 * drawing), or a photo to draw on ([itemId] of a photo: no eraser, saved as a new JPEG that
 * replaces the old file, like the phone's editor does).
 */
@Composable
fun DrawingPane(state: ArchiveState, itemId: Long?, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val repository = state.repository
    val scope = rememberCoroutineScope()
    val strokes = remember(itemId) { mutableStateListOf<DrawStroke>() }
    val redo = remember(itemId) { mutableStateListOf<DrawStroke>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var colorIndex by remember { mutableIntStateOf(0) }
    var sizeIndex by remember { mutableIntStateOf(1) }
    var eraser by remember { mutableStateOf(false) }
    var item by remember(itemId) { mutableStateOf<ArchiveItem?>(null) }
    var base by remember(itemId) { mutableStateOf<SkiaImage?>(null) }
    var baseCleared by remember(itemId) { mutableStateOf(false) }
    var title by remember(itemId) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(itemId) {
        if (itemId == null) return@LaunchedEffect
        val loaded = repository.item(itemId).first()?.item ?: return@LaunchedEffect
        item = loaded
        title = loaded.title
        base = withContext(Dispatchers.IO) {
            MediaFiles.resolve(loaded.contentUrl)?.let { runCatching { SkiaImage.makeFromEncoded(it.readBytes()) }.getOrNull() }
        }
    }
    val photo = item?.itemType == ItemType.PHOTO
    val shownBase = base?.takeIf { !baseCleared || photo }
    val baseBitmap: ImageBitmap? = remember(shownBase) { shownBase?.toComposeImageBitmap() }
    val ratio = if (photo && base != null) base!!.width.toFloat() / base!!.height else 1f
    val strokeColor = if (eraser) Color.White.toArgb() else DrawingTools.PALETTE[colorIndex].toArgb()
    val strokeWidth = DrawingTools.BRUSH_SIZES[sizeIndex] * if (eraser) 2f else 1f

    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            runCatching {
                val path = withContext(Dispatchers.IO) { DrawingTools.export(shownBase, strokes.toList(), photo) }
                val now = System.currentTimeMillis()
                val existing = item
                val id = if (existing == null) {
                    repository.saveItemWithTags(
                        ArchiveItem(title = title.ifBlank { "Disegno" }, itemType = ItemType.DRAWING, contentUrl = path, folderId = (state.section.value as? Section.InFolder)?.folderId, createdAt = now, updatedAt = now),
                        emptyList()
                    )
                } else {
                    repository.update(existing.copy(title = title.ifBlank { existing.title }, contentUrl = path))
                    // The replaced file goes, as the phone's editor does on save
                    BackupArchive.mediaFileName(existing.contentUrl)?.let { File(DesktopStorage.mediaDir, it).delete() }
                    existing.id
                }
                state.open(id)
                onMessage(if (photo) "Foto aggiornata" else "Disegno salvato")
            }.onFailure { onMessage("Salvataggio non riuscito: ${it.message}") }
            saving = false
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true, placeholder = { Text(if (photo) "Titolo della foto" else "Titolo del disegno") }, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { itemId?.let { state.open(it) } ?: state.closePane() }) { Text("Annulla") }
            Button(enabled = !saving && (strokes.isNotEmpty() || baseCleared), onClick = ::save) { Text("Salva") }
        }
        // Tools: colors, eraser, sizes, history
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DrawingTools.PALETTE.forEachIndexed { index, color ->
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(color)
                        .border(if (!eraser && colorIndex == index) 3.dp else 1.dp, if (!eraser && colorIndex == index) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.2f), CircleShape)
                        .clickable { colorIndex = index; eraser = false }
                )
            }
            Spacer(Modifier.width(8.dp))
            if (!photo) {
                IconButton(onClick = { eraser = !eraser }) {
                    Icon(Icons.Outlined.CleaningServices, contentDescription = "Gomma", tint = if (eraser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            DrawingTools.BRUSH_SIZES.forEachIndexed { index, _ ->
                Box(
                    Modifier.size(32.dp).clip(CircleShape)
                        .background(if (sizeIndex == index) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { sizeIndex = index },
                    contentAlignment = Alignment.Center
                ) { Box(Modifier.size((6 + index * 6).dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface)) }
            }
            Spacer(Modifier.weight(1f))
            IconButton(enabled = strokes.isNotEmpty(), onClick = { redo += strokes.removeAt(strokes.lastIndex) }) {
                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Annulla tratto")
            }
            IconButton(enabled = redo.isNotEmpty(), onClick = { strokes += redo.removeAt(redo.lastIndex) }) {
                Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Ripeti tratto")
            }
            IconButton(onClick = { strokes.clear(); redo.clear(); baseCleared = true }) {
                Icon(Icons.Outlined.DeleteSweep, contentDescription = if (photo) "Togli i tratti" else "Cancella tutto")
            }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = maxWidth / maxHeight > ratio).background(Color.White)) {
                baseBitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize()) }
                Canvas(
                    Modifier.fillMaxSize()
                        .pointerInput(strokeColor, strokeWidth) {
                            detectTapGestures { offset ->
                                strokes += DrawStroke(listOf(Offset(offset.x / size.width, offset.y / size.height)), strokeColor, strokeWidth)
                                redo.clear()
                            }
                        }
                        .pointerInput(strokeColor, strokeWidth) {
                            detectDragGestures(
                                onDragStart = { offset -> current = listOf(Offset(offset.x / size.width, offset.y / size.height)) },
                                onDrag = { change, _ -> current = current + Offset(change.position.x / size.width, change.position.y / size.height) },
                                onDragEnd = {
                                    if (current.isNotEmpty()) strokes += DrawStroke(current, strokeColor, strokeWidth)
                                    current = emptyList()
                                    redo.clear()
                                },
                                onDragCancel = { current = emptyList() }
                            )
                        }
                ) {
                    fun draw(stroke: DrawStroke) {
                        val w = stroke.width * size.width
                        if (stroke.points.size == 1) {
                            val p = stroke.points[0]
                            drawCircle(Color(stroke.color), w / 2, Offset(p.x * size.width, p.y * size.height))
                        } else {
                            val path = Path()
                            stroke.points.forEachIndexed { i, p ->
                                if (i == 0) path.moveTo(p.x * size.width, p.y * size.height) else path.lineTo(p.x * size.width, p.y * size.height)
                            }
                            drawPath(path, Color(stroke.color), style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                    strokes.forEach(::draw)
                    if (current.isNotEmpty()) draw(DrawStroke(current, strokeColor, strokeWidth))
                }
            }
        }
    }
}
