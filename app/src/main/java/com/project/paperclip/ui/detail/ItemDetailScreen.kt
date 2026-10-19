package com.project.paperclip.ui.detail

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.core.net.toUri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.project.paperclip.ui.video.VideoUrlUtil
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.project.paperclip.ui.components.AppTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.ui.video.InAppVideoViewerScreen
import com.project.paperclip.ui.viewmodel.MainViewModel
import com.project.paperclip.util.AudioPlayerManager
import com.project.paperclip.util.FileStorageManager
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.project.paperclip.ui.components.readableWidth
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.ui.components.TWO_PANE_MIN_WIDTH
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.automirrored.filled.MenuBook
import com.project.paperclip.ui.pdf.PdfViewerScreen
import com.project.paperclip.ui.pdf.PdfExportDialog
import com.project.paperclip.data.model.PdfHighlight
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import com.project.paperclip.ui.pdf.openPdfExternally
import com.project.paperclip.util.PdfPageDecoder
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.core.content.ContextCompat
import com.project.paperclip.reminder.ReminderScheduler
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.sharing.HtmlPage
import com.project.paperclip.sharing.ShareActions
import com.project.paperclip.sharing.SharePackage
import com.project.paperclip.sharing.ShareSelection
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import com.project.paperclip.content.AudioTranscriber
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.readaloud.ReadAloud
import com.project.paperclip.readaloud.ReadAloudBar
import com.project.paperclip.readaloud.ReadAloudText
import com.project.paperclip.ui.reader.ReadingProgress
import androidx.compose.material3.FilterChip
import androidx.compose.ui.text.AnnotatedString
import com.project.paperclip.content.ContentIndexer
import com.project.paperclip.ui.reader.OfflineReaderScreen
import com.project.paperclip.security.PrivateItems
import com.project.paperclip.linkcheck.LinkChecker
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.runtime.LaunchedEffect
import androidx.fragment.app.FragmentActivity
import androidx.compose.material.icons.filled.Lock
import com.project.paperclip.ui.reader.ArticleHighlightRow
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.util.LinkUrls
import com.project.paperclip.util.ReaderMode
import com.project.paperclip.util.RichText

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemDetailScreen(
    itemId: Long,
    repository: ArchiveRepository,
    mainViewModel: MainViewModel,
    audioPlayerManager: AudioPlayerManager,
    onBackClick: () -> Unit,
    onEditClick: (Long) -> Unit,
    onItemDeleted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fileStorageManager = remember { FileStorageManager(context) }

    // Observed, so pin/archive/checklist changes show up without manual state patching
    val itemWithDetails by remember(itemId) { repository.getItemWithDetailsFlow(itemId) }
        .collectAsState(initial = null)
    // Offline copy of a link's article, saved by ContentIndexer or by the in-app reader mode
    val itemContent by remember(itemId) { repository.getItemContentFlow(itemId) }.collectAsState(initial = null)
    val offlineArticle = remember(itemContent?.articleJson) { ReaderMode.fromJson(itemContent?.articleJson) }
    var showOfflineReader by remember { mutableStateOf(false) }
    var showInAppVideoViewer by remember { mutableStateOf(false) }
    var showPdfViewer by remember { mutableStateOf(false) }
    var pdfViewerPage by remember { mutableIntStateOf(0) }

    val currentItem = itemWithDetails?.item

    // "Lavoro › Progetti": the folder's place in the tree
    val folders by mainViewModel.folders.collectAsState()
    // Links found broken by the weekly check, by item id
    val brokenLinks by remember { LinkChecker.brokenFlow(context.applicationContext) }.collectAsState(initial = emptyMap())
    val folderPath = remember(folders, currentItem?.folderId) {
        currentItem?.folderId?.let { FolderTree(folders).pathLabel(it) }?.takeIf { it.isNotEmpty() }
    }

    fun openPdf(page: Int) {
        pdfViewerPage = page
        showPdfViewer = true
        currentItem?.let(mainViewModel::markOpened)
    }

    fun openInApp() {
        showInAppVideoViewer = true
        currentItem?.let(mainViewModel::markOpened)
    }

    var offlineScrollTo by remember { mutableStateOf<String?>(null) }

    /** [highlightId]: a highlight to show, from the list under the link. */
    fun openOffline(highlightId: String? = null) {
        offlineScrollTo = highlightId
        showOfflineReader = true
        currentItem?.let(mainViewModel::markOpened)
    }

    // "40%": read again when coming back from the reader
    val offlineProgress = remember(showOfflineReader, itemId) { ReadingProgress.label(ReadingProgress.get(context, itemId)) }

    val readAloud by ReadAloud.state.collectAsState()
    val readingThis = readAloud?.takeIf { it.itemId == itemId }
    // The article of a link (its offline copy) or the text of a note; hidden while it is being read
    val listenToItem: (() -> Unit)? = currentItem?.takeIf { readingThis == null }?.let { item ->
        when {
            item.itemType == ItemType.LINK && offlineArticle != null -> {
                {
                    // As the reader shows it, so the reader can mark the block being read
                    val shown = ReaderMode.scriptFree(offlineArticle, item.contentUrl ?: "about:blank")
                    ReadAloud.start(context, item.id, item.title.ifBlank { offlineArticle.title }, ReadAloudText.fromArticle(shown))
                }
            }
            item.itemType == ItemType.NOTE && !item.description.isNullOrBlank() -> {
                { ReadAloud.start(context, item.id, item.title, ReadAloudText.fromNote(item.title, item.description)) }
            }
            else -> null
        }
    }

    var showReminderDialog by remember { mutableStateOf(false) }
    var showExactAlarmDialog by remember { mutableStateOf(false) }
    val reminderScheduler = remember { ReminderScheduler(context) }
    // Without exact alarms the reminder still fires, only some minutes late: offer to allow them
    fun checkExactAlarms() {
        if (!reminderScheduler.canScheduleExact()) showExactAlarmDialog = true
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "Notifiche disattivate: il promemoria non verrà mostrato", Toast.LENGTH_LONG).show()
        }
        checkExactAlarms()
    }

    if (showReminderDialog && currentItem != null) {
        ReminderDialog(
            initialMinutes = currentItem.reminderMinutes,
            initialDays = currentItem.reminderDays,
            onConfirm = { minutes, days ->
                showReminderDialog = false
                mainViewModel.setReminder(currentItem, minutes, days)
                Toast.makeText(
                    context,
                    "Promemoria: ${ReminderScheduler.describe(minutes, days).replaceFirstChar { it.lowercase() }}",
                    Toast.LENGTH_SHORT
                ).show()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    checkExactAlarms()
                }
            },
            onRemove = if (currentItem.reminderMinutes != null) {
                {
                    showReminderDialog = false
                    mainViewModel.setReminder(currentItem, null, 0)
                    Toast.makeText(context, "Promemoria rimosso", Toast.LENGTH_SHORT).show()
                }
            } else null,
            onDismiss = { showReminderDialog = false }
        )
    }

    if (showExactAlarmDialog && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        AlertDialog(
            onDismissRequest = { showExactAlarmDialog = false },
            title = { Text("Orario preciso") },
            text = {
                Text("Per ricevere il promemoria esattamente all'orario scelto, consenti a Paperclip \"Sveglie e promemoria\". Altrimenti potrebbe arrivare con qualche minuto di ritardo.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showExactAlarmDialog = false
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
                    )
                }) { Text("Apri impostazioni") }
            },
            dismissButton = {
                TextButton(onClick = { showExactAlarmDialog = false }) { Text("Non ora") }
            }
        )
    }

    // A private item asks for the screen lock first, also when opened from a notification or the widget
    val privateUnlocked by PrivateItems.unlocked.collectAsState()
    if (currentItem?.isPrivate == true && !privateUnlocked) {
        PrivateGate(onBackClick)
        return
    }

    if (showPdfViewer && !currentItem?.contentUrl.isNullOrEmpty()) {
        PdfViewerScreen(
            pdfPath = currentItem.contentUrl,
            title = currentItem.title,
            onBackClick = { showPdfViewer = false },
            initialPage = pdfViewerPage,
            highlights = remember(currentItem.highlightsJson) { PdfHighlight.fromJson(currentItem.highlightsJson) },
            onHighlightsChange = { mainViewModel.savePdfHighlights(currentItem.id, it) }
        )
        return
    }

    if (showOfflineReader && offlineArticle != null) {
        OfflineReaderScreen(
            itemId = itemId,
            article = offlineArticle,
            url = currentItem?.contentUrl,
            highlights = remember(currentItem?.highlightsJson) { ArticleHighlight.fromJson(currentItem?.highlightsJson) },
            onHighlightsChange = { list -> currentItem?.let { mainViewModel.saveArticleHighlights(it.id, list) } },
            onBackClick = { showOfflineReader = false },
            scrollToHighlight = offlineScrollTo
        )
        return
    }

    if (showInAppVideoViewer && !currentItem?.contentUrl.isNullOrEmpty()) {
        InAppVideoViewerScreen(
            videoPath = currentItem.contentUrl,
            title = currentItem.title,
            onBackClick = { showInAppVideoViewer = false },
            onArticleExtracted = { article, pageUrl ->
                // Only the item's own page (not one reached through its links), and only when the
                // background extraction found nothing: pages built by scripts
                if (currentItem.itemType == ItemType.LINK && offlineArticle == null &&
                    LinkUrls.samePage(pageUrl, currentItem.contentUrl)
                ) {
                    scope.launch { ContentIndexer.saveArticle(context, currentItem, article) }
                }
            }
        )
        return
    }

    Scaffold(
        topBar = {
            AppTopBar(
                // The title is shown in the content, below the bar: a long one would squeeze the actions
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    if (currentItem != null && itemWithDetails != null) {
                        // Reminder Action
                        IconButton(onClick = { showReminderDialog = true }) {
                            if (currentItem.reminderMinutes != null) {
                                Icon(
                                    Icons.Default.NotificationsActive,
                                    contentDescription = "Promemoria impostato",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(Icons.Default.NotificationsNone, contentDescription = "Imposta promemoria")
                            }
                        }

                        // Archive / Unarchive Action
                        IconButton(
                            onClick = {
                                val isCurrentlyArchived = currentItem.isArchived
                                mainViewModel.toggleArchive(itemWithDetails!!) {
                                    Toast.makeText(
                                        context,
                                        if (isCurrentlyArchived) "Elemento ripristinato dall'archivio" else "Elemento spostato nell'archivio",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    onBackClick()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (currentItem.isArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                                contentDescription = if (currentItem.isArchived) "Ripristina" else "Archivia"
                            )
                        }

                        // Share Action: the content itself, a Paperclip file, or a web page
                        Box {
                            var shareMenu by remember { mutableStateOf(false) }
                            IconButton(onClick = { shareMenu = true }) {
                                Icon(Icons.Default.Share, contentDescription = "Condividi")
                            }
                            DropdownMenu(expanded = shareMenu, onDismissRequest = { shareMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Condividi contenuto") },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                    onClick = {
                                        shareMenu = false
                                        shareItemContent(context, itemWithDetails!!)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Invia a chi usa Paperclip") },
                                    leadingIcon = { Icon(Icons.Default.Attachment, contentDescription = null) },
                                    onClick = {
                                        shareMenu = false
                                        scope.launch {
                                            ShareActions.share(context, "application/octet-stream", "Invia con") {
                                                val database = PaperclipDatabase.getDatabase(context)
                                                SharePackage(context).write(ShareSelection.ofItems(database, listOf(itemId)), currentItem.title)
                                            }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Crea una pagina web") },
                                    leadingIcon = { Icon(Icons.Default.Language, contentDescription = null) },
                                    onClick = {
                                        shareMenu = false
                                        scope.launch {
                                            ShareActions.share(context, "text/html", "Invia la pagina con") {
                                                val database = PaperclipDatabase.getDatabase(context)
                                                HtmlPage(context).write(ShareSelection.ofItems(database, listOf(itemId)), currentItem.title)
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        // Edit Action
                        IconButton(onClick = { onEditClick(itemId) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Modifica")
                        }

                        // Delete Action: to the trash, so no confirmation is needed
                        IconButton(onClick = {
                            mainViewModel.deleteItem(itemWithDetails!!)
                            Toast.makeText(context, "Spostato nel cestino", Toast.LENGTH_SHORT).show()
                            onItemDeleted()
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Elimina", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        },
        bottomBar = { readingThis?.let { ReadAloudBar(it) } },
        floatingActionButton = {
            if (currentItem != null && currentItem.itemType in GALLERY_TYPES) {
                ExtendedFloatingActionButton(
                    onClick = {
                        scope.launch {
                            val path = currentItem.contentUrl
                            if (!path.isNullOrEmpty()) {
                                val success = if (currentItem.itemType != ItemType.VIDEO) {
                                    fileStorageManager.savePhotoToGallery(path)
                                } else {
                                    fileStorageManager.saveVideoToGallery(path)
                                }
                                if (success) {
                                    Toast.makeText(
                                        context,
                                        when (currentItem.itemType) {
                                            ItemType.VIDEO -> "Video salvato nella Galleria!"
                                            ItemType.DRAWING -> "Disegno salvato nella Galleria!"
                                            else -> "Immagine salvata nella Galleria!"
                                        },
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    Toast.makeText(context, "Impossibile salvare il file", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    icon = { Icon(Icons.Default.Download, contentDescription = "Salva in Galleria") },
                    text = { Text("Salva in Galleria") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    ) { innerPadding ->
        if (itemWithDetails == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Elemento non trovato")
            }
        } else {
            val details = itemWithDetails!!
            val item = details.item

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Landscape tablet: the content (media, note text, checklist, player) fills the
                // left side, its details sit on the right instead of leaving the screen half empty
                val hasContent = item.itemType !in FILE_TYPES || !item.contentUrl.isNullOrBlank()
                val sideBySide = hasContent && maxWidth > maxHeight && maxWidth >= TWO_PANE_MIN_WIDTH
                if (sideBySide) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        // Media get the larger share: they are rarely square
                        val mediaPane = Modifier
                            .weight(1.5f)
                            .fillMaxHeight()
                        val textPane = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                        when (item.itemType) {
                            ItemType.DRAWING -> DrawingImage(
                                path = item.contentUrl,
                                modifier = Modifier.fillMaxHeight()
                            )

                            ItemType.PHOTO, ItemType.VIDEO -> {
                                val isVideo = item.itemType == ItemType.VIDEO
                                FittedMedia(
                                    data = File(item.contentUrl!!),
                                    isVideoFrame = isVideo,
                                    showPlay = isVideo,
                                    onClick = if (isVideo) {
                                        { showInAppVideoViewer = true }
                                    } else null,
                                    modifier = mediaPane
                                )
                            }

                            ItemType.LINK -> if (!item.previewImageUrl.isNullOrBlank()) {
                                FittedMedia(
                                    data = item.previewImageUrl,
                                    isVideoFrame = false,
                                    showPlay = VideoUrlUtil.isVideoLink(item.contentUrl),
                                    onClick = ::openInApp,
                                    modifier = mediaPane
                                )
                            } else {
                                LinkPlaceholder(
                                    url = item.contentUrl,
                                    onClick = ::openInApp,
                                    modifier = mediaPane
                                )
                            }

                            ItemType.PDF -> FittedMedia(
                                data = File(item.contentUrl!!),
                                isVideoFrame = false,
                                showPlay = false,
                                onClick = { openPdf(0) },
                                isPdfPage = true,
                                modifier = mediaPane
                            )

                            ItemType.AUDIO -> AudioPanel(item, audioPlayerManager, modifier = textPane)

                            ItemType.CHECKLIST -> ContentSheet(modifier = textPane) {
                                ChecklistContent(details, onToggle = { id, checked -> mainViewModel.updateChecklistItem(details, id, checked) })
                            }

                            ItemType.NOTE -> ContentSheet(modifier = textPane) {
                                Text(
                                    text = remember(item.description) {
                                        item.description?.takeIf { it.isNotBlank() }?.let(RichText::render)
                                            ?: AnnotatedString("Nessun testo")
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (item.description.isNullOrBlank()) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                        ) {
                            DetailHeader(details, folderPath)
                            Spacer(modifier = Modifier.height(16.dp))
                            DetailTitle(item, showDescription = item.itemType != ItemType.NOTE)
                            if (item.itemType == ItemType.NOTE) listenToItem?.let { ListenButton(it) }
                            ReadStateChip(item, onToggle = { mainViewModel.setRead(item, item.isUnread) })
                            if (item.itemType == ItemType.LINK) {
                                Spacer(modifier = Modifier.height(20.dp))
                                LinkActions(
                                    url = item.contentUrl,
                                    onOpenInApp = ::openInApp,
                                    onOpenOffline = if (offlineArticle != null) ({ openOffline() }) else null,
                                    offlineProgress = offlineProgress,
                                    onListen = listenToItem,
                                    onOpenedExternally = { mainViewModel.markOpened(item) },
                                    broken = brokenLinks[item.id] == item.contentUrl
                                )
                                if (offlineArticle != null) ArticleHighlightList(item, onOpen = { openOffline(it) })
                            }
                            if (item.itemType == ItemType.PDF) {
                                Spacer(modifier = Modifier.height(20.dp))
                                PdfActions(item, onOpenPage = { openPdf(it) })
                            }
                            if (item.itemType == ItemType.AUDIO) TranscriptCard(item, itemContent)
                            DetailTags(details)
                            // Room for the "Salva in Galleria" button
                            if (item.itemType in GALLERY_TYPES) Spacer(modifier = Modifier.height(72.dp))
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .readableWidth()
                            .padding(16.dp)
                    ) {
                        DetailHeader(details, folderPath)

                        Spacer(modifier = Modifier.height(16.dp))

                        DetailTitle(item)
                        if (item.itemType == ItemType.NOTE) listenToItem?.let { ListenButton(it) }

                        ReadStateChip(item, onToggle = { mainViewModel.setRead(item, item.isUnread) })

                        Spacer(modifier = Modifier.height(20.dp))

                        // Content View based on ItemType
                        when (item.itemType) {
                            ItemType.LINK -> {
                                if (!item.previewImageUrl.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(220.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable {
                                                openInApp()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(item.previewImageUrl)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = null,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                        if (VideoUrlUtil.isVideoLink(item.contentUrl)) {
                                            Box(
                                                modifier = Modifier
                                                    .size(56.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.7f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Default.PlayArrow,
                                                    contentDescription = "Guarda Video",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(36.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                }

                                LinkActions(
                                    url = item.contentUrl,
                                    onOpenInApp = ::openInApp,
                                    onOpenOffline = if (offlineArticle != null) ({ openOffline() }) else null,
                                    offlineProgress = offlineProgress,
                                    onListen = listenToItem,
                                    onOpenedExternally = { mainViewModel.markOpened(item) },
                                    broken = brokenLinks[item.id] == item.contentUrl
                                )
                                if (offlineArticle != null) ArticleHighlightList(item, onOpen = { openOffline(it) })
                            }

                            ItemType.PHOTO -> {
                                if (!item.contentUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(File(item.contentUrl))
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = null,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp)),
                                        contentScale = ContentScale.FillWidth
                                    )
                                }
                            }

                            ItemType.DRAWING -> {
                                DrawingImage(
                                    path = item.contentUrl,
                                    modifier = Modifier
                                        .widthIn(max = 480.dp)
                                        .fillMaxWidth()
                                )
                            }

                            ItemType.VIDEO -> {
                                if (!item.contentUrl.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(16f / 9f)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.Black)
                                            .clickable {
                                                showInAppVideoViewer = true
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(File(item.contentUrl))
                                                .decoderFactory(VideoFrameDecoder.Factory())
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = "Copertina Video",
                                            modifier = Modifier.matchParentSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(64.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.7f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.PlayArrow,
                                                contentDescription = "Riproduci Video In-App",
                                                tint = Color.White,
                                                modifier = Modifier.size(40.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            ItemType.PDF -> {
                                if (!item.contentUrl.isNullOrBlank()) {
                                    // First page as the cover: tap to read the whole document
                                    AsyncImage(
                                        model = remember(item.contentUrl) {
                                            ImageRequest.Builder(context)
                                                .data(File(item.contentUrl))
                                                .decoderFactory(PdfPageDecoder.Factory())
                                                .crossfade(true)
                                                .build()
                                        },
                                        contentDescription = "Prima pagina del PDF",
                                        modifier = Modifier
                                            .widthIn(max = 480.dp)
                                            .fillMaxWidth()
                                            .align(Alignment.CenterHorizontally)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.White)
                                            .clickable { openPdf(0) },
                                        contentScale = ContentScale.FillWidth
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                }
                                PdfActions(item, onOpenPage = { openPdf(it) })
                            }

                            ItemType.AUDIO -> {
                                AudioPlayerCard(item, audioPlayerManager)
                                Spacer(modifier = Modifier.height(12.dp))
                                TranscriptCard(item, itemContent)
                            }

                            ItemType.CHECKLIST -> {
                                ChecklistContent(details, onToggle = { id, checked -> mainViewModel.updateChecklistItem(details, id, checked) })
                            }

                            ItemType.NOTE -> {
                                // Note text rendered in description block above
                            }
                        }

                        DetailTags(details)

                        // Extra padding at bottom for FAB
                        if (item.itemType in GALLERY_TYPES) {
                            Spacer(modifier = Modifier.height(72.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun shareItemContent(context: android.content.Context, details: ArchiveItemWithDetails) {
    val item = details.item
    val sendIntent = Intent(Intent.ACTION_SEND)

    when (item.itemType) {
        ItemType.LINK -> {
            sendIntent.type = "text/plain"
            sendIntent.putExtra(Intent.EXTRA_SUBJECT, item.title)
            sendIntent.putExtra(Intent.EXTRA_TEXT, "${item.title}\n${item.contentUrl ?: ""}")
        }
        ItemType.PHOTO, ItemType.VIDEO, ItemType.AUDIO, ItemType.DRAWING, ItemType.PDF -> {
            if (!item.contentUrl.isNullOrEmpty()) {
                val file = File(item.contentUrl)
                if (file.exists()) {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val mimeType = when (item.itemType) {
                        ItemType.VIDEO -> "video/*"
                        ItemType.AUDIO -> "audio/*"
                        ItemType.PDF -> "application/pdf"
                        else -> "image/*"
                    }
                    sendIntent.type = mimeType
                    sendIntent.putExtra(Intent.EXTRA_STREAM, uri)
                    sendIntent.putExtra(Intent.EXTRA_TEXT, item.title)
                    sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                sendIntent.type = "text/plain"
                sendIntent.putExtra(Intent.EXTRA_TEXT, "${item.title}\n${item.description ?: ""}")
            }
        }
        ItemType.NOTE, ItemType.CHECKLIST -> {
            sendIntent.type = "text/plain"
            sendIntent.putExtra(Intent.EXTRA_SUBJECT, item.title)
            sendIntent.putExtra(Intent.EXTRA_TEXT, "${item.title}\n\n${item.description ?: ""}")
        }
    }

    val shareIntent = Intent.createChooser(sendIntent, "Condividi con...")
    context.startActivity(shareIntent)
}

@Composable
private fun DetailHeader(details: ArchiveItemWithDetails, folderPath: String?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (details.folder != null) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = folderPath ?: details.folder.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.width(1.dp))
        }

        val dateStr = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.ITALIAN).format(Date(details.item.createdAt))
        Text(
            text = dateStr,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DetailTitle(item: ArchiveItem, showDescription: Boolean = true) {
    Text(
        text = item.title,
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
    )

    if (showDescription && !item.description.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = remember(item.description) { RichText.render(item.description) },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Read / "Da leggere" toggle of a link or PDF; nothing for other types. */
@Composable
private fun ReadStateChip(item: ArchiveItem, onToggle: () -> Unit) {
    if (!item.hasReadState) return
    Spacer(modifier = Modifier.height(12.dp))
    FilterChip(
        selected = item.isUnread,
        onClick = onToggle,
        label = { Text(if (item.isUnread) "Da leggere" else "Letto") },
        leadingIcon = {
            Icon(
                imageVector = if (item.isUnread) Icons.Default.Bookmark else Icons.Default.Check,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailTags(details: ArchiveItemWithDetails) {
    if (details.tags.isEmpty()) return
    Spacer(modifier = Modifier.height(24.dp))
    Text(
        text = "Etichette",
        style = MaterialTheme.typography.labelLarge
    )
    Spacer(modifier = Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        details.tags.forEach { tag ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            ) {
                Text(
                    text = "#${tag.name}",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

/** Square drawing on a white sheet; the modifier decides whether width or height drives its size. */
@Composable
private fun DrawingImage(path: String?, modifier: Modifier = Modifier) {
    if (path.isNullOrBlank()) return
    val context = LocalContext.current
    AsyncImage(
        model = remember(path) {
            ImageRequest.Builder(context)
                .data(File(path))
                .crossfade(true)
                .build()
        },
        contentDescription = null,
        modifier = modifier
            .aspectRatio(1f, matchHeightConstraintsFirst = true)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White),
        contentScale = ContentScale.Fit
    )
}

/**
 * An image (photo file, video frame or link preview URL) as large as [modifier] allows while
 * keeping its proportions, centered. The image is sized to its own aspect ratio (once loaded),
 * so the rounded corners follow it instead of the empty space around it.
 */
@Composable
private fun FittedMedia(
    data: Any,
    isVideoFrame: Boolean,
    showPlay: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** [data] is a PDF file: shows its first page. */
    isPdfPage: Boolean = false
) {
    val context = LocalContext.current
    var aspectRatio by remember(data) { mutableStateOf<Float?>(null) }
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val ratio = aspectRatio
        val containerRatio = maxWidth / maxHeight
        val sizeModifier = when {
            ratio == null -> Modifier.fillMaxSize()
            // Wider than the pane: the width is the limit
            ratio >= containerRatio -> Modifier.fillMaxWidth().aspectRatio(ratio)
            else -> Modifier.fillMaxHeight().aspectRatio(ratio, matchHeightConstraintsFirst = true)
        }
        Box(
            modifier = sizeModifier
                .clip(RoundedCornerShape(16.dp))
                .then(if (isVideoFrame) Modifier.background(Color.Black) else Modifier)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = remember(data, isVideoFrame, isPdfPage) {
                    ImageRequest.Builder(context)
                        .data(data)
                        .apply { if (isVideoFrame) decoderFactory(VideoFrameDecoder.Factory()) }
                        .apply { if (isPdfPage) decoderFactory(PdfPageDecoder.Factory()) }
                        .crossfade(true)
                        .build()
                },
                contentDescription = if (isVideoFrame) "Copertina Video" else null,
                onSuccess = { state ->
                    val size = state.painter.intrinsicSize
                    if (size.width > 0f && size.height > 0f) aspectRatio = size.width / size.height
                },
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Fit
            )
            if (showPlay) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.7f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Riproduci Video In-App",
                        tint = Color.White,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }
    }
}

/**
 * Buttons of a PDF (read and highlight in the app, open elsewhere, export) and the list of its
 * highlights: tapping one opens the reader on its page.
 */
@Composable
private fun PdfActions(item: ArchiveItem, onOpenPage: (Int) -> Unit) {
    val path = item.contentUrl
    if (path.isNullOrBlank()) return
    val context = LocalContext.current
    val highlights = remember(item.highlightsJson) { PdfHighlight.sorted(PdfHighlight.fromJson(item.highlightsJson)) }
    var showExportDialog by remember { mutableStateOf(false) }

    Button(
        onClick = { onOpenPage(0) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Leggi ed Evidenzia")
    }

    Spacer(modifier = Modifier.height(8.dp))

    OutlinedButton(
        onClick = { openPdfExternally(context, path) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Apri con un'altra App")
    }

    if (highlights.isEmpty()) return

    Spacer(modifier = Modifier.height(8.dp))

    OutlinedButton(
        onClick = { showExportDialog = true },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(Icons.Default.SaveAlt, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Esporta PDF Evidenziato")
    }

    Spacer(modifier = Modifier.height(24.dp))
    Text(
        text = "Evidenziazioni (${highlights.size})",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
    )
    Spacer(modifier = Modifier.height(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        highlights.forEach { highlight ->
            HighlightRow(highlight, onClick = { onOpenPage(highlight.page) })
        }
    }

    if (showExportDialog) {
        PdfExportDialog(
            pdfPath = path,
            title = item.title,
            highlights = highlights,
            onDismiss = { showExportDialog = false }
        )
    }
}

/** Stands in for a private item until the screen lock is passed; asks for it right away. */
@Composable
private fun PrivateGate(onBackClick: () -> Unit) {
    val activity = LocalContext.current as? FragmentActivity
    LaunchedEffect(Unit) { activity?.let { PrivateItems.unlock(it) } }
    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Elemento privato") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(16.dp))
            Text("Questo elemento è privato", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = { activity?.let { PrivateItems.unlock(it) } }) { Text("Sblocca") }
        }
    }
}

/** The highlights of a link's offline copy, under its buttons; tapping one opens the reader on it. */
@Composable
private fun ArticleHighlightList(item: ArchiveItem, onOpen: (String) -> Unit) {
    val highlights = remember(item.highlightsJson) { ArticleHighlight.sorted(ArticleHighlight.fromJson(item.highlightsJson)) }
    if (highlights.isEmpty()) return
    Spacer(modifier = Modifier.height(24.dp))
    Text(
        text = "Evidenziazioni (${highlights.size})",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
    )
    Spacer(modifier = Modifier.height(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        highlights.forEach { highlight ->
            ArticleHighlightRow(highlight, onClick = { onOpen(highlight.id) })
        }
    }
}

/** A highlight in the list of a PDF: a bar of its color, the text and the page. */
@Composable
private fun HighlightRow(highlight: PdfHighlight, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(Color(highlight.highlightColor.argb))
            )
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = highlight.text ?: "Evidenziazione a mano libera",
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = if (highlight.text == null) FontStyle.Italic else FontStyle.Normal,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Pagina ${highlight.page + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Buttons of a link (open in the app, read the offline copy when there is one, open in the
 * browser), with its URL below.
 */
@Composable
private fun LinkActions(
    url: String?,
    onOpenInApp: () -> Unit,
    onOpenOffline: (() -> Unit)?,
    onOpenedExternally: () -> Unit,
    /** Found not working by the weekly check (LinkChecker). */
    broken: Boolean = false,
    /** How far the offline copy was read, e.g. "40%"; null: not started or finished. */
    offlineProgress: String? = null,
    /** Reads the offline copy aloud; null without one, or while it is being read. */
    onListen: (() -> Unit)? = null
) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current
    if (broken) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LinkOff, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Questo link non funziona più",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    if (onOpenOffline != null) "La pagina non risponde: leggi la copia offline salvata, o cerca una copia su Internet Archive."
                    else "La pagina non risponde. Internet Archive potrebbe averne conservato una copia.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                TextButton(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, LinkChecker.waybackUrl(url).toUri()))
                    } catch (_: Exception) {
                        Toast.makeText(context, "Impossibile aprire il browser", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Cerca su Internet Archive") }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
    Button(
        onClick = onOpenInApp,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = null
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(if (VideoUrlUtil.isVideoLink(url)) "Guarda Video In-App" else "Apri In-App")
    }

    if (onOpenOffline != null) {
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = onOpenOffline,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.OfflinePin, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (offlineProgress != null) "Riprendi Copia Offline ($offlineProgress)" else "Leggi Copia Offline")
        }
    }

    if (onListen != null) {
        Spacer(modifier = Modifier.height(8.dp))
        ListenButton(onListen)
    }

    Spacer(modifier = Modifier.height(8.dp))

    OutlinedButton(
        onClick = {
            try {
                val intent = Intent(Intent.ACTION_VIEW, url.toUri())
                context.startActivity(intent)
                onOpenedExternally()
            } catch (_: Exception) {
                Toast.makeText(context, "Impossibile aprire il link", Toast.LENGTH_SHORT).show()
            }
        },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Apri nel Browser Esterno")
    }

    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = url,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * The text of a recording (AudioTranscriber), or the button that makes it. Stored as the item's
 * extracted content, so the search finds it.
 */
@Composable
private fun TranscriptCard(item: ArchiveItem, content: ItemContent?) {
    val context = LocalContext.current
    val status by AudioTranscriber.status.collectAsState()
    val running = item.id in status.running
    val error = status.errors[item.id]
    val transcript = content?.takeIf { it.sourceKey == item.contentUrl }?.text
    if (transcript == null && !AudioTranscriber.isSupported) return

    // Speech recognizers check the microphone permission even when they read a file
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            AudioTranscriber.start(context, item)
        } else {
            Toast.makeText(context, "Senza il permesso del microfono non si può trascrivere", Toast.LENGTH_LONG).show()
        }
    }
    fun transcribe() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            AudioTranscriber.start(context, item)
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(12.dp))
                Text("Trascrizione", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (transcript != null && !running && AudioTranscriber.isSupported) {
                    TextButton(onClick = ::transcribe) { Text("Rifai") }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            when {
                running -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        "Trascrizione in corso… Può durare quanto la registrazione, anche se esci da qui.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                transcript != null -> SelectionContainer {
                    Text(transcript, style = MaterialTheme.typography.bodyMedium)
                }
                else -> {
                    Text(
                        "Trasforma la registrazione in testo con il riconoscimento vocale del dispositivo. Il testo si potrà cercare.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = ::transcribe, shape = RoundedCornerShape(12.dp)) { Text("Trascrivi") }
                }
            }
            if (error != null && !running) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** "Ascolta": reads the article or the note aloud (ReadAloud). */
@Composable
private fun ListenButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(Icons.Default.Headphones, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Ascolta")
    }
}

@Composable
private fun AudioPlayerCard(item: ArchiveItem, audioPlayerManager: AudioPlayerManager) {
    val currentPlayingPath by audioPlayerManager.currentPath.collectAsState()
    val isPlaying by audioPlayerManager.isPlaying.collectAsState()
    val currentPos by audioPlayerManager.currentPositionMs.collectAsState()
    val totalDuration by audioPlayerManager.totalDurationMs.collectAsState()

    val isThisAudioPlaying = isPlaying && currentPlayingPath == item.contentUrl
    val durationMs = item.audioDurationMs ?: totalDuration

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        item.contentUrl?.let { audioPlayerManager.playAudio(it) }
                    },
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = if (isThisAudioPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play/Pause Audio",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    val progress = if (isThisAudioPlaying && durationMs > 0) {
                        currentPos.toFloat() / durationMs.toFloat()
                    } else 0f

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatTime(if (isThisAudioPlaying) currentPos else 0L),
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = formatTime(durationMs),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChecklistContent(details: ArchiveItemWithDetails, onToggle: (String, Boolean) -> Unit) {
    val item = details.item
    val checklistItems = remember(item.checklistJson) { Converters().toChecklistItems(item.checklistJson) }
    val checkedCount = checklistItems.count { it.isChecked }
    val totalCount = checklistItems.size
    val ratio = if (totalCount > 0) checkedCount.toFloat() / totalCount.toFloat() else 0f

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$checkedCount di $totalCount completati",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "${(ratio * 100).toInt()}%",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))

        checklistItems.forEach { checkItem ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onToggle(checkItem.id, !checkItem.isChecked)
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = checkItem.isChecked,
                    onCheckedChange = { isChecked ->
                        onToggle(checkItem.id, isChecked)
                    }
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = checkItem.text,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        textDecoration = if (checkItem.isChecked) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    color = if (checkItem.isChecked) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/** Rounded sheet filling its pane, with scrollable content (note text, checklist). */
@Composable
private fun ContentSheet(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(24.dp)
        ) {
            content()
        }
    }
}

/** Large audio player for the side-by-side layout: play button, progress and times. */
@Composable
private fun AudioPanel(item: ArchiveItem, audioPlayerManager: AudioPlayerManager, modifier: Modifier = Modifier) {
    val currentPlayingPath by audioPlayerManager.currentPath.collectAsState()
    val isPlaying by audioPlayerManager.isPlaying.collectAsState()
    val currentPos by audioPlayerManager.currentPositionMs.collectAsState()
    val totalDuration by audioPlayerManager.totalDurationMs.collectAsState()

    val isThisAudioPlaying = isPlaying && currentPlayingPath == item.contentUrl
    val durationMs = item.audioDurationMs ?: totalDuration
    val progress = if (isThisAudioPlaying && durationMs > 0) currentPos.toFloat() / durationMs.toFloat() else 0f

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            IconButton(
                onClick = { item.contentUrl?.let { audioPlayerManager.playAudio(it) } },
                modifier = Modifier
                    .size(112.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            ) {
                Icon(
                    imageVector = if (isThisAudioPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause Audio",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(64.dp)
                )
            }
            Spacer(modifier = Modifier.height(32.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatTime(if (isThisAudioPlaying) currentPos else 0L),
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = formatTime(durationMs),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

/** Stand-in for a link without a preview image: a large link icon with the site name. */
@Composable
private fun LinkPlaceholder(url: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val host = remember(url) { url?.let { runCatching { it.toUri().host }.getOrNull() }?.removePrefix("www.") }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Default.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(96.dp)
            )
            if (!host.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = host,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Types whose content is a local file: without it there is nothing to show beside the details. */
private val FILE_TYPES = setOf(ItemType.PHOTO, ItemType.VIDEO, ItemType.DRAWING, ItemType.AUDIO, ItemType.PDF)

/** Types whose file can be saved to the system gallery. */
private val GALLERY_TYPES = setOf(ItemType.PHOTO, ItemType.VIDEO, ItemType.DRAWING)

private fun formatTime(ms: Long): String {
    val totalSecs = ms / 1000
    val mins = totalSecs / 60
    val secs = totalSecs % 60
    return "%d:%02d".format(mins, secs)
}
