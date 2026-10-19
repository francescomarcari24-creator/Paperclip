package com.project.paperclip.ui.foldertag

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.project.paperclip.ui.components.AppTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.ui.components.FOLDER_INDENT
import com.project.paperclip.ui.components.folderMenuItemPadding
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.ui.text.style.TextOverflow
import com.project.paperclip.data.model.Tag
import com.project.paperclip.ui.components.TWO_PANE_MIN_WIDTH
import com.project.paperclip.ui.viewmodel.MainViewModel
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.platform.LocalContext
import com.project.paperclip.sharing.SharedFolders
import com.project.paperclip.ui.sharing.FolderShareDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderTagManagerScreen(
    viewModel: MainViewModel,
    onBackClick: () -> Unit,
    /** Opens the screen of a folder shared over Wi-Fi with other people. */
    onOpenSharedFolder: (Long) -> Unit
) {
    val folders by viewModel.folders.collectAsState()
    val tags by viewModel.tags.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Cartelle, 1 = Etichette
    var showCreateDialog by remember { mutableStateOf(false) }
    var newItemName by remember { mutableStateOf("") }

    var editingFolder by remember { mutableStateOf<Folder?>(null) }
    var deletingFolder by remember { mutableStateOf<Folder?>(null) }
    // Parent of the folder being created (NO_PARENT: top level); null while no dialog is open
    var creatingFolderParent by remember { mutableStateOf<Long?>(null) }
    var editingTag by remember { mutableStateOf<Tag?>(null) }
    var editingName by remember { mutableStateOf("") }
    val folderTree = remember(folders) { FolderTree(folders) }
    var sharingFolder by remember { mutableStateOf<Folder?>(null) }
    val context = LocalContext.current
    val shares by remember { SharedFolders.get(context) }.shares.collectAsState()
    val sharedFolderIds = remember(shares) { shares.map { it.folderId }.toSet() }

    val openCreateDialog = { tab: Int ->
        selectedTab = tab
        if (tab == 0) {
            creatingFolderParent = NO_PARENT
        } else {
            newItemName = ""
            showCreateDialog = true
        }
    }

    // On tablets folders and tags sit side by side instead of behind tabs
    BoxWithConstraints {
        val twoPane = maxWidth >= TWO_PANE_MIN_WIDTH

        Scaffold(
            topBar = {
                AppTopBar(
                    title = { Text("Gestione Cartelle & Etichette") },
                    navigationIcon = {
                        IconButton(onClick = onBackClick) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                        }
                    }
                )
            },
            floatingActionButton = {
                // Two panes: each has its own add button
                if (!twoPane) {
                    FloatingActionButton(onClick = { openCreateDialog(selectedTab) }) {
                        Icon(Icons.Default.Add, contentDescription = "Crea")
                    }
                }
            }
        ) { innerPadding ->
            val folderList: @Composable (Modifier) -> Unit = { modifier ->
                FolderTreeList(
                    tree = folderTree,
                    onAddSubfolder = { creatingFolderParent = it.id },
                    onShare = { sharingFolder = it },
                    sharedFolderIds = sharedFolderIds,
                    onEdit = { editingFolder = it },
                    onDelete = { deletingFolder = it },
                    modifier = modifier
                )
            }
            val tagList: @Composable (Modifier) -> Unit = { modifier ->
                NamedItemList(
                    items = tags,
                    key = { it.id },
                    name = { "#${it.name}" },
                    icon = Icons.AutoMirrored.Filled.Label,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    emptyText = "Nessuna etichetta. Tocca '+' per crearne una.",
                    onEdit = {
                        editingTag = it
                        editingName = it.name
                    },
                    onDelete = { viewModel.deleteTag(it) },
                    modifier = modifier
                )
            }

            if (twoPane) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        PaneHeader(
                            title = "Cartelle (${folders.size})",
                            icon = Icons.Default.Folder,
                            addLabel = "Nuova cartella",
                            onAdd = { openCreateDialog(0) }
                        )
                        folderList(Modifier.fillMaxSize())
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        PaneHeader(
                            title = "Etichette (${tags.size})",
                            icon = Icons.AutoMirrored.Filled.Label,
                            addLabel = "Nuova etichetta",
                            onAdd = { openCreateDialog(1) }
                        )
                        tagList(Modifier.fillMaxSize())
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    PrimaryTabRow(selectedTabIndex = selectedTab) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("Cartelle (${folders.size})") },
                            icon = { Icon(Icons.Default.Folder, contentDescription = null) }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Etichette (${tags.size})") },
                            icon = { Icon(Icons.AutoMirrored.Filled.Label, contentDescription = null) }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (selectedTab == 0) folderList(Modifier.fillMaxSize()) else tagList(Modifier.fillMaxSize())
                }
            }

            creatingFolderParent?.let { parent ->
                FolderDialog(
                    title = "Nuova Cartella",
                    confirmLabel = "Crea",
                    initialName = "",
                    initialParentId = parent.takeIf { it != NO_PARENT },
                    tree = folderTree,
                    excludedIds = emptySet(),
                    onConfirm = { name, parentId ->
                        viewModel.saveFolder(Folder(name = name, parentId = parentId))
                        creatingFolderParent = null
                    },
                    onDismiss = { creatingFolderParent = null }
                )
            }

            editingFolder?.let { folder ->
                FolderDialog(
                    title = "Modifica Cartella",
                    confirmLabel = "Salva",
                    initialName = folder.name,
                    initialParentId = folder.parentId,
                    tree = folderTree,
                    // A folder can't go inside itself or one of its own subfolders
                    excludedIds = folderTree.withDescendants(folder.id),
                    onConfirm = { name, parentId ->
                        viewModel.saveFolder(folder.copy(name = name, parentId = parentId))
                        editingFolder = null
                    },
                    onDismiss = { editingFolder = null }
                )
            }

            sharingFolder?.let { folder ->
                FolderShareDialog(
                    folder = folder,
                    onShareOverWifi = { onOpenSharedFolder(folder.id) },
                    onDismiss = { sharingFolder = null }
                )
            }

            deletingFolder?.let { folder ->
                val parentName = folder.parentId?.let { folderTree.pathLabel(it) }?.takeIf { it.isNotEmpty() }
                AlertDialog(
                    onDismissRequest = { deletingFolder = null },
                    title = { Text("Elimina \"${folder.name}\"") },
                    text = {
                        Text(
                            if (parentName != null) "Le sue sottocartelle e i suoi elementi passeranno in \"$parentName\"."
                            else "Le sue sottocartelle diventeranno cartelle principali e i suoi elementi resteranno senza cartella."
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            viewModel.deleteFolder(folder)
                            deletingFolder = null
                        }) { Text("Elimina", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton(onClick = { deletingFolder = null }) { Text("Annulla") } }
                )
            }

            // New tag dialog
            if (showCreateDialog) {
                AlertDialog(
                    onDismissRequest = { showCreateDialog = false },
                    title = { Text("Nuova Etichetta") },
                    text = {
                        OutlinedTextField(
                            value = newItemName,
                            onValueChange = { newItemName = it },
                            label = { Text("Nome") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                if (newItemName.isNotBlank()) {
                                    viewModel.saveTag(Tag(name = newItemName.trim()))
                                    showCreateDialog = false
                                }
                            }
                        ) {
                            Text("Crea")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCreateDialog = false }) {
                            Text("Annulla")
                        }
                    }
                )
            }

            // Edit Tag Dialog
            if (editingTag != null) {
                AlertDialog(
                    onDismissRequest = { editingTag = null },
                    title = { Text("Modifica Etichetta") },
                    text = {
                        OutlinedTextField(
                            value = editingName,
                            onValueChange = { editingName = it },
                            label = { Text("Nome etichetta") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                if (editingName.isNotBlank()) {
                                    viewModel.saveTag(editingTag!!.copy(name = editingName.trim()))
                                    editingTag = null
                                }
                            }
                        ) {
                            Text("Salva")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { editingTag = null }) {
                            Text("Annulla")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PaneHeader(title: String, icon: ImageVector, addLabel: String, onAdd: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onAdd) {
            Icon(Icons.Default.Add, contentDescription = addLabel, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun <T> NamedItemList(
    items: List<T>,
    key: (T) -> Any,
    name: (T) -> String,
    icon: ImageVector,
    iconTint: Color,
    emptyText: String,
    onEdit: (T) -> Unit,
    onDelete: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(emptyText, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(modifier = modifier.padding(horizontal = 16.dp)) {
        items(items, key = key) { item ->
            Card(
                onClick = { onEdit(item) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(icon, contentDescription = null, tint = iconTint)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(name(item), style = MaterialTheme.typography.titleMedium)
                    }
                    Row {
                        IconButton(onClick = { onEdit(item) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Modifica", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = { onDelete(item) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Elimina", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

/** [FolderTagManagerScreen]'s marker for "create a top-level folder" (folder ids start at 1). */
private const val NO_PARENT = -1L

/** The folders as a tree: subfolders indented under their parent, each with its actions. */
@Composable
private fun FolderTreeList(
    tree: FolderTree,
    onAddSubfolder: (Folder) -> Unit,
    onShare: (Folder) -> Unit,
    sharedFolderIds: Set<Long>,
    onEdit: (Folder) -> Unit,
    onDelete: (Folder) -> Unit,
    modifier: Modifier = Modifier
) {
    if (tree.entries.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text("Nessuna cartella. Tocca '+' per crearne una.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(modifier = modifier.padding(horizontal = 16.dp)) {
        items(tree.entries, key = { it.folder.id }) { (folder, depth) ->
            Card(
                onClick = { onEdit(folder) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = FOLDER_INDENT * depth, top = 4.dp, bottom = 4.dp)
                    .animateItem(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when {
                            folder.id in sharedFolderIds -> Icons.Default.FolderShared
                            depth == 0 -> Icons.Default.Folder
                            else -> Icons.Outlined.Folder
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = folder.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onAddSubfolder(folder) }) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "Nuova sottocartella", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { onShare(folder) }) {
                        Icon(Icons.Default.Share, contentDescription = "Condividi", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { onEdit(folder) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Modifica", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { onDelete(folder) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Elimina", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

/** Name of a folder and the folder it sits in, for creating or editing one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialParentId: Long?,
    tree: FolderTree,
    /** Folders that can't be the parent: the one being edited and its subfolders. */
    excludedIds: Set<Long>,
    onConfirm: (name: String, parentId: Long?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var parentId by remember { mutableStateOf(initialParentId?.takeIf { it !in excludedIds }) }
    var parentExpanded by remember { mutableStateOf(false) }
    val choices = tree.entries.filter { it.folder.id !in excludedIds }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome cartella") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                ExposedDropdownMenuBox(
                    expanded = parentExpanded,
                    onExpandedChange = { parentExpanded = !parentExpanded }
                ) {
                    OutlinedTextField(
                        value = parentId?.let { tree.pathLabel(it) } ?: "Nessuna (cartella principale)",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Dentro a") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = parentExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = parentExpanded,
                        onDismissRequest = { parentExpanded = false },
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        DropdownMenuItem(
                            text = { Text("Nessuna (cartella principale)") },
                            onClick = {
                                parentId = null
                                parentExpanded = false
                            }
                        )
                        choices.forEach { (folder, depth) ->
                            DropdownMenuItem(
                                text = { Text(folder.name) },
                                onClick = {
                                    parentId = folder.id
                                    parentExpanded = false
                                },
                                contentPadding = folderMenuItemPadding(depth)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), parentId) },
                enabled = name.isNotBlank()
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}
