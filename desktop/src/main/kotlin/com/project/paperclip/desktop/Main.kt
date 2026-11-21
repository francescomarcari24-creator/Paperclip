package com.project.paperclip.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.ui.ArchiveState
import com.project.paperclip.desktop.ui.ConfirmDialog
import com.project.paperclip.desktop.ui.PairingDialog
import com.project.paperclip.desktop.sync.DeletedItem
import com.project.paperclip.desktop.sync.DesktopSync
import com.project.paperclip.desktop.ui.MainLayout
import com.project.paperclip.desktop.ui.DetailPane
import com.project.paperclip.desktop.ui.EditorPane
import com.project.paperclip.desktop.ui.FeedPane
import com.project.paperclip.desktop.ui.FolderDialog
import com.project.paperclip.desktop.ui.Pane
import com.project.paperclip.desktop.ui.PasswordDialog
import com.project.paperclip.desktop.ui.Section
import com.project.paperclip.desktop.ui.Sidebar
import com.project.paperclip.desktop.ui.PaperclipTheme
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.io.File

fun main() = application {
    val state = rememberWindowState(size = DpSize(1400.dp, 900.dp))
    Window(onCloseRequest = ::exitApplication, title = "Paperclip", state = state, onPreviewKeyEvent = { WindowKeys.handle(it) }) {
        PaperclipTheme {
            Surface(Modifier.fillMaxSize()) { App(window) }
        }
    }
}

/** Keyboard shortcuts of the window, set by [App] once its state exists. */
private object WindowKeys {
    var handler: (KeyEvent) -> Boolean = { false }
    fun handle(event: KeyEvent) = handler(event)
}

