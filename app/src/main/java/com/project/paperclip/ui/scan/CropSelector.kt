package com.project.paperclip.ui.scan

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Default selection: the image with a 10% margin on every side. */
val DefaultCropSelection = Rect(0.1f, 0.1f, 0.9f, 0.9f)

/**
 * Shows [bitmap] fitted in the available space with a draggable selection rectangle on top.
 * [selection] is normalized to the image (0..1 on both axes). Corners and edges resize it,
 * dragging inside moves it.
 */
@Composable
fun CropSelector(
    bitmap: Bitmap,
    selection: Rect,
    onSelectionChange: (Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val touchRadius = with(density) { 32.dp.toPx() }
    val minSidePx = with(density) { 48.dp.toPx() }
    val handleRadius = with(density) { 8.dp.toPx() }
    val strokeWidth = with(density) { 2.dp.toPx() }

    // Where the image actually lands inside the container with ContentScale.Fit
    val imageRect = remember(containerSize, bitmap) {
        if (containerSize.width == 0 || containerSize.height == 0) {
            Rect.Zero
        } else {
            val scale = minOf(
                containerSize.width.toFloat() / bitmap.width,
                containerSize.height.toFloat() / bitmap.height
            )
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            val left = (containerSize.width - w) / 2f
            val top = (containerSize.height - h) / 2f
            Rect(left, top, left + w, top + h)
        }
    }

    val currentSelection by rememberUpdatedState(selection)
    val currentOnChange by rememberUpdatedState(onSelectionChange)

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .pointerInput(imageRect) {
                if (imageRect.isEmpty) return@pointerInput
                var dragLeft = false
                var dragTop = false
                var dragRight = false
                var dragBottom = false
                var dragMove = false
                // Minimum selection size, in normalized units
                val minW = (minSidePx / imageRect.width).coerceAtMost(1f)
                val minH = (minSidePx / imageRect.height).coerceAtMost(1f)

                detectDragGestures(
                    onDragStart = { start ->
                        val r = currentSelection.toScreen(imageRect)
                        val inVerticalSpan = start.y in (r.top - touchRadius)..(r.bottom + touchRadius)
                        val inHorizontalSpan = start.x in (r.left - touchRadius)..(r.right + touchRadius)
                        dragLeft = inVerticalSpan && kotlin.math.abs(start.x - r.left) <= touchRadius
                        dragRight = inVerticalSpan && !dragLeft && kotlin.math.abs(start.x - r.right) <= touchRadius
                        dragTop = inHorizontalSpan && kotlin.math.abs(start.y - r.top) <= touchRadius
                        dragBottom = inHorizontalSpan && !dragTop && kotlin.math.abs(start.y - r.bottom) <= touchRadius
                        dragMove = !(dragLeft || dragRight || dragTop || dragBottom) && r.contains(start)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        val dx = amount.x / imageRect.width
                        val dy = amount.y / imageRect.height
                        val s = currentSelection
                        val updated = if (dragMove) {
                            val moveX = dx.coerceIn(-s.left, 1f - s.right)
                            val moveY = dy.coerceIn(-s.top, 1f - s.bottom)
                            s.translate(moveX, moveY)
                        } else {
                            Rect(
                                left = if (dragLeft) (s.left + dx).coerceIn(0f, s.right - minW) else s.left,
                                top = if (dragTop) (s.top + dy).coerceIn(0f, s.bottom - minH) else s.top,
                                right = if (dragRight) (s.right + dx).coerceIn(s.left + minW, 1f) else s.right,
                                bottom = if (dragBottom) (s.bottom + dy).coerceIn(s.top + minH, 1f) else s.bottom
                            )
                        }
                        if (updated != s) currentOnChange(updated)
                    }
                )
            }
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "Immagine da scansionare",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (imageRect.isEmpty) return@Canvas
            val r = selection.toScreen(imageRect)
            val shade = Color.Black.copy(alpha = 0.55f)

            // Dim everything outside the selection (only over the image itself)
            drawRect(shade, Offset(imageRect.left, imageRect.top), Size(imageRect.width, r.top - imageRect.top))
            drawRect(shade, Offset(imageRect.left, r.bottom), Size(imageRect.width, imageRect.bottom - r.bottom))
            drawRect(shade, Offset(imageRect.left, r.top), Size(r.left - imageRect.left, r.height))
            drawRect(shade, Offset(r.right, r.top), Size(imageRect.right - r.right, r.height))

            drawRect(Color.White, r.topLeft, r.size, style = Stroke(width = strokeWidth))
            listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight).forEach { corner ->
                drawCircle(Color.White, radius = handleRadius, center = corner)
            }
        }
    }
}

private fun Rect.toScreen(imageRect: Rect) = Rect(
    left = imageRect.left + left * imageRect.width,
    top = imageRect.top + top * imageRect.height,
    right = imageRect.left + right * imageRect.width,
    bottom = imageRect.top + bottom * imageRect.height
)

/** Crops [bitmap] to the normalized [selection]. */
fun cropToSelection(bitmap: Bitmap, selection: Rect): Bitmap {
    val x = (selection.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
    val y = (selection.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
    val w = (selection.width * bitmap.width).toInt().coerceIn(1, bitmap.width - x)
    val h = (selection.height * bitmap.height).toInt().coerceIn(1, bitmap.height - y)
    return Bitmap.createBitmap(bitmap, x, y, w, h)
}
