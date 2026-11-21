package com.project.paperclip.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MarkunreadMailbox
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemType

/** Sections, folder tree and tags: the phone's drawer and filter chips in one column. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Sidebar(
    state: ArchiveState,
    onNew: (ItemType) -> Unit,
    onImportFiles: () -> Unit,
    onNewFolder: (parent: Folder?) -> Unit,
    onEditFolder: (Folder) -> Unit,
    onDevices: () -> Unit,
    onShareFolder: (Folder) -> Unit = {},
    onSettings: () -> Unit = {},
    onHighlights: () -> Unit = {},
    onCamera: () -> Unit = {},
    onPdfFromImages: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val section by state.section.collectAsState()
    val tree by state.folderTree.collectAsState()
    val tags by state.tags.collectAsState()
    val tagFilter by state.tagFilter.collectAsState()

    Column(
        modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp)
    ) {
        NewItemButton(onNew, onImportFiles, onCamera, onPdfFromImages, Modifier.padding(horizontal = 12.dp).fillMaxWidth())
        Spacer(Modifier.height(12.dp))

        SidebarRow("Tutti", Icons.Outlined.Inbox, section == Section.All) { state.select(Section.All) }
        SidebarRow("Fissati", Icons.Outlined.PushPin, section == Section.Pinned) { state.select(Section.Pinned) }
        SidebarRow("Da leggere", Icons.Outlined.MarkunreadMailbox, section == Section.Unread) { state.select(Section.Unread) }
        SidebarRow("Archivio", Icons.Outlined.Archive, section == Section.Archive) { state.select(Section.Archive) }
        SidebarRow("Cestino", Icons.Outlined.Delete, section == Section.Trash) { state.select(Section.Trash) }
        SidebarRow("Evidenziazioni", Icons.Outlined.BorderColor, false, onClick = onHighlights)

        HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 12.dp))
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Cartelle", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = { onNewFolder(null) }) { Icon(Icons.Outlined.Add, contentDescription = "Nuova cartella") }
        }
        tree.entries.forEach { entry ->
            val folder = entry.folder
            SidebarRow(
                label = folder.name,
                icon = Icons.Outlined.Folder,
                selected = section == Section.InFolder(folder.id),
                indent = entry.depth,
                iconTint = parseColor(folder.colorHex),
                onSecondary = { onEditFolder(folder) },
                onShare = { onShareFolder(folder) },
            ) { state.select(Section.InFolder(folder.id)) }
        }
        if (tree.entries.isEmpty()) {
            Text(
                "Nessuna cartella",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }

        if (tags.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 12.dp))
            Text("Tag", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                tags.forEach { tag ->
                    FilterChip(
                        selected = tag.id in tagFilter,
                        onClick = { state.toggleTag(tag.id) },
                        label = { Text("#${tag.name}") }
                    )
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 12.dp))
        SidebarRow("Dispositivi", Icons.Outlined.Devices, false, onClick = onDevices)
        SidebarRow("Impostazioni", Icons.Outlined.Settings, false, onClick = onSettings)
    }
}

@Composable
private fun NewItemButton(onNew: (ItemType) -> Unit, onImportFiles: () -> Unit, onCamera: () -> Unit, onPdfFromImages: () -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        androidx.compose.material3.Button(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Nuovo")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Every kind the phone creates: written here, drawn, recorded, captured, scanned or imported
            listOf(ItemType.NOTE to "Nota", ItemType.CHECKLIST to "Checklist", ItemType.LINK to "Link", ItemType.DRAWING to "Disegno", ItemType.AUDIO to "Registrazione audio").forEach { (type, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(type.icon, contentDescription = null) },
                    onClick = { open = false; onNew(type) }
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Foto o video dalla fotocamera") },
                leadingIcon = { Icon(ItemType.PHOTO.icon, contentDescription = null) },
                onClick = { open = false; onCamera() }
            )
            DropdownMenuItem(
                text = { Text("PDF da immagini (scansione)…") },
                leadingIcon = { Icon(ItemType.PDF.icon, contentDescription = null) },
                onClick = { open = false; onPdfFromImages() }
            )
            DropdownMenuItem(
                text = { Text("Importa file (foto, video, audio, PDF)…") },
                leadingIcon = { Icon(ItemType.VIDEO.icon, contentDescription = null) },
                onClick = { open = false; onImportFiles() }
            )
        }
    }
}

@Composable
private fun SidebarRow(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    indent: Int = 0,
    iconTint: androidx.compose.ui.graphics.Color? = null,
    onSecondary: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 1.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                .clickable(onClick = onClick)
                .padding(start = 12.dp + (indent * 16).dp, end = 4.dp)
                .height(40.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = iconTint ?: MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onSecondary != null) {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                    Text("⋯", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (onSecondary != null) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Modifica cartella…") }, onClick = { menu = false; onSecondary() })
                onShare?.let { share -> DropdownMenuItem(text = { Text("Condividi cartella (.paperclip)…") }, onClick = { menu = false; share() }) }
            }
        }
    }
}

/** A small round color dot. */
@Composable
fun ColorDot(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).clip(CircleShape).background(color))
}