@Composable
private fun FrameWindowScope.App(window: ComposeWindow) {
    val scope = rememberCoroutineScope()
    val sync = remember { DesktopSync(DesktopStorage.database, DesktopStorage.mediaDir, DesktopStorage.dataDir, scope) }
    val repository = remember {
        DesktopRepository(DesktopStorage.database, DesktopStorage.mediaDir) { items ->
            // Remembered so the sync deletes them on the other devices too
            val now = System.currentTimeMillis()
            sync.deletedItems.record(items.map { DeletedItem.of(it, now) })
        }
    }
    val pendingPairing by sync.pendingPairing.collectAsState()
    val state = remember { ArchiveState(repository, scope) }
    val pane by state.pane.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val searchFocus = remember { FocusRequester() }

    var busy by remember { mutableStateOf(false) }
    var passwordFor by remember { mutableStateOf<File?>(null) }
    var wrongPassword by remember { mutableStateOf(false) }
    // Folder dialog: (folder being edited, parent of a new one)
    var folderDialog by remember { mutableStateOf<Pair<Folder?, Folder?>?>(null) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }

    fun message(text: String) {
        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) }
    }

    LaunchedEffect(Unit) { repository.purgeExpiredTrash() }

    // The PC is visible to the user's devices and syncs with them while the app is open
    DisposableEffect(sync) {
        runCatching { sync.start() }.onFailure { message("Sincronizzazione non avviata: ${it.message}") }
        onDispose { sync.stop() }
    }

    fun importFiles(files: List<File>) {
        if (files.isEmpty()) return
        // A Paperclip backup dropped on the window is restored, any other file becomes an item
        val backup = files.singleOrNull()?.takeIf { it.name.endsWith(".zip", ignoreCase = true) || it.name.endsWith(".paperclip", ignoreCase = true) }
        scope.launch {
            busy = true
            if (backup != null) {
                runBackupImport(backup, null, onPassword = { wrong -> wrongPassword = wrong; passwordFor = backup }, onMessage = ::message)
            } else {
                val folderId = (state.section.value as? Section.InFolder)?.folderId
                val result = FileImport.import(files, repository, folderId)
                result.imported.singleOrNull()?.let { state.open(it) }
                message(
                    buildString {
                        append(if (result.imported.size == 1) "1 file importato" else "${result.imported.size} file importati")
                        if (result.skipped.isNotEmpty()) append(" · non supportati: ${result.skipped.joinToString()}")
                    }
                )
            }
            busy = false
        }
    }

    // Files dropped anywhere on the window
    DisposableEffect(window) {
        val target = DropTarget(window, object : DropTargetAdapter() {
            override fun drop(event: DropTargetDropEvent) {
                event.acceptDrop(DnDConstants.ACTION_COPY)
                @Suppress("UNCHECKED_CAST")
                val files = runCatching { event.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<File> }.getOrNull()
                event.dropComplete(files != null)
                files?.let(::importFiles)
            }
        })
        window.dropTarget = target
        onDispose { window.dropTarget = null }
    }

    WindowKeys.handler = handler@{ event ->
        if (event.type != KeyEventType.KeyDown) return@handler false
        when {
            event.isCtrlPressed && event.key == Key.F -> { runCatching { searchFocus.requestFocus() }; true }
            event.isCtrlPressed && event.key == Key.N -> { state.create(ItemType.NOTE); true }
            event.isCtrlPressed && event.key == Key.L -> { state.create(ItemType.LINK); true }
            event.isCtrlPressed && event.key == Key.E -> {
                (pane as? Pane.Detail)?.let { detail ->
                    scope.launch {
                        val item = repository.item(detail.itemId).firstOrNull()?.item
                        if (item != null && !item.isPrivate && item.deletedAt == null) state.edit(item.id, item.itemType)
                    }
                }
                true
            }
            event.key == Key.Escape && pane !is Pane.Empty -> {
                when (val p = pane) {
                    is Pane.Editor -> p.itemId?.let { state.open(it) } ?: state.closePane()
                    is Pane.Reader -> state.open(p.itemId)
                    is Pane.Pdf -> state.open(p.itemId)
                    else -> state.closePane()
                }
                true
            }
            else -> false
        }
    }

    MenuBar {
        Menu("File") {
            Item("Nuova nota", shortcut = KeyShortcut(Key.N, ctrl = true)) { state.create(ItemType.NOTE) }
            Item("Nuova checklist") { state.create(ItemType.CHECKLIST) }
            Item("Nuovo link", shortcut = KeyShortcut(Key.L, ctrl = true)) { state.create(ItemType.LINK) }
            Item("Importa file…") { importFiles(chooseFiles(window, "Importa file in Paperclip", multiple = true)) }
            Separator()
            Item("Ripristina un backup del telefono…") {
                chooseFiles(window, "Ripristina un backup di Paperclip", multiple = false).firstOrNull()?.let { importFiles(listOf(it)) }
            }
            Item("Apri la cartella dei dati") { scope.launch { com.project.paperclip.desktop.ui.MediaFiles.openWithSystem(DesktopStorage.dataDir) } }
            Separator()
            Item("Esci") { kotlin.system.exitProcess(0) }
        }
        Menu("Vista") {
            Item("Tutti") { state.select(Section.All) }
            Item("Fissati") { state.select(Section.Pinned) }
            Item("Da leggere") { state.select(Section.Unread) }
            Item("Archivio") { state.select(Section.Archive) }
            Item("Cestino") { state.select(Section.Trash) }
            Separator()
            Item("Cerca", shortcut = KeyShortcut(Key.F, ctrl = true)) { runCatching { searchFocus.requestFocus() } }
        }
    }

    Box(Modifier.fillMaxSize()) {
        MainLayout(
            state = state,
            sync = sync,
            searchFocus = searchFocus,
            busy = busy,
            onSyncNow = { scope.launch { message(sync.syncAll()) } },
            onImportFiles = { importFiles(chooseFiles(window, "Importa file in Paperclip", multiple = true)) },
            onNewFolder = { parent -> folderDialog = null to parent },
            onEditFolder = { folder -> folderDialog = folder to null },
            onDevices = { state.pane.value = Pane.Devices },
            onEmptyTrash = { confirmEmptyTrash = true },
            onReadOffline = { item -> state.pane.value = Pane.Reader(item.id); scope.launch { repository.markOpened(item) } },
            onOpenPdf = { item -> state.pane.value = Pane.Pdf(item.id); scope.launch { repository.markOpened(item) } },
            onMessage = ::message,
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    pendingPairing?.let { pending ->
        PairingDialog(pending, onConfirm = { sync.confirmPairing() }, onCancel = { sync.cancelPairing() })
    }

    passwordFor?.let { file ->
        PasswordDialog(
            wrongPassword = wrongPassword,
            onConfirm = { password ->
                passwordFor = null
                scope.launch {
                    busy = true
                    runBackupImport(file, password, onPassword = { wrong -> wrongPassword = wrong; passwordFor = file }, onMessage = ::message)
                    busy = false
                }
            },
            onDismiss = { passwordFor = null }
        )
    }

    folderDialog?.let { (editing, parent) ->
        val tree by state.folderTree.collectAsState()
        FolderDialog(
            tree = tree,
            editing = editing,
            parent = parent,
            onSave = { folder -> folderDialog = null; scope.launch { repository.saveFolder(folder) } },
            onDelete = { folder ->
                folderDialog = null
                if (state.section.value == Section.InFolder(folder.id)) state.select(Section.All)
                scope.launch { repository.deleteFolder(folder) }
            },
            onDismiss = { folderDialog = null }
        )
    }

    if (confirmEmptyTrash) {
        ConfirmDialog(
            title = "Svuotare il cestino?",
            text = "Tutti gli elementi nel cestino e i loro file verranno eliminati. Non si può annullare.",
            confirm = "Svuota",
            onConfirm = {
                confirmEmptyTrash = false
                val trashed = state.items.value.map { it.item }
                state.closePane()
                scope.launch { repository.deleteForever(trashed); message("Cestino svuotato") }
            },
            onDismiss = { confirmEmptyTrash = false }
        )
    }
}

private suspend fun runBackupImport(file: File, password: CharArray?, onPassword: (wrong: Boolean) -> Unit, onMessage: (String) -> Unit) {
    when (val result = BackupImport.import(file, password)) {
        is BackupImport.Result.Success -> onMessage("Backup ripristinato: ${result.items} elementi")
        BackupImport.Result.PasswordNeeded -> onPassword(false)
        BackupImport.Result.WrongPassword -> onPassword(true)
        is BackupImport.Result.Failed -> onMessage("Ripristino non riuscito: ${result.message}")
    }
}

private fun chooseFiles(window: ComposeWindow, title: String, multiple: Boolean): List<File> {
    val dialog = FileDialog(window, title, FileDialog.LOAD)
    dialog.isMultipleMode = multiple
    dialog.isVisible = true
    return dialog.files.orEmpty().toList()
}
