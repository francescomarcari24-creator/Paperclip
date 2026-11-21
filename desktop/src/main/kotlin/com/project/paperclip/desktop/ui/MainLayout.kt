package com.project.paperclip.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.desktop.sync.DesktopSync

/** The window's three panes: sidebar, feed, and the open item (detail or editor). */
@Composable
fun MainLayout(
    state: ArchiveState,
    sync: DesktopSync?,
    searchFocus: FocusRequester,
    busy: Boolean,
    onSyncNow: () -> Unit,
    onImportFiles: () -> Unit,
    onNewFolder: (Folder?) -> Unit,
    onEditFolder: (Folder) -> Unit,
    onDevices: () -> Unit,
    onEmptyTrash: () -> Unit,
    onReadOffline: (ArchiveItem) -> Unit,
    onOpenPdf: (ArchiveItem) -> Unit,
    onMessage: (String) -> Unit,
    onShareItem: (ArchiveItem) -> Unit = {},
    onShareFolder: (Folder) -> Unit = {},
    onShareItems: (Set<Long>) -> Unit = {},
    settings: @Composable () -> Unit = {},
    onOpenHighlights: (ArchiveItem) -> Unit = { state.open(it.id) },
    onCamera: () -> Unit = {},
    onPdfFromImages: () -> Unit = {},
) {
    val pane by state.pane.collectAsState()
    val syncing by (sync?.syncing ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    Row(Modifier.fillMaxSize()) {
        Sidebar(
            state = state,
            onNew = { state.create(it) },
            onImportFiles = onImportFiles,
            onNewFolder = onNewFolder,
            onEditFolder = onEditFolder,
            onDevices = onDevices,
            onShareFolder = onShareFolder,
            onSettings = { state.pane.value = Pane.Settings },
            onHighlights = { state.pane.value = Pane.Highlights },
            onCamera = onCamera,
            onPdfFromImages = onPdfFromImages,
            modifier = Modifier.width(250.dp)
        )
        VerticalDivider()
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            FeedPane(state, searchFocus, syncing, onSyncNow, onEmptyTrash = onEmptyTrash, onShareItems = onShareItems, onMessage = onMessage)
        }
        if (pane !is Pane.Empty) {
            VerticalDivider()
            Box(Modifier.weight(1f).widthIn(min = 420.dp, max = 900.dp).fillMaxHeight()) {
                when (val p = pane) {
                    is Pane.Detail -> DetailPane(state, p.itemId, onReadOffline = onReadOffline, onOpenPdf = onOpenPdf, onMessage = onMessage, onShare = onShareItem)
                    is Pane.Editor -> EditorPane(
                        state, p.itemId, p.type,
                        onDone = { id -> if (id != null) state.open(id) else state.closePane() },
                        onMessage = onMessage
                    )
                    Pane.Devices -> if (sync != null) DevicesPane(sync, onClose = { state.closePane() }, onMessage = onMessage)
                    is Pane.Reader -> ReaderPane(state, p.itemId, onMessage = onMessage)
                    is Pane.Pdf -> PdfPane(state, p.itemId, onMessage = onMessage)
                    Pane.Settings -> settings()
                    is Pane.Drawing -> DrawingPane(state, p.itemId, onMessage = onMessage)
                    Pane.Recorder -> RecorderPane(state, onMessage = onMessage)
                    Pane.Highlights -> HighlightsPane(
                        state,
                        onOpen = { item -> onOpenHighlights(item) },
                        onClose = { state.closePane() }
                    )
                    Pane.Empty -> {}
                }
            }
        }
    }
}
