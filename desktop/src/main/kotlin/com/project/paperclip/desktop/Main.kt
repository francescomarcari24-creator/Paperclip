package com.project.paperclip.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.util.LinkUrls
import com.project.paperclip.util.RichText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.awt.FileDialog
import java.io.File

/** Same as FEED_COLUMN_MIN_WIDTH in :app; it will come from the shared UI. */
private val FEED_COLUMN_MIN_WIDTH = 300.dp

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Paperclip",
        state = rememberWindowState(size = DpSize(1200.dp, 800.dp)),
    ) {
        MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
            FeedWindow(window)
        }
    }
}

/** The feed as on the phone: pinned items first, then newest; no archived or trashed items. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedWindow(window: ComposeWindow) {
    val database = DesktopStorage.database
    val items by remember {
        database.archiveDao().getFilteredItemsFlow(null, emptyList(), 0, null, emptyList(), 0)
    }.collectAsState(initial = emptyList())
    val folders by remember { database.folderDao().getAllFoldersFlow() }.collectAsState(initial = emptyList())
    val folderTree = remember(folders) { FolderTree(folders) }

    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var importing by remember { mutableStateOf(false) }
    // Backup waiting for its password, and whether the last one was wrong
    var passwordFor by remember { mutableStateOf<File?>(null) }
    var wrongPassword by remember { mutableStateOf(false) }

    fun runImport(file: File, password: CharArray?) {
        scope.launch {
            importing = true
            val result = BackupImport.import(file, password)
            importing = false
            when (result) {
                is BackupImport.Result.Success -> {
                    passwordFor = null
                    snackbar.showSnackbar("Backup ripristinato: ${result.items} elementi")
                }
                BackupImport.Result.PasswordNeeded -> {
                    wrongPassword = false
                    passwordFor = file
                }
                BackupImport.Result.WrongPassword -> {
                    wrongPassword = true
                    passwordFor = file
                }
                is BackupImport.Result.Failed -> {
                    passwordFor = null
                    snackbar.showSnackbar("Ripristino non riuscito: ${result.message}")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Paperclip") },
                    actions = {
                        TextButton(enabled = !importing, onClick = {
                            chooseBackup(window)?.let { runImport(it, null) }
                        }) { Text("Importa backup") }
                    }
                )
                if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    "L'archivio è vuoto. Importa un backup del telefono per iniziare.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            // Same adaptive grid as the phone/tablet feed: columns are added as the window widens
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Adaptive(FEED_COLUMN_MIN_WIDTH),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalItemSpacing = 12.dp,
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                items(items, key = { it.item.id }) { details -> ItemCard(details, folderTree) }
            }
        }
    }

    passwordFor?.let { file ->
        PasswordDialog(
            wrongPassword = wrongPassword,
            onConfirm = { runImport(file, it) },
            onDismiss = { passwordFor = null }
        )
    }
}

private fun chooseBackup(window: ComposeWindow): File? {
    val dialog = FileDialog(window, "Importa un backup di Paperclip", FileDialog.LOAD)
    dialog.isVisible = true
    val name = dialog.file ?: return null
    return File(dialog.directory, name)
}

@Composable
private fun PasswordDialog(wrongPassword: Boolean, onConfirm: (CharArray) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Backup protetto") },
        text = {
            Column {
                Text("Inserisci la password del backup.")
                Spacer(Modifier.height(12.dp))
                OutlinedSecureTextField(
                    state = state,
                    label = { Text("Password") },
                    isError = wrongPassword,
                    supportingText = if (wrongPassword) {
                        { Text("Password errata") }
                    } else null
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(state.text.toString().toCharArray()) }) { Text("Ripristina") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

private val ItemType.label: String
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

private val gson = Gson()
private val checklistType = object : TypeToken<List<ChecklistItem>>() {}.type

/** Placeholder card: the full phone cards come with the shared UI (phase 3). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ItemCard(details: ArchiveItemWithDetails, folderTree: FolderTree) {
    val item = details.item
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Private items stay hidden: unlocking them on the desktop comes later
        if (item.isPrivate) {
            Text(
                "Elemento privato",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
            return@Card
        }
        val imagePath = item.contentUrl.takeIf { item.itemType == ItemType.PHOTO || item.itemType == ItemType.DRAWING }
        imagePath?.let { Thumbnail(it) }
        Column(Modifier.padding(16.dp)) {
            Text(
                listOfNotNull(
                    item.itemType.label,
                    "Fissato".takeIf { item.isPinned },
                    "Da leggere".takeIf { item.isUnread }
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            val body = when (item.itemType) {
                ItemType.LINK -> LinkUrls.normalize(item.contentUrl)
                ItemType.CHECKLIST -> item.checklistJson?.let { json ->
                    val entries: List<ChecklistItem> = runCatching { gson.fromJson<List<ChecklistItem>>(json, checklistType) }
                        .getOrNull().orEmpty()
                    entries.joinToString("\n") { (if (it.isChecked) "☑ " else "☐ ") + it.text }
                }
                else -> null
            }?.takeIf { it.isNotBlank() }
            val description = item.description
            if (body != null || !description.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    // Notes and descriptions through the phone's own RichText: same formatting
                    body?.let { AnnotatedString(it) } ?: remember(description) { RichText.render(description.orEmpty()) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val folderId = item.folderId
            if (folderId != null || details.tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (folderId != null && details.folder != null) {
                        SuggestionChip(onClick = {}, label = { Text(folderTree.pathLabel(folderId)) })
                    }
                    details.tags.forEach { tag -> SuggestionChip(onClick = {}, label = { Text("#${tag.name}") }) }
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(path: String) {
    val bitmap by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching { SkiaImage.makeFromEncoded(File(path).readBytes()).toComposeImageBitmap() }.getOrNull()
        }
    }
    bitmap?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(160.dp)
        )
    }
}
