package com.project.paperclip.ui.trash

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.ui.components.itemTypeIcon
import com.project.paperclip.security.PrivateItems
import androidx.compose.material.icons.filled.Lock
import com.project.paperclip.ui.components.MicFilled
import com.project.paperclip.ui.components.readableWidth
import com.project.paperclip.ui.viewmodel.MainViewModel
import java.util.concurrent.TimeUnit

/** Items deleted in the last [ArchiveItem.TRASH_DAYS] days: restore them or delete them for good. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    viewModel: MainViewModel,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val trashed by viewModel.trashedItems.collectAsState()
    val privateUnlocked by PrivateItems.unlocked.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<ArchiveItem?>(null) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Cestino (${trashed.size})") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    if (trashed.isNotEmpty()) {
                        TextButton(onClick = { confirmEmpty = true }) {
                            Text("Svuota", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (trashed.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Il cestino è vuoto",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Gli elementi eliminati restano qui per ${ArchiveItem.TRASH_DAYS} giorni, poi vengono cancellati per sempre.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .readableWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        text = "Gli elementi vengono cancellati per sempre ${ArchiveItem.TRASH_DAYS} giorni dopo l'eliminazione.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                items(trashed, key = { it.item.id }) { details ->
                    val item = details.item
                    TrashRow(
                        item = item,
                        onRestore = {
                            viewModel.restoreItems(listOf(item))
                            Toast.makeText(context, "Ripristinato", Toast.LENGTH_SHORT).show()
                        },
                        onDelete = { confirmDelete = item },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Svuota il cestino") },
            text = { Text("Gli elementi nel cestino (${trashed.size}) verranno eliminati definitivamente, con i loro file. L'operazione non si può annullare.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteForever(trashed.map { it.item })
                    confirmEmpty = false
                }) { Text("Elimina tutto", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Annulla") } }
        )
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Elimina definitivamente") },
            text = { Text("'${if (item.isPrivate && !privateUnlocked) PRIVATE_TITLE else item.title}' verrà eliminato per sempre. L'operazione non si può annullare.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteForever(listOf(item))
                    confirmDelete = null
                }) { Text("Elimina", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Annulla") } }
        )
    }
}

@Composable
private fun TrashRow(
    item: ArchiveItem,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hidden = item.isPrivate && !PrivateItems.unlocked.collectAsState().value
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (hidden) Icons.Default.Lock else itemTypeIcon(item.itemType),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (hidden) PRIVATE_TITLE else item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = daysLeftLabel(item.deletedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRestore) {
                Icon(Icons.Default.RestoreFromTrash, contentDescription = "Ripristina", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.DeleteForever, contentDescription = "Elimina definitivamente", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun daysLeftLabel(deletedAt: Long?): String {
    val elapsed = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - (deletedAt ?: 0L))
    return when (val left = (ArchiveItem.TRASH_DAYS - elapsed).coerceAtLeast(0)) {
        0L -> "Verrà eliminato oggi"
        1L -> "Verrà eliminato domani"
        else -> "Verrà eliminato tra $left giorni"
    }
}


/** Shown instead of a private item's title while private items are locked. */
private const val PRIVATE_TITLE = "Elemento privato"
