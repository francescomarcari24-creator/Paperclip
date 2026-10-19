package com.project.paperclip.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.ui.graphics.vector.ImageVector
import com.project.paperclip.data.model.ItemType

/** The icon of an item type in compact lists (trash, Riscopri). */
fun itemTypeIcon(type: ItemType): ImageVector = when (type) {
    ItemType.LINK -> Icons.Default.Link
    ItemType.PHOTO -> Icons.Default.PhotoCamera
    ItemType.VIDEO -> Icons.Default.Videocam
    ItemType.AUDIO -> MicFilled
    ItemType.NOTE -> Icons.AutoMirrored.Filled.Notes
    ItemType.CHECKLIST -> Icons.Default.Checklist
    ItemType.DRAWING -> Icons.Default.Brush
    ItemType.PDF -> Icons.Default.PictureAsPdf
}

/** The name of an item type, as the settings list it. */
fun itemTypeLabel(type: ItemType): String = when (type) {
    ItemType.LINK -> "Link"
    ItemType.PHOTO -> "Immagini"
    ItemType.VIDEO -> "Video"
    ItemType.AUDIO -> "Audio"
    ItemType.NOTE -> "Note"
    ItemType.CHECKLIST -> "Checklist"
    ItemType.DRAWING -> "Disegni"
    ItemType.PDF -> "PDF"
}
