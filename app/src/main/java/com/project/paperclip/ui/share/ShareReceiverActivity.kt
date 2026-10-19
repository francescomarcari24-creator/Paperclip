package com.project.paperclip.ui.share

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.ui.components.folderMenuItemPadding
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.ui.theme.PaperclipTheme
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.LinkPreviewFetcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ShareReceiverActivity : ComponentActivity() {

    private lateinit var repository: ArchiveRepository
    private lateinit var fileStorageManager: FileStorageManager

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val database = PaperclipDatabase.getDatabase(applicationContext)
        repository = ArchiveRepository(database)
        fileStorageManager = FileStorageManager(applicationContext)

        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) {
            finish()
            return
        }

        val action = intent.action
        val type = intent.type

        if (Intent.ACTION_SEND == action && type != null) {
            if (type.startsWith("text/")) {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                processSharedText(sharedText)
            } else {
                @Suppress("DEPRECATION")
                val imageUri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (imageUri != null) {
                    processSharedMediaUri(imageUri, type)
                } else {
                    finish()
                }
            }
        } else {
            finish()
        }
    }

    private fun processSharedText(sharedText: String) {
        val extractedUrl = LinkPreviewFetcher.extractUrl(sharedText)
        if (extractedUrl != null) {
            showSaveDialog(
                initialType = ItemType.LINK,
                initialUrl = extractedUrl,
                initialTitle = "Caricamento anteprima...",
                initialDesc = sharedText,
                isLoadingPreview = true
            )
        } else {
            showSaveDialog(
                initialType = ItemType.NOTE,
                initialUrl = null,
                initialTitle = if (sharedText.length > 30) sharedText.take(30) + "..." else sharedText,
                initialDesc = sharedText,
                isLoadingPreview = false
            )
        }
    }

    private fun processSharedMediaUri(uri: Uri, mimeType: String) {
        val itemType = when {
            mimeType.startsWith("image/") -> ItemType.PHOTO
            mimeType.startsWith("video/") -> ItemType.VIDEO
            mimeType.startsWith("audio/") || mimeType in AUDIO_APPLICATION_TYPES -> ItemType.AUDIO
            mimeType == "application/pdf" -> ItemType.PDF
            else -> ItemType.NOTE
        }
        // A document's file name is usually a better title than the generic default
        val fileTitle = if (itemType == ItemType.PDF || itemType == ItemType.AUDIO) {
            FileStorageManager(this).getDisplayName(uri)?.substringBeforeLast('.')
        } else null

        showSaveDialog(
            initialType = itemType,
            initialUri = uri,
            initialTitle = fileTitle ?: "Salvato da condivisione",
            initialDesc = null,
            isLoadingPreview = false
        )
    }

    private fun showSaveDialog(
        initialType: ItemType,
        initialUrl: String? = null,
        initialUri: Uri? = null,
        initialTitle: String,
        initialDesc: String?,
        isLoadingPreview: Boolean
    ) {
        setContent {
            val uiPreferences = remember { UiPreferences(applicationContext) }
            val themeMode = uiPreferences.themeModeFlow.collectAsState(initial = null).value ?: return@setContent
            val accentColor = uiPreferences.accentColorFlow.collectAsState(initial = null).value ?: return@setContent
            PaperclipTheme(themeMode = themeMode, accentColor = accentColor) {
                ShareSaveSheet(
                    initialType = initialType,
                    initialUrl = initialUrl,
                    initialUri = initialUri,
                    initialTitle = initialTitle,
                    initialDesc = initialDesc,
                    isLoadingPreview = isLoadingPreview,
                    repository = repository,
                    fileStorageManager = fileStorageManager,
                    onDismiss = { finish() },
                    onSaved = {
                        Toast.makeText(this, "Salvato in Paperclip!", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShareSaveSheet(
    initialType: ItemType,
    initialUrl: String?,
    initialUri: Uri?,
    initialTitle: String,
    initialDesc: String?,
    isLoadingPreview: Boolean,
    repository: ArchiveRepository,
    fileStorageManager: FileStorageManager,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var title by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDesc ?: "") }
    var contentUrl by remember { mutableStateOf(initialUrl) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }
    var audioDurationMs by remember { mutableStateOf<Long?>(null) }
    var isLoading by remember { mutableStateOf(isLoadingPreview) }
    var isSaving by remember { mutableStateOf(false) }

    var folders by remember { mutableStateOf<List<Folder>>(emptyList()) }
    var selectedFolder by remember { mutableStateOf<Folder?>(null) }
    val folderTree = remember(folders) { FolderTree(folders) }
    var folderExpanded by remember { mutableStateOf(false) }

    var tags by remember { mutableStateOf<List<Tag>>(emptyList()) }
    val selectedTagIds = remember { mutableStateListOf<Long>() }

    // The same page already in the archive: shown as a warning, saving stays possible
    var duplicateLink by remember { mutableStateOf<ArchiveItem?>(null) }

    LaunchedEffect(Unit) {
        folders = repository.getAllFoldersFlow().first()
        tags = repository.getAllTagsFlow().first()

        // Fetch link preview metadata if link
        if (initialType == ItemType.LINK && initialUrl != null) {
            val metadata = LinkPreviewFetcher.fetchMetadata(initialUrl)
            title = metadata.title
            description = metadata.description ?: description
            contentUrl = metadata.url
            previewImageUrl = metadata.imageUrl
            duplicateLink = repository.findLinkDuplicate(metadata.url)
            isLoading = false
        } else if (initialUri != null) {
            isLoading = true
            val savedPath = fileStorageManager.saveUriToPrivateStorage(initialUri)
            contentUrl = savedPath
            // Shown on the card and the detail screen, like for in-app recordings
            if (initialType == ItemType.AUDIO && savedPath != null) {
                audioDurationMs = fileStorageManager.audioDurationMs(savedPath)
            }
            isLoading = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Salva su Paperclip",
                    style = MaterialTheme.typography.titleLarge
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Chiudi")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                duplicateLink?.let { existing ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Già nell'archivio" + (if (existing.isArchived) " storico" else "") +
                                (if (existing.isPrivate) " tra gli elementi privati" else ": \"${existing.title}\""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Titolo") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descrizione / Note") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Folder Selection
                Text(
                    text = "Cartella",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.height(4.dp))
                ExposedDropdownMenuBox(
                    expanded = folderExpanded,
                    onExpandedChange = { folderExpanded = !folderExpanded }
                ) {
                    OutlinedTextField(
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
                                selectedFolder = null
                                folderExpanded = false
                            }
                        )
                        folderTree.entries.forEach { (folder, depth) ->
                            DropdownMenuItem(
                                text = { Text(folder.name) },
                                onClick = {
                                    selectedFolder = folder
                                    folderExpanded = false
                                },
                                contentPadding = folderMenuItemPadding(depth)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Tags Selection
                if (tags.isNotEmpty()) {
                    Text(
                        text = "Etichette",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        tags.forEach { tag ->
                            val isSelected = selectedTagIds.contains(tag.id)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    if (isSelected) selectedTagIds.remove(tag.id)
                                    else selectedTagIds.add(tag.id)
                                },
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

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Annulla")
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = {
                            if (isSaving) return@Button
                            isSaving = true
                            scope.launch {
                                val item = ArchiveItem(
                                    title = title.ifBlank { "Senza Titolo" },
                                    description = description.ifBlank { null },
                                    itemType = initialType,
                                    contentUrl = contentUrl,
                                    previewImageUrl = previewImageUrl,
                                    audioDurationMs = audioDurationMs,
                                    folderId = selectedFolder?.id
                                )
                                repository.saveItemWithTags(item, selectedTagIds.toList())
                                onSaved()
                            }
                        },
                        enabled = !isSaving
                    ) {
                        Text(if (isSaving) "Salvataggio..." else "Salva")
                    }
                }
            }
        }
    }
}

/** OGG and FLAC as some file managers share them, instead of audio/... */
private val AUDIO_APPLICATION_TYPES = setOf("application/ogg", "application/x-flac", "application/flac")
