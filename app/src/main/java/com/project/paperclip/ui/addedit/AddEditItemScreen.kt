package com.project.paperclip.ui.addedit

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import com.project.paperclip.security.PrivateItems
import com.project.paperclip.ui.scan.rememberDocumentScanner
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.project.paperclip.ui.components.AppTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.ui.components.folderMenuItemPadding
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.ui.audio.AudioRecordingScreen
import com.project.paperclip.ui.camera.InAppCameraScreen
import com.project.paperclip.ui.camera.InAppVideoScreen
import com.project.paperclip.ui.components.MicFilled
import com.project.paperclip.ui.drawing.DrawingScreen
import com.project.paperclip.ui.pdf.PdfViewerScreen
import com.project.paperclip.util.PdfPageDecoder
import androidx.compose.ui.graphics.Color
import com.project.paperclip.ui.scan.TextScannerScreen
import com.project.paperclip.ui.viewmodel.AddEditViewModel
import com.project.paperclip.util.FileStorageManager
import java.io.File
import com.project.paperclip.ui.components.readableWidth
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.project.paperclip.util.RichText
import com.project.paperclip.reminder.ReminderScheduler
import com.project.paperclip.ui.detail.ReminderDialog
import com.project.paperclip.ui.detail.rememberReminderPermissionCheck

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditItemScreen(
    viewModel: AddEditViewModel,
    folders: List<Folder>,
    tags: List<Tag>,
    itemId: Long = 0,
    initialType: ItemType? = null,
    openTool: Boolean = false,
    /** Opens the in-app camera (photo) or recorder (audio) right away: the home screen widget. */
    openCapture: Boolean = false,
    onBackClick: () -> Unit,
    onSaved: () -> Unit,
    /** Leaves the form for the item list without saving, skipping the type selection. */
    onExitToFeed: () -> Unit
) {
    val context = LocalContext.current
    val fileStorageManager = remember { FileStorageManager(context) }

    val title by viewModel.title.collectAsState()
    val description by viewModel.description.collectAsState()
    val itemType by viewModel.itemType.collectAsState()
    val contentUrl by viewModel.contentUrl.collectAsState()
    val previewImageUrl by viewModel.previewImageUrl.collectAsState()
    val selectedFolderId by viewModel.selectedFolderId.collectAsState()
    val selectedTagIds by viewModel.selectedTagIds.collectAsState()
    val checklistItems by viewModel.checklistItems.collectAsState()
    val folderTree = remember(folders) { FolderTree(folders) }
    val isLoading by viewModel.isLoading.collectAsState()
    val isSaving by viewModel.isSaving.collectAsState()
    val duplicateLink by viewModel.duplicateLink.collectAsState()
    val isPrivate by viewModel.isPrivate.collectAsState()
    val reminderMinutes by viewModel.reminderMinutes.collectAsState()
    val reminderDays by viewModel.reminderDays.collectAsState()

    // The reminder is set with the item: it is saved and scheduled when the item is
    var showReminderDialog by remember { mutableStateOf(false) }
    val checkReminderPermissions = rememberReminderPermissionCheck()
    if (showReminderDialog) {
        ReminderDialog(
            initialMinutes = reminderMinutes,
            initialDays = reminderDays,
            onConfirm = { minutes, days ->
                showReminderDialog = false
                viewModel.setReminder(minutes, days)
                checkReminderPermissions()
            },
            onRemove = if (reminderMinutes != null) {
                {
                    showReminderDialog = false
                    viewModel.setReminder(null, 0)
                }
            } else null,
            onDismiss = { showReminderDialog = false }
        )
    }

    var showAddChecklistDialog by remember { mutableStateOf(false) }
    var editingChecklistItem by remember { mutableStateOf<ChecklistItem?>(null) }
    var folderExpanded by remember { mutableStateOf(false) }

    var showAudioRecordingScreen by remember { mutableStateOf(false) }
    var showInAppCameraScreen by remember { mutableStateOf(false) }
    var showInAppVideoScreen by remember { mutableStateOf(false) }
    var showTextScannerScreen by remember { mutableStateOf(false) }
    var showPdfViewer by remember { mutableStateOf(false) }
    // Saveable: the strokes live in the ViewModel, so a rotation shouldn't close the editor
    var showDrawingScreen by rememberSaveable { mutableStateOf(false) }
    var showPhotoDrawing by rememberSaveable { mutableStateOf(false) }
    var autoDrawHandled by rememberSaveable { mutableStateOf(false) }
    // The dedicated "scan text" entry opens the scanner once, not on every return to this screen
    var autoToolHandled by rememberSaveable { mutableStateOf(false) }

    // Reset the form only once the screen has left the composition, i.e. after the exit
    // animation: resetting earlier switches the type back to NOTE while it is still sliding out.
    // Rotation also disposes the screen, but the form must survive it.
    val activity = LocalActivity.current
    DisposableEffect(Unit) {
        onDispose {
            if (activity?.isChangingConfigurations != true) viewModel.resetState()
        }
    }

    LaunchedEffect(initialType) {
        if (itemId == 0L && initialType != null) {
            viewModel.itemType.value = initialType
        }
    }

    // A new drawing opens straight on the canvas
    LaunchedEffect(initialType) {
        if (itemId == 0L && initialType == ItemType.DRAWING && !autoDrawHandled) {
            autoDrawHandled = true
            showDrawingScreen = true
        }
    }

    if (showPhotoDrawing && !contentUrl.isNullOrEmpty()) {
        DrawingScreen(
            state = viewModel.drawingState,
            fileStorageManager = fileStorageManager,
            existingDrawingPath = null,
            photoPath = contentUrl,
            onDrawingSaved = { path ->
                viewModel.onPhotoDrawn(path)
                showPhotoDrawing = false
            },
            onCancelClick = {
                viewModel.drawingState.reset()
                showPhotoDrawing = false
            }
        )
        return
    }

    if (showDrawingScreen) {
        DrawingScreen(
            state = viewModel.drawingState,
            fileStorageManager = fileStorageManager,
            existingDrawingPath = contentUrl,
            onDrawingSaved = { path ->
                viewModel.onDrawingSaved(path)
                showDrawingScreen = false
            },
            onCancelClick = {
                viewModel.drawingState.reset()
                // A new item without a drawing yet has nothing left to edit: back to the list.
                // Otherwise (editing, or a drawing already attached) back to the form
                if (itemId == 0L && contentUrl.isNullOrEmpty()) onExitToFeed() else showDrawingScreen = false
            }
        )
        return
    }

    val pdfPath = contentUrl
    if (showPdfViewer && !pdfPath.isNullOrEmpty()) {
        PdfViewerScreen(
            pdfPath = pdfPath,
            title = title.ifBlank { null },
            onBackClick = { showPdfViewer = false }
        )
        return
    }

    if (showTextScannerScreen) {
        TextScannerScreen(
            onTextScanned = { text ->
                viewModel.appendScannedText(text)
                Toast.makeText(context, "Testo inserito nella nota", Toast.LENGTH_SHORT).show()
                showTextScannerScreen = false
            },
            onCancelClick = { showTextScannerScreen = false }
        )
        return
    }

    if (showInAppVideoScreen) {
        InAppVideoScreen(
            fileStorageManager = fileStorageManager,
            onVideoCaptured = { videoPath ->
                viewModel.onMediaCaptured(videoPath, ItemType.VIDEO)
                Toast.makeText(context, "Video registrato e allegato!", Toast.LENGTH_SHORT).show()
                showInAppVideoScreen = false
            },
            onCancelClick = { showInAppVideoScreen = false }
        )
        return
    }

    if (showInAppCameraScreen) {
        InAppCameraScreen(
            fileStorageManager = fileStorageManager,
            onPhotoCaptured = { photoPath ->
                viewModel.onMediaCaptured(photoPath, ItemType.PHOTO)
                Toast.makeText(context, "Foto scattata e allegata!", Toast.LENGTH_SHORT).show()
                showInAppCameraScreen = false
            },
            onCancelClick = { showInAppCameraScreen = false }
        )
        return
    }

    if (showAudioRecordingScreen) {
        AudioRecordingScreen(
            audioRecorderManager = viewModel.audioRecorderManager,
            onSaveClick = {
                val message = if (viewModel.finishAudioRecording()) "Audio salvato!" else "Registrazione annullata o troppo breve"
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                showAudioRecordingScreen = false
            },
            onCancelClick = {
                viewModel.audioRecorderManager.cancelRecording()
                showAudioRecordingScreen = false
            }
        )
        return
    }

    val openInAppVideo = rememberPermissionGatedAction(
        permissions = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
        deniedMessage = "Permessi fotocamera e microfono necessari per il video"
    ) { showInAppVideoScreen = true }

    val openInAppCamera = rememberPermissionGatedAction(
        permissions = arrayOf(Manifest.permission.CAMERA),
        deniedMessage = "Permesso fotocamera necessario per scattare foto"
    ) { showInAppCameraScreen = true }

    val openAudioRecording = rememberPermissionGatedAction(
        permissions = arrayOf(Manifest.permission.RECORD_AUDIO),
        deniedMessage = "Permesso microfono necessario per registrare l'audio"
    ) { showAudioRecordingScreen = true }

    val openTextScanner = rememberPermissionGatedAction(
        permissions = arrayOf(Manifest.permission.CAMERA),
        deniedMessage = "Permesso fotocamera necessario per scansionare il testo"
    ) { showTextScannerScreen = true }

    val openDocumentScanner = rememberDocumentScanner { uri -> viewModel.onDocumentScanned(uri) }

    // Audio files: the formats Android plays (MP3, AAC/M4A, WAV, OGG/Opus, FLAC, AMR, 3GP, MIDI…).
    // Some providers label OGG and FLAC as application/*, so those types are listed too
    val audioScope = rememberCoroutineScope()
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            audioScope.launch {
                if (!viewModel.onAudioFileSelected(uri)) {
                    Toast.makeText(context, "Formato audio non supportato o file danneggiato", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    val openAudioFilePicker = { audioPickerLauncher.launch(AUDIO_MIME_TYPES) }

    LaunchedEffect(openTool, openCapture) {
        if (itemId != 0L || autoToolHandled) return@LaunchedEffect
        if (openCapture) {
            autoToolHandled = true
            when (initialType) {
                ItemType.PHOTO -> openInAppCamera()
                ItemType.AUDIO -> openAudioRecording()
                else -> {}
            }
        } else if (openTool) {
            autoToolHandled = true
            when (initialType) {
                ItemType.AUDIO -> openAudioFilePicker()
                ItemType.PDF -> openDocumentScanner()
                else -> openTextScanner()
            }
        }
    }

    // Photo & Video Pickers
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onMediaSelected(uri, ItemType.PHOTO)
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onMediaSelected(uri, ItemType.VIDEO)
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onMediaSelected(uri, ItemType.PDF)
        }
    }

    val typeTitle = when (itemType) {
        ItemType.NOTE -> "Nota di Testo"
        ItemType.LINK -> "Link Web"
        ItemType.PHOTO -> "Immagine"
        ItemType.VIDEO -> "Video"
        ItemType.AUDIO -> "Audio"
        ItemType.CHECKLIST -> "Checklist"
        ItemType.DRAWING -> "Disegno"
        ItemType.PDF -> "Documento PDF"
    }
    val newPrefix = when (itemType) {
        ItemType.LINK, ItemType.VIDEO, ItemType.DRAWING, ItemType.PDF -> "Nuovo"
        else -> "Nuova"
    }

    // Kept as a TextFieldValue here so the formatting buttons can wrap the selection; the
    // ViewModel holds the plain text, which the link preview and the scanner also set
    var descriptionValue by remember { mutableStateOf(TextFieldValue(description)) }
    // Collected directly, not through the composed `description`: that one lags a frame behind,
    // and two quick keystrokes would look like an outside change and be undone
    LaunchedEffect(viewModel) {
        viewModel.description.collect { text ->
            if (descriptionValue.text != text) {
                descriptionValue = TextFieldValue(text, TextRange(text.length))
            }
        }
    }
    fun onDescriptionChange(value: TextFieldValue) {
        descriptionValue = value
        viewModel.description.value = value.text
    }
    var descriptionFocused by remember { mutableStateOf(false) }

    Scaffold(
        // The formatting buttons sit on the keyboard while the notes are being written: below
        // the field they would end up behind it as soon as the note grows
        bottomBar = {
            if (descriptionFocused) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                ) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(modifier = Modifier.readableWidth()) {
                            RichTextToolbar(value = descriptionValue, onValueChange = ::onDescriptionChange)
                        }
                    }
                }
            }
        },
        topBar = {
            AppTopBar(
                title = { Text(if (itemId == 0L) "$newPrefix $typeTitle" else "Modifica $typeTitle") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            viewModel.saveItem(onSaved)
                        },
                        enabled = !isSaving && !isLoading,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(if (isSaving) "Salvataggio..." else "Salva")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                // The keyboard (or the toolbar of a hardware keyboard) shrinks the scroll area
                // instead of panning the whole window, which made the screen bounce while typing
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .readableWidth()
                .padding(16.dp)
        ) {
            // Specific Type Content Inputs
            when (itemType) {
                ItemType.LINK -> {
                    OutlinedTextField(
                        value = contentUrl ?: "",
                        onValueChange = { viewModel.onUrlInputChanged(it) },
                        label = { Text("URL Web (es. https://...)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) }
                    )
                }

                ItemType.PHOTO -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MediaSourceCard(
                                icon = Icons.Default.PhotoCamera,
                                title = "Scatta Foto",
                                subtitle = "Usa fotocamera in-app",
                                isPrimary = true,
                                onClick = openInAppCamera
                            )
                            MediaSourceCard(
                                icon = Icons.Default.Image,
                                title = "Dalla Galleria",
                                subtitle = "Scegli da file",
                                isPrimary = false,
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            )
                        }

                        val photoPath = contentUrl
                        if (!photoPath.isNullOrEmpty()) {
                            Spacer(modifier = Modifier.height(16.dp))
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(File(photoPath))
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "Anteprima Immagine",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "✓ Immagine allegata all'archivio",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { showPhotoDrawing = true }) {
                                    Icon(Icons.Default.Brush, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Disegna sulla foto")
                                }
                            }
                        }
                    }
                }

                ItemType.VIDEO -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MediaSourceCard(
                                icon = Icons.Default.Videocam,
                                title = "Registra Video",
                                subtitle = "Breve video (max 30s)",
                                isPrimary = true,
                                onClick = openInAppVideo
                            )
                            MediaSourceCard(
                                icon = Icons.Default.Image,
                                title = "Dalla Galleria",
                                subtitle = "Scegli da file",
                                isPrimary = false,
                                onClick = {
                                    videoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                }
                            )
                        }

                        if (!contentUrl.isNullOrEmpty()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "✓ Video salvato nell'archivio privato",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                ItemType.PDF -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            MediaSourceCard(
                                icon = Icons.Default.PictureAsPdf,
                                title = if (pdfPath.isNullOrEmpty()) "Scegli PDF" else "Sostituisci PDF",
                                subtitle = "Dai file del dispositivo",
                                isPrimary = true,
                                onClick = { pdfPickerLauncher.launch(arrayOf(PDF_MIME_TYPE)) }
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            MediaSourceCard(
                                icon = Icons.Default.DocumentScanner,
                                title = "Scansiona",
                                subtitle = "Pagine di carta in un PDF",
                                isPrimary = false,
                                onClick = openDocumentScanner
                            )
                        }

                        if (!pdfPath.isNullOrEmpty()) {
                            Spacer(modifier = Modifier.height(16.dp))
                            // First page as a preview: tap to read the whole document
                            AsyncImage(
                                model = remember(pdfPath) {
                                    ImageRequest.Builder(context)
                                        .data(File(pdfPath))
                                        .decoderFactory(PdfPageDecoder.Factory())
                                        .crossfade(true)
                                        .build()
                                },
                                contentDescription = "Anteprima PDF",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White)
                                    .clickable { showPdfViewer = true },
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "✓ PDF allegato all'archivio",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { showPdfViewer = true }) {
                                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Leggi")
                                }
                            }
                        }
                    }
                }

                ItemType.AUDIO -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (!contentUrl.isNullOrEmpty()) "Audio Pronto" else "Registra o Importa Audio",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Spacer(modifier = Modifier.height(12.dp))

                            if (!contentUrl.isNullOrEmpty()) {
                                val currentPlayingPath by viewModel.audioPlayerManager.currentPath.collectAsState()
                                val isPlaying by viewModel.audioPlayerManager.isPlaying.collectAsState()
                                val isThisPlaying = isPlaying && currentPlayingPath == contentUrl

                                Button(
                                    onClick = {
                                        contentUrl?.let { path ->
                                            viewModel.audioPlayerManager.playAudio(path)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = if (isThisPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = null
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(if (isThisPlaying) "Metti in Pausa" else "Ascolta Audio")
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                OutlinedButton(
                                    onClick = { openAudioRecording() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(MicFilled, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Registra di Nuovo")
                                }
                                OutlinedButton(
                                    onClick = openAudioFilePicker,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.AudioFile, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Scegli un Altro File")
                                }
                            } else {
                                Button(
                                    onClick = { openAudioRecording() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(MicFilled, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Apri Registratore Vocale")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = openAudioFilePicker,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.AudioFile, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Scegli File Audio")
                                }
                                Text(
                                    text = "MP3, M4A/AAC, WAV, OGG, Opus, FLAC, AMR, 3GP, MIDI",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    }
                }

                ItemType.DRAWING -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val drawingPath = contentUrl
                        if (!drawingPath.isNullOrEmpty()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(File(drawingPath))
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "Anteprima Disegno",
                                modifier = Modifier
                                    .widthIn(max = 480.dp)
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(16.dp)),
                                contentScale = ContentScale.Fit
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        Button(
                            onClick = { showDrawingScreen = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Brush, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (drawingPath.isNullOrEmpty()) "Apri Lavagna" else "Modifica Disegno")
                        }
                    }
                }

                ItemType.CHECKLIST -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Entries are written in a large dialog, where a long text can be read in full
                        OutlinedButton(
                            onClick = { showAddChecklistDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Aggiungi nuova voce")
                        }

                        if (checklistItems.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(12.dp))

                            val completedCount = checklistItems.count { it.isChecked }
                            val totalCount = checklistItems.size
                            val progress = if (totalCount > 0) completedCount.toFloat() / totalCount else 0f

                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "$completedCount di $totalCount elementi completati",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "${(progress * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )

                                    Spacer(modifier = Modifier.height(12.dp))

                                    checklistItems.forEach { checkItem ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Checkbox(
                                                checked = checkItem.isChecked,
                                                onCheckedChange = { isChecked ->
                                                    viewModel.toggleChecklistItem(checkItem.id, isChecked)
                                                }
                                            )
                                            Text(
                                                text = checkItem.text,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    textDecoration = if (checkItem.isChecked) TextDecoration.LineThrough else TextDecoration.None
                                                ),
                                                color = if (checkItem.isChecked) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable {
                                                        viewModel.toggleChecklistItem(checkItem.id, !checkItem.isChecked)
                                                    }
                                                    .padding(start = 4.dp, end = 8.dp)
                                            )
                                            Row {
                                                IconButton(
                                                    onClick = {
                                                        editingChecklistItem = checkItem
                                                    },
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Edit,
                                                        contentDescription = "Modifica voce",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { viewModel.removeChecklistItem(checkItem.id) },
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = "Rimuovi voce",
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                ItemType.NOTE -> {
                    // Title & note text fields below; the scanner appends recognized text to the note
                    Row(modifier = Modifier.fillMaxWidth()) {
                        MediaSourceCard(
                            icon = Icons.Default.DocumentScanner,
                            title = "Scansiona Testo",
                            subtitle = "Riconosci il testo da una foto o dalla galleria",
                            isPrimary = true,
                            onClick = openTextScanner
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Title & Description Text Fields. Focusing either one scrolls both into view,
            // so the notes stay visible while typing the title (e.g. below a drawing)
            val textFieldsBringIntoView = remember { BringIntoViewRequester() }
            var textFieldFocused by remember { mutableStateOf(false) }
            val bringTextFieldsIntoView = Modifier.onFocusChanged { textFieldFocused = it.isFocused }
            // Also re-run when the keyboard (or its toolbar) appears: on focus the visible
            // area is still the full screen, so the notes would end up behind the keyboard
            val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
            LaunchedEffect(textFieldFocused, imeBottom) {
                if (textFieldFocused) textFieldsBringIntoView.bringIntoView()
            }
            Column(modifier = Modifier.bringIntoViewRequester(textFieldsBringIntoView)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { viewModel.title.value = it },
                    label = { Text("Titolo") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(bringTextFieldsIntoView),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = descriptionValue,
                    onValueChange = ::onDescriptionChange,
                    label = { Text("Note / Descrizione") },
                    // Shown already formatted, without the markers it is stored with
                    visualTransformation = RichText.editorTransformation,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(bringTextFieldsIntoView)
                        .onFocusChanged { descriptionFocused = it.isFocused },
                    minLines = 4
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            PrivateSwitch(
                checked = isPrivate,
                onCheckedChange = { viewModel.isPrivate.value = it }
            )

            Spacer(modifier = Modifier.height(8.dp))

            ReminderRow(
                minutes = reminderMinutes,
                days = reminderDays,
                onClick = { showReminderDialog = true }
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Folder Selection Dropdown
            Text(
                text = "Cartella",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.height(4.dp))
            ExposedDropdownMenuBox(
                expanded = folderExpanded,
                onExpandedChange = { folderExpanded = !folderExpanded }
            ) {
                val selectedFolder = folders.find { it.id == selectedFolderId }
                OutlinedTextField(
                    // The whole path: two subfolders can share a name
                    value = selectedFolder?.let { folderTree.pathLabel(it.id) } ?: "Nessuna cartella",
                    onValueChange = {},
                    readOnly = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = folderExpanded) },
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                    leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null) }
                )
                ExposedDropdownMenu(
                    expanded = folderExpanded,
                    onDismissRequest = { folderExpanded = false },
                    shape = RoundedCornerShape(16.dp)
                ) {
                    DropdownMenuItem(
                        text = { Text("Nessuna cartella") },
                        onClick = {
                            viewModel.selectedFolderId.value = null
                            folderExpanded = false
                        }
                    )
                    folderTree.entries.forEach { (folder, depth) ->
                        DropdownMenuItem(
                            text = { Text(folder.name) },
                            onClick = {
                                viewModel.selectedFolderId.value = folder.id
                                folderExpanded = false
                            },
                            contentPadding = folderMenuItemPadding(depth)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Tags Multi-Selection Section
            var showNewTagDialog by remember { mutableStateOf(false) }
            var newTagNameInput by remember { mutableStateOf("") }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Etichette",
                    style = MaterialTheme.typography.labelLarge
                )
                TextButton(onClick = { showNewTagDialog = true }) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = "Nuova etichetta",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Nuova etichetta", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (tags.isEmpty()) {
                Text(
                    text = "Nessuna etichetta. Tocca '+ Nuova etichetta' per crearne una.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tags.forEach { tag ->
                        val isSelected = selectedTagIds.contains(tag.id)
                        FilterChip(
                            selected = isSelected,
                            onClick = { viewModel.toggleTagSelection(tag.id) },
                            label = { Text(tag.name) },
                            leadingIcon = if (isSelected) {
                                { Icon(Icons.Default.Check, contentDescription = null) }
                            } else {
                                { Icon(Icons.AutoMirrored.Filled.Label, contentDescription = null) }
                            }
                        )
                    }
                }
            }

            // Quick Create Tag Dialog
            if (showNewTagDialog) {
                AlertDialog(
                    onDismissRequest = { showNewTagDialog = false },
                    title = { Text("Nuova Etichetta") },
                    text = {
                        OutlinedTextField(
                            value = newTagNameInput,
                            onValueChange = { newTagNameInput = it },
                            label = { Text("Nome etichetta (es. Lavoro, Idee)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                if (newTagNameInput.isNotBlank()) {
                                    viewModel.createAndSelectTag(newTagNameInput)
                                    newTagNameInput = ""
                                    showNewTagDialog = false
                                }
                            }
                        ) {
                            Text("Aggiungi")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showNewTagDialog = false }) {
                            Text("Annulla")
                        }
                    }
                )
            }

            // Edit Checklist Item Dialog
            editingChecklistItem?.let { item ->
                ChecklistTextDialog(
                    title = "Modifica voce",
                    initialText = item.text,
                    confirmLabel = "Salva",
                    onConfirm = { text ->
                        viewModel.updateChecklistItemText(item.id, text)
                        editingChecklistItem = null
                    },
                    onDismiss = { editingChecklistItem = null }
                )
            }

            if (showAddChecklistDialog) {
                ChecklistTextDialog(
                    title = "Nuova voce",
                    initialText = "",
                    confirmLabel = "Aggiungi",
                    onConfirm = { text ->
                        viewModel.addChecklistItem(text)
                        showAddChecklistDialog = false
                    },
                    onConfirmAndContinue = { text -> viewModel.addChecklistItem(text) },
                    onDismiss = { showAddChecklistDialog = false }
                )
            }

            duplicateLink?.let { existing ->
                AlertDialog(
                    onDismissRequest = { viewModel.duplicateLink.value = null },
                    title = { Text("Link già salvato") },
                    text = {
                        Text(
                            "Questo link è già nell'archivio" +
                                (if (existing.isArchived) " storico" else "") +
                                (if (existing.isPrivate) " tra gli elementi privati" else ": \"${existing.title}\"") + ". Vuoi salvarlo comunque?"
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { viewModel.saveItem(onSaved, allowDuplicate = true) }) {
                            Text("Salva comunque")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.duplicateLink.value = null }) { Text("Annulla") }
                    }
                )
            }
        }
    }
}

@Composable
private fun RowScope.MediaSourceCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isPrimary: Boolean,
    onClick: () -> Unit
) {
    val containerColor = if (isPrimary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
    val contentColor = if (isPrimary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Card(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(imageVector = icon, contentDescription = title, modifier = Modifier.size(36.dp), tint = contentColor)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = contentColor
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.8f)
            )
        }
    }
}

/** Returns an action that runs [onGranted] once all [permissions] are granted, requesting them if needed. */
@Composable
private fun rememberPermissionGatedAction(
    permissions: Array<String>,
    deniedMessage: String,
    onGranted: () -> Unit
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.all { it }) onGranted()
        else Toast.makeText(context, deniedMessage, Toast.LENGTH_SHORT).show()
    }
    return {
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) onGranted() else launcher.launch(missing.toTypedArray())
    }
}

private const val PDF_MIME_TYPE = "application/pdf"

/** Audio formats for the file picker; OGG and FLAC are sometimes labelled as application types by providers. */
private val AUDIO_MIME_TYPES = arrayOf("audio/*", "application/ogg", "application/x-flac", "application/flac")

/**
 * "Promemoria": the reminder set while creating or editing the item, saved with it. The
 * notification shows the item's title and description, unless the archive is locked.
 */
@Composable
private fun ReminderRow(minutes: Int?, days: Int, onClick: () -> Unit) {
    val isSet = minutes != null
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (isSet) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                contentDescription = null,
                tint = if (isSet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Promemoria", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (minutes != null) ReminderScheduler.describe(minutes, days)
                        else "Nessuno: tocca per ricevere una notifica con titolo e descrizione",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** "Privato": the item shows only after the device's screen lock (`PrivateItems`). */
@Composable
private fun PrivateSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val isProtected = remember { PrivateItems.isProtected(context) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (checked) Icons.Default.Lock else Icons.Default.LockOpen,
                contentDescription = null,
                tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Privato", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (isProtected) {
                        "Visibile solo dopo impronta o blocco schermo; non compare su orologio, widget e notifiche"
                    } else {
                        "Imposta un blocco schermo sul dispositivo per proteggerlo davvero"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            // The whole row toggles: the switch only shows the state
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}
