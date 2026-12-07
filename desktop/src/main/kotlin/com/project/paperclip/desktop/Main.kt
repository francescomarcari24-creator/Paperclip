package com.project.paperclip.desktop

import com.project.paperclip.util.RichText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.backup.BackupPassword
import com.project.paperclip.desktop.security.PrivateItems
import com.project.paperclip.desktop.sharing.DesktopSharePackage
import com.project.paperclip.desktop.ui.ArchiveState
import com.project.paperclip.desktop.ui.ConfirmDialog
import com.project.paperclip.desktop.ui.DailyUpdatePrompt
import com.project.paperclip.desktop.ui.Guide
import com.project.paperclip.desktop.ui.GuideHost
import com.project.paperclip.desktop.ui.FileActions
import com.project.paperclip.desktop.ui.FilePickers
import com.project.paperclip.desktop.ui.FolderDialog
import com.project.paperclip.desktop.ui.MainLayout
import com.project.paperclip.desktop.ui.MediaFiles
import com.project.paperclip.desktop.ui.PairingDialog
import com.project.paperclip.desktop.ui.Pane
import com.project.paperclip.desktop.ui.PaperclipTheme
import com.project.paperclip.desktop.ui.PasswordDialog
import com.project.paperclip.desktop.ui.Section
import com.project.paperclip.desktop.ui.SettingsPane
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import javax.swing.UIManager
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.rememberTrayState
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.desktop.reminder.ReminderTimes
import com.project.paperclip.desktop.ui.AppIcon

fun main(args: Array<String>) {
    // Opened again (a .paperclip file, the Start menu): the running Paperclip takes it
    if (!SingleInstance.claim(args)) return
    // Before the services open (and create) the archive: guide after a new install, news after an update
    Guide.onAppStart(archiveExisted = File(DesktopStorage.dataDir, "paperclip.db").exists())
    // Folder pickers (Swing) look like Windows' own dialogs
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val services = AppServices()
    SingleInstance.openAtStart(args)
    // Started with Windows: straight into the notification area
    val startHidden = WindowsStartup.MINIMIZED in args
    application {
        var visible by remember { mutableStateOf(!startHidden) }
        val windowState = rememberWindowState(size = DpSize(1400.dp, 900.dp))
        val trayState = rememberTrayState()
        val icon = rememberVectorPainter(AppIcon.vector)
        // The item of the last notification: clicking the notification opens it
        var notifiedItem by remember { mutableStateOf<Long?>(null) }

        fun show() {
            visible = true
            windowState.isMinimized = false
        }

        fun quit() {
            services.stop()
            exitApplication()
        }

        LaunchedEffect(Unit) {
            // Started once the window listens, so nothing it reports is lost
            services.start()
            launch {
                SingleInstance.opened.collect { files ->
                    show()
                    if (files.isNotEmpty()) services.requests.emit(UiRequest.OpenFiles(files))
                }
            }
            services.requests.collect { request ->
                if (request is UiRequest.Reminder) {
                    val item = request.item
                    notifiedItem = item.id
                    // Title and description of the item; a private one says nothing of itself
                    trayState.sendNotification(
                        Notification(
                            if (item.isPrivate) "Promemoria privato" else item.title.ifBlank { "Promemoria" },
                            if (item.isPrivate) "Apri Paperclip per vederlo"
                            else item.description?.takeIf { it.isNotBlank() }?.let(RichText::strip) ?: "Promemoria da Paperclip",
                            Notification.Type.Info
                        )
                    )
                }
            }
        }
        // Private items are hidden again when the window goes away
        LaunchedEffect(visible, windowState.isMinimized) {
            if (!visible || windowState.isMinimized) PrivateItems.lock()
        }

        Tray(
            icon = icon,
            state = trayState,
            tooltip = "Paperclip",
            // Double click on the icon, or click on a notification
            onAction = {
                show()
                notifiedItem?.let { services.requests.tryEmit(UiRequest.OpenItem(it)) }
                notifiedItem = null
            },
            menu = {
                Item("Apri Paperclip", onClick = ::show)
                Item("Nuova nota", onClick = { show(); services.requests.tryEmit(UiRequest.NewNote) })
                Item("Sincronizza ora", onClick = { services.scope.launch { trayState.sendNotification(Notification("Paperclip", services.sync.syncAll())) } })
                Separator()
                Item("Esci da Paperclip", onClick = ::quit)
            }
        )

        Window(
            onCloseRequest = { if (WindowBehavior.closeToTray) visible = false else quit() },
            visible = visible,
            title = "Paperclip",
            icon = icon,
            state = windowState,
            onPreviewKeyEvent = { WindowKeys.handle(it) }
        ) {
            PaperclipTheme {
                Surface(Modifier.fillMaxSize()) { App(window, services, onQuit = ::quit) }
            }
        }
    }
}

