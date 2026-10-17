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
import com.project.paperclip.data.model.Tag
import com.project.paperclip.ui.components.TWO_PANE_MIN_WIDTH
import com.project.paperclip.ui.viewmodel.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderTagManagerScreen(
    viewModel: MainViewModel,
    onBackClick: () -> Unit
) {
    val folders by viewModel.folders.collectAsState()
    val tags by viewModel.tags.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Cartelle, 1 = Etichette
    var showCreateDialog by remember { mutableStateOf(false) }
    var newItemName by remember { mutableStateOf("") }

    var editingFolder by remember { mutableStateOf<Folder?>(null) }
    var editingTag by remember { mutableStateOf<Tag?>(null) }
    var editingName by remember { mutableStateOf("") }

    val openCreateDialog = { tab: Int ->
        selectedTab = tab
        newItemName = ""
        showCreateDialog = true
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
                NamedItemList(
                    items = folders,
                    key = { it.id },
                    name = { it.name },
                    icon = Icons.Default.Folder,
                    iconTint = MaterialTheme.colorScheme.primary,
                    emptyText = "Nessuna cartella. Tocca '+' per crearne una.",
                    onEdit = {
                        editingFolder = it
                        editingName = it.name
                    },
                    onDelete = { viewModel.deleteFolder(it) },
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

            // Create New Dialog
            if (showCreateDialog) {
                AlertDialog(
                    onDismissRequest = { showCreateDialog = false },
                    title = { Text(if (selectedTab == 0) "Nuova Cartella" else "Nuova Etichetta") },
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
                                    if (selectedTab == 0) {
                                        viewModel.saveFolder(Folder(name = newItemName.trim()))
                                    } else {
                                        viewModel.saveTag(Tag(name = newItemName.trim()))
                                    }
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

            // Edit Folder Dialog
            if (editingFolder != null) {
                AlertDialog(
                    onDismissRequest = { editingFolder = null },
                    title = { Text("Modifica Cartella") },
                    text = {
                        OutlinedTextField(
                            value = editingName,
                            onValueChange = { editingName = it },
                            label = { Text("Nome cartella") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                if (editingName.isNotBlank()) {
                                    viewModel.saveFolder(editingFolder!!.copy(name = editingName.trim()))
                                    editingFolder = null
                                }
                            }
                        ) {
                            Text("Salva")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { editingFolder = null }) {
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
                        .padding(12.dp),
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
