package com.project.paperclip.desktop.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.project.paperclip.data.model.ItemType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val ItemType.label: String
    get() = when (this) {
        ItemType.LINK -> "Link"
        ItemType.PHOTO -> "Foto"
        ItemType.VIDEO -> "Video"
        ItemType.AUDIO -> "Audio"
        ItemType.NOTE -> "Nota"
        ItemType.CHECKLIST -> "Checklist"
        ItemType.DRAWING -> "Disegno"
        ItemType.PDF -> "PDF"
    }

val ItemType.icon: ImageVector
    get() = when (this) {
        ItemType.LINK -> Icons.Outlined.Link
        ItemType.PHOTO -> Icons.Outlined.Image
        ItemType.VIDEO -> Icons.Outlined.Movie
        ItemType.AUDIO -> Icons.Outlined.Mic
        ItemType.NOTE -> Icons.AutoMirrored.Outlined.Notes
        ItemType.CHECKLIST -> Icons.Outlined.Checklist
        ItemType.DRAWING -> Icons.Outlined.Brush
        ItemType.PDF -> Icons.Outlined.PictureAsPdf
    }

private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALIAN)
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)

/** "oggi 14:32", "ieri 09:10", "3 nov 2026". */
fun formatDate(millis: Long): String {
    val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    return when (time.toLocalDate()) {
        today -> "oggi ${time.format(timeFormat)}"
        today.minusDays(1) -> "ieri ${time.format(timeFormat)}"
        else -> time.format(dayFormat)
    }
}

/** A folder or tag color stored as "#RRGGBB" (or "#AARRGGBB"); null if it can't be read. */
fun parseColor(hex: String?): Color? = runCatching {
    val value = hex!!.removePrefix("#").toLong(16)
    if (hex.length <= 7) Color(0xFF000000 or value) else Color(value)
}.getOrNull()