/** What closing the window does: Paperclip keeps running in the notification area unless turned off. */
object WindowBehavior {
    var closeToTray: Boolean
        get() = DesktopSettings.get("closeToTray") != "false"
        set(value) = DesktopSettings.set("closeToTray", value.toString())
}

/** Keyboard shortcuts of the window, set by [App] once its state exists. */
private object WindowKeys {
    var handler: (KeyEvent) -> Boolean = { false }
    fun handle(event: KeyEvent) = handler(event)
}

/** A received `.paperclip` package waiting for the user's "Importa". */
private data class PendingPackage(val file: File, val summary: DesktopSharePackage.Summary)

@Composable
private fun FrameWindowScope.App(window: ComposeWindow, services: AppServices, onQuit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sync = services.sync
    val repository = services.repository
    val pendingPairing by sync.pendingPairing.collectAsState()
    val state = remember { ArchiveState(repository, scope) }
    val pane by state.pane.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val searchFocus = remember { FocusRequester() }

    var busy by remember { mutableStateOf(false) }
    var passwordFor by remember { mutableStateOf<File?>(null) }
    var wrongPassword by remember { mutableStateOf(false) }
    var pendingPackage by remember { mutableStateOf<PendingPackage?>(null) }
    // Folder dialog: (folder being edited, parent of a new one)
    var folderDialog by remember { mutableStateOf<Pair<Folder?, Folder?>?>(null) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }

    fun message(text: String) {
        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) }
    }

    val actions = remember { FileActions(services) { message(it) } }

    // Photos and videos saved by Windows' Camera app become items, like the phone's capture
    val camera = remember {
        com.project.paperclip.desktop.media.WindowsCamera(services.scope) { files ->
            val folderId = (state.section.value as? Section.InFolder)?.folderId
            val result = FileImport.import(files, repository, folderId)
            result.imported.lastOrNull()?.let { state.open(it) }
            message(if (result.imported.size == 1) "Aggiunto dalla fotocamera" else "Aggiunti dalla fotocamera: ${result.imported.size}")
        }
    }

    /** The phone's document scanner, on the PC: pictures chosen in order become one PDF. */
    fun pdfFromImages() {
        val images = FilePickers.open("Scegli le immagini, nell'ordine delle pagine", multiple = true, parent = window)
            .filter { FileImport.typeOf(it) == ItemType.PHOTO }
            .sortedBy { it.name }
        if (images.isEmpty()) return
        scope.launch {
            busy = true
            runCatching {
                val title = "Scansione del " + java.text.SimpleDateFormat("d MMM yyyy HH:mm", java.util.Locale.ITALIAN).format(java.util.Date())
                FileImport.imagesToPdf(images, repository, (state.section.value as? Section.InFolder)?.folderId, title)
            }.onSuccess { state.open(it); message("PDF di ${images.size} pagine creato") }
                .onFailure { message("PDF non creato: ${it.message}") }
            busy = false
        }
    }
    val writing by actions.busy.collectAsState()

    LaunchedEffect(Unit) { repository.purgeExpiredTrash() }
    // The weekly link check's verdicts, shown on cards and in the detail
    LaunchedEffect(Unit) { services.linkChecker.state.collect { state.brokenLinks.value = services.linkChecker.broken(it) } }

    /** A backup is restored with the saved password first, then the user is asked. */
    fun restore(file: File, password: CharArray?) {
        scope.launch {
            busy = true
            val tried = password ?: BackupPassword.get()
            when (val result = BackupImport.import(file, tried)) {
                is BackupImport.Result.Success -> message("Backup ripristinato: ${result.items} elementi")
                BackupImport.Result.PasswordNeeded -> { wrongPassword = false; passwordFor = file }
                // A wrong saved password: ask without saying "errata", the user typed nothing yet
                BackupImport.Result.WrongPassword -> { wrongPassword = password != null; passwordFor = file }
                is BackupImport.Result.Failed -> message("Ripristino non riuscito: ${result.message}")
            }
            busy = false
        }
    }

    fun importFiles(files: List<File>) {
        if (files.isEmpty()) return
        val single = files.singleOrNull()?.takeIf { it.name.endsWith(".zip", ignoreCase = true) || it.name.endsWith(".paperclip", ignoreCase = true) }
        scope.launch {
            // A .paperclip file is either a package someone shared or a backup: same extension
            when (single?.let { services.sharePackage.inspect(it) }) {
                DesktopSharePackage.Kind.SHARE -> {
                    runCatching { services.sharePackage.summary(single) }
                        .onSuccess { pendingPackage = PendingPackage(single, it) }
                        .onFailure { message("Il file non si apre: ${it.message}") }
                    return@launch
                }
                DesktopSharePackage.Kind.BACKUP -> {
                    restore(single, null)
                    return@launch
                }
                else -> {}
            }
            busy = true
            val folderId = (state.section.value as? Section.InFolder)?.folderId
            val result = FileImport.import(files, repository, folderId)
            result.imported.singleOrNull()?.let { state.open(it) }
            message(
                buildString {
                    append(if (result.imported.size == 1) "1 file importato" else "${result.imported.size} file importati")
                    if (result.skipped.isNotEmpty()) append(" · non supportati: ${result.skipped.joinToString()}")
                }
            )
            busy = false
        }
    }

    // Requests from the notification area, notifications and other launches
    var dueReminder by remember { mutableStateOf<ArchiveItem?>(null) }
    LaunchedEffect(Unit) {
        services.requests.collect { request ->
            when (request) {
                is UiRequest.OpenFiles -> { window.toFront(); importFiles(request.files) }
                is UiRequest.OpenItem -> { window.toFront(); state.open(request.itemId) }
                UiRequest.NewNote -> { window.toFront(); state.create(ItemType.NOTE) }
                is UiRequest.Reminder -> if (window.isVisible) dueReminder = request.item
            }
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
            event.isCtrlPressed && event.key == Key.Comma -> { state.pane.value = Pane.Settings; true }
            event.isCtrlPressed && event.key == Key.E -> {
                (pane as? Pane.Detail)?.let { detail ->
                    scope.launch {
                        val item = repository.item(detail.itemId).firstOrNull()?.item
                        if (item != null && (!item.isPrivate || PrivateItems.unlocked.value) && item.deletedAt == null) state.edit(item.id, item.itemType)
                    }
                }
                true
            }
            event.key == Key.Escape && state.selected.value.isNotEmpty() -> { state.clearSelection(); true }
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
            Item("Nuovo disegno") { state.create(ItemType.DRAWING) }
            Item("Nuova registrazione audio") { state.create(ItemType.AUDIO) }
            Item("Foto o video dalla fotocamera") { if (!camera.open()) message("Fotocamera di Windows non disponibile") }
            Item("PDF da immagini (scansione)…") { pdfFromImages() }
            Item("Importa file…") { importFiles(FilePickers.open("Importa file in Paperclip", multiple = true, parent = window)) }
            Item("Apri un file .paperclip…") {
                FilePickers.open("Apri un pacchetto o un backup di Paperclip", parent = window).firstOrNull()?.let { importFiles(listOf(it)) }
            }
            Separator()
            Item("Crea un backup…") { actions.createBackup() }
            Menu("Esporta in altri formati") {
                Item("Markdown (Obsidian)…") { actions.exportMarkdown() }
                Item("Segnalibri del browser…") { actions.exportBookmarks() }
                Item("Evidenziazioni (Readwise CSV)…") { actions.exportHighlights() }
            }
            Separator()
            Item("Impostazioni", shortcut = KeyShortcut(Key.Comma, ctrl = true)) { state.pane.value = Pane.Settings }
            Item("Apri la cartella dei dati") { scope.launch { MediaFiles.openWithSystem(DesktopStorage.dataDir) } }
            Separator()
            Item("Esci da Paperclip", onClick = onQuit)
        }
        Menu("Vista") {
            Item("Tutti") { state.select(Section.All) }
            Item("Fissati") { state.select(Section.Pinned) }
            Item("Da leggere") { state.select(Section.Unread) }
            Item("Archivio") { state.select(Section.Archive) }
            Item("Cestino") { state.select(Section.Trash) }
            Separator()
            Item("Cerca", shortcut = KeyShortcut(Key.F, ctrl = true)) { runCatching { searchFocus.requestFocus() } }
            Item("Seleziona tutti gli elementi") { state.selectAll() }
            Item("Evidenziazioni") { state.pane.value = Pane.Highlights }
        }
    }

    Box(Modifier.fillMaxSize()) {
        MainLayout(
            state = state,
            sync = sync,
            searchFocus = searchFocus,
            busy = busy || writing,
            onSyncNow = { scope.launch { message(sync.syncAll()) } },
            onImportFiles = { importFiles(FilePickers.open("Importa file in Paperclip", multiple = true, parent = window)) },
            onNewFolder = { parent -> folderDialog = null to parent },
            onEditFolder = { folder -> folderDialog = folder to null },
            onDevices = { state.pane.value = Pane.Devices },
            onEmptyTrash = { confirmEmptyTrash = true },
            onReadOffline = { item -> state.pane.value = Pane.Reader(item.id); scope.launch { repository.markOpened(item) } },
            onOpenPdf = { item -> state.pane.value = Pane.Pdf(item.id); scope.launch { repository.markOpened(item) } },
            onMessage = ::message,
            onShareItem = { actions.shareItem(it) },
            onShareFolder = { actions.shareFolder(it) },
            settings = { SettingsPane(services, actions, state, onClose = { state.closePane() }, onMessage = ::message) },
            onShareItems = { actions.shareItems(it) },
            onCamera = {
                if (camera.open()) message("Fotocamera di Windows aperta: le foto e i video che scatti finiscono in Paperclip")
                else message("Fotocamera di Windows non disponibile")
            },
            onPdfFromImages = { pdfFromImages() },
            onOpenHighlights = { item ->
                state.pane.value = if (item.itemType == ItemType.PDF) Pane.Pdf(item.id) else Pane.Reader(item.id)
            },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    dueReminder?.let { item ->
        AlertDialog(
            onDismissRequest = { dueReminder = null },
            title = { Text("Promemoria") },
            text = {
                if (item.isPrivate && !PrivateItems.unlocked.value) Text("Elemento privato")
                else Column {
                    Text(item.title.ifBlank { "Elemento" }, style = MaterialTheme.typography.titleMedium)
                    item.description?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(RichText.strip(it), maxLines = 8, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dueReminder = null; state.open(item.id) }) { Text("Apri") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { dueReminder = null; services.reminders.snooze(item); message("Te lo ricordo tra ${ReminderTimes.SNOOZE_MINUTES} minuti") }) {
                        Text("Tra ${ReminderTimes.SNOOZE_MINUTES} min")
                    }
                    TextButton(onClick = { dueReminder = null }) { Text("Fatto") }
                }
            }
        )
    }

    // First start of the day: a newer version on GitHub is offered
    DailyUpdatePrompt()

    // New install: the guide (later from Settings → Novità); after an update: the news
    GuideHost()

    pendingPairing?.let { pending ->
        PairingDialog(pending, onConfirm = { sync.confirmPairing() }, onCancel = { sync.cancelPairing() })
    }

    passwordFor?.let { file ->
        PasswordDialog(
            wrongPassword = wrongPassword,
            onConfirm = { password -> passwordFor = null; restore(file, password) },
            onDismiss = { passwordFor = null }
        )
    }

    pendingPackage?.let { (file, summary) ->
        AlertDialog(
            onDismissRequest = { pendingPackage = null },
            title = { Text("Importare \"${summary.title}\"?") },
            text = {
                Text(
                    buildString {
                        summary.sender?.let { append("Da $it. ") }
                        append(if (summary.itemCount == 1) "1 elemento" else "${summary.itemCount} elementi")
                        if (summary.folderCount > 0) append(if (summary.folderCount == 1) " in 1 cartella" else " in ${summary.folderCount} cartelle")
                        append(". Si aggiungono all'archivio: niente del tuo viene sostituito, salvo versioni più vecchie degli stessi elementi.")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingPackage = null
                    scope.launch {
                        busy = true
                        runCatching { services.sharePackage.import(file) }
                            .onSuccess { message("Importati: ${it.added} nuovi, ${it.updated} aggiornati") }
                            .onFailure { message("Importazione non riuscita: ${it.message}") }
                        busy = false
                    }
                }) { Text("Importa") }
            },
            dismissButton = { TextButton(onClick = { pendingPackage = null }) { Text("Annulla") } }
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
