package com.project.paperclip.ui.rules

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.rules.AutoRule
import com.project.paperclip.rules.AutoRules
import com.project.paperclip.rules.RuleAction
import com.project.paperclip.rules.RuleCondition
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.ui.components.folderMenuItemPadding
import com.project.paperclip.ui.components.itemTypeLabel
import com.project.paperclip.ui.components.readableWidth
import kotlinx.coroutines.launch

/** "Regole automatiche": on/off, the list of rules, a new rule, and running them on everything. */
@Composable
fun RulesScreen(folders: List<Folder>, tags: List<Tag>, onBackClick: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val enabled by remember { AutoRules.enabledFlow(context) }.collectAsState(initial = false)
    val rules by remember { AutoRules.rulesFlow(context) }.collectAsState(initial = emptyList())
    var showNewRule by remember { mutableStateOf(false) }
    val folderTree = remember(folders) { FolderTree(folders) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Regole automatiche") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .readableWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .toggleable(enabled, role = Role.Switch) { scope.launch { AutoRules.setEnabled(context, it) } }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Applica le regole ai nuovi elementi", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Da qualunque parte arrivino: app, condivisione, orologio, importazione. Una cartella viene impostata solo sugli elementi che non ne hanno già una.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(checked = enabled, onCheckedChange = null)
                    }
                }
            }
            if (rules.isEmpty()) {
                item {
                    Text(
                        "Nessuna regola. Per esempio: \"Il link contiene youtube.com → Sposta nella cartella Video\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(rules, key = { it.id }) { rule ->
                RuleRow(
                    rule = rule,
                    targetName = when (rule.action) {
                        RuleAction.MOVE_TO_FOLDER -> rule.targetId?.let { folderTree.pathLabel(it) }?.takeIf { it.isNotEmpty() }
                        RuleAction.ADD_TAG -> tags.firstOrNull { it.id == rule.targetId }?.name
                        null -> null
                    },
                    onDelete = { scope.launch { AutoRules.saveRules(context, rules.filterNot { it.id == rule.id }) } }
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { showNewRule = true }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Nuova regola")
                    }
                    if (rules.isNotEmpty()) {
                        TextButton(onClick = {
                            scope.launch {
                                val changed = AutoRules.applyToAll(context)
                                Toast.makeText(
                                    context,
                                    when (changed) {
                                        0 -> "Nessun elemento da cambiare"
                                        1 -> "1 elemento aggiornato"
                                        else -> "$changed elementi aggiornati"
                                    },
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }) { Text("Applica a tutto l'archivio") }
                    }
                }
            }
        }
    }

    if (showNewRule) {
        NewRuleDialog(
            folderTree = folderTree,
            tags = tags,
            onSave = { rule ->
                scope.launch { AutoRules.saveRules(context, rules + rule) }
                showNewRule = false
            },
            onDismiss = { showNewRule = false }
        )
    }
}

@Composable
private fun RuleRow(rule: AutoRule, targetName: String?, onDelete: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                val value = if (rule.condition == RuleCondition.TYPE_IS) {
                    ItemType.entries.firstOrNull { it.name == rule.value }?.let(::itemTypeLabel) ?: rule.value
                } else "\"${rule.value}\""
                Text(
                    "${rule.condition?.label} $value",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (rule.action == RuleAction.ADD_TAG) Icons.AutoMirrored.Filled.Label else Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "${rule.action?.label} ${targetName ?: "(eliminata)"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (targetName == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Elimina regola", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewRuleDialog(folderTree: FolderTree, tags: List<Tag>, onSave: (AutoRule) -> Unit, onDismiss: () -> Unit) {
    var condition by remember { mutableStateOf(RuleCondition.LINK_CONTAINS) }
    var text by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ItemType.LINK) }
    var action by remember { mutableStateOf(RuleAction.MOVE_TO_FOLDER) }
    var targetId by remember { mutableStateOf<Long?>(null) }

    val targets: List<Triple<Long, String, Int>> = when (action) {
        RuleAction.MOVE_TO_FOLDER -> folderTree.entries.map { (folder, depth) -> Triple(folder.id, folder.name, depth) }
        RuleAction.ADD_TAG -> tags.map { Triple(it.id, it.name, 0) }
    }
    val valid = targetId != null && targets.any { it.first == targetId } &&
        (condition == RuleCondition.TYPE_IS || text.isNotBlank())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuova regola") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Quando", style = MaterialTheme.typography.labelLarge)
                Picker(
                    label = condition.label,
                    options = RuleCondition.entries.map { it to it.label },
                    onSelect = { condition = it }
                )
                if (condition == RuleCondition.TYPE_IS) {
                    Picker(
                        label = itemTypeLabel(type),
                        options = ItemType.entries.map { it to itemTypeLabel(it) },
                        onSelect = { type = it }
                    )
                } else {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text(if (condition == RuleCondition.LINK_CONTAINS) "es. youtube.com" else "es. ricetta") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text("Allora", style = MaterialTheme.typography.labelLarge)
                Picker(
                    label = action.label,
                    options = RuleAction.entries.map { it to it.label },
                    onSelect = {
                        action = it
                        targetId = null
                    }
                )
                if (targets.isEmpty()) {
                    Text(
                        if (action == RuleAction.MOVE_TO_FOLDER) "Crea prima una cartella in Cartelle & Etichette" else "Crea prima un'etichetta in Cartelle & Etichette",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Picker(
                        label = targets.firstOrNull { it.first == targetId }?.second
                            ?: if (action == RuleAction.MOVE_TO_FOLDER) "Scegli la cartella" else "Scegli l'etichetta",
                        options = targets.map { it.first to it.second },
                        depthOf = { id -> targets.firstOrNull { it.first == id }?.third ?: 0 },
                        onSelect = { targetId = it }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(
                        AutoRule(
                            condition = condition,
                            value = if (condition == RuleCondition.TYPE_IS) type.name else text.trim(),
                            action = action,
                            targetId = targetId
                        )
                    )
                }
            ) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Picker(label: String, options: List<Pair<T, String>>, onSelect: (T) -> Unit, depthOf: (T) -> Int = { 0 }) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = label,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                    contentPadding = folderMenuItemPadding(depthOf(value))
                )
            }
        }
    }
}
