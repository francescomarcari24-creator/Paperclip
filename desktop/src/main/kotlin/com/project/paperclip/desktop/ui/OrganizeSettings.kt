package com.project.paperclip.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.AppServices
import com.project.paperclip.desktop.importer.ExternalImporter
import com.project.paperclip.desktop.organize.AutoRule
import com.project.paperclip.desktop.organize.RssFeeds
import com.project.paperclip.desktop.organize.RuleAction
import com.project.paperclip.desktop.organize.RuleCondition
import kotlinx.coroutines.launch

/** "Regole automatiche" (phone: `ui/rules/`): the list, a dialog to add one, "Applica a tutto l'archivio". */
@Composable
fun RulesCard(services: AppServices, archive: ArchiveState, onMessage: (String) -> Unit) {
    val state by services.rules.state.collectAsState()
    val tree by archive.folderTree.collectAsState()
    val tags by archive.tags.collectAsState()
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }

    SettingsCard("Regole automatiche", "Ogni nuovo elemento che corrisponde va in una cartella o riceve un tag, da qualunque parte arrivi (PC, telefono, feed, importazioni).") {
        SwitchRow("Attive", checked = state.enabled, onChange = { services.rules.setEnabled(it) })
        state.rules.forEach { rule ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                val target = when (rule.action) {
                    RuleAction.MOVE_TO_FOLDER -> rule.targetId?.let { tree.pathLabel(it) }?.ifEmpty { null } ?: "cartella eliminata"
                    RuleAction.ADD_TAG -> tags.firstOrNull { it.id == rule.targetId }?.let { "#${it.name}" } ?: "tag eliminato"
                    null -> ""
                }
                val value = if (rule.condition == RuleCondition.TYPE_IS) ItemType.entries.firstOrNull { it.name == rule.value }?.label ?: "" else "\"${rule.value}\""
                Text("${rule.condition?.label} $value → ${rule.action?.label?.lowercase()} $target", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { services.rules.save(state.rules.filterNot { it.id == rule.id }) }) { Icon(Icons.Outlined.Close, contentDescription = "Elimina la regola") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { adding = true }) { Text("Aggiungi una regola…") }
            if (state.rules.isNotEmpty()) TextButton(onClick = {
                scope.launch { onMessage("Regole applicate: ${services.rules.applyToAll()} elementi cambiati") }
            }) { Text("Applica a tutto l'archivio") }
        }
    }

    if (adding) {
        var condition by remember { mutableStateOf(RuleCondition.LINK_CONTAINS) }
        var value by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(ItemType.LINK) }
        var action by remember { mutableStateOf(RuleAction.MOVE_TO_FOLDER) }
        var target by remember { mutableStateOf<Long?>(null) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Nuova regola") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Quando", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RuleCondition.entries.forEach { c -> FilterChip(selected = condition == c, onClick = { condition = c }, label = { Text(c.label) }) }
                    }
                    if (condition == RuleCondition.TYPE_IS) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ItemType.entries.forEach { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) }) }
                        }
                    } else {
                        OutlinedTextField(value = value, onValueChange = { value = it }, singleLine = true, placeholder = { Text(if (condition == RuleCondition.LINK_CONTAINS) "es. youtube.com" else "es. ricetta") })
                    }
                    Text("Allora", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RuleAction.entries.forEach { a -> FilterChip(selected = action == a, onClick = { action = a; target = null }, label = { Text(a.label) }) }
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { menu = true }) {
                            Text(
                                when (action) {
                                    RuleAction.MOVE_TO_FOLDER -> target?.let { tree.pathLabel(it) } ?: "Scegli la cartella"
                                    RuleAction.ADD_TAG -> tags.firstOrNull { it.id == target }?.let { "#${it.name}" } ?: "Scegli il tag"
                                }
                            )
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (action == RuleAction.MOVE_TO_FOLDER) tree.entries.forEach { entry ->
                                DropdownMenuItem(text = { Text(entry.folder.name, modifier = Modifier.padding(start = (entry.depth * 16).dp)) }, onClick = { target = entry.folder.id; menu = false })
                            } else tags.forEach { tag ->
                                DropdownMenuItem(text = { Text("#${tag.name}") }, onClick = { target = tag.id; menu = false })
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val ready = target != null && (condition == RuleCondition.TYPE_IS || value.isNotBlank())
                TextButton(enabled = ready, onClick = {
                    val rule = AutoRule(condition = condition, value = if (condition == RuleCondition.TYPE_IS) type.name else value.trim(), action = action, targetId = target)
                    services.rules.save(state.rules + rule)
                    adding = false
                }) { Text("Aggiungi") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Annulla") } }
        )
    }
}

/** "Feed RSS" (phone: `ui/feeds/`): follow sites, new articles arrive as links "Da leggere". */
@Composable
fun RssCard(services: AppServices, onMessage: (String) -> Unit) {
    val state by services.rss.state.collectAsState()
    val running by services.rss.running.collectAsState()
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }

    SettingsCard("Feed RSS", "Gli articoli nuovi dei siti che segui arrivano come link da leggere. Feed RSS e Atom, o l'indirizzo del sito.") {
        SwitchRow("Controlla i feed", checked = state.enabled, onChange = { services.rss.setEnabled(it) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ogni", style = MaterialTheme.typography.bodyMedium)
            RssFeeds.INTERVAL_OPTIONS.forEach { hours ->
                FilterChip(selected = state.intervalHours == hours, onClick = { services.rss.setInterval(hours) }, label = { Text("$hours ore") })
            }
        }
        Spacer(Modifier.height(8.dp))
        state.feeds.forEach { feed ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(feed.title ?: feed.url, style = MaterialTheme.typography.bodyLarge)
                    Text(feed.lastError ?: feed.url, style = MaterialTheme.typography.bodySmall,
                        color = if (feed.lastError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { services.rss.unsubscribe(feed.id) }) { Icon(Icons.Outlined.Close, contentDescription = "Non seguire più") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = address, onValueChange = { address = it }, singleLine = true, placeholder = { Text("Indirizzo del sito o del feed") }, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            TextButton(enabled = address.isNotBlank() && !adding, onClick = {
                adding = true
                scope.launch {
                    val message = when (val result = services.rss.subscribe(address)) {
                        is RssFeeds.AddResult.Added -> "Segui ${result.title}: ${result.imported} articoli aggiunti".also { address = "" }
                        RssFeeds.AddResult.AlreadyFollowed -> "Segui già questo feed"
                        RssFeeds.AddResult.NotAFeed -> "Nessun feed trovato a questo indirizzo"
                        RssFeeds.AddResult.Unreachable -> "Sito non raggiungibile"
                    }
                    adding = false
                    onMessage(message)
                }
            }) { Text(if (adding) "Cerco…" else "Segui") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(state.lastRun?.let { "Ultimo controllo: ${formatDate(it)}" } ?: "Mai controllati", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            TextButton(enabled = !running && state.feeds.isNotEmpty(), onClick = { scope.launch { services.rss.refreshAll(); onMessage("Feed aggiornati") } }) { Text("Aggiorna ora") }
        }
    }
}

/** "Importa da altre app" and "Link non raggiungibili". */
@Composable
fun ImportAndLinksCard(services: AppServices, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val checks by services.linkChecker.state.collectAsState()
    val checking by services.linkChecker.running.collectAsState()
    var importing by remember { mutableStateOf(false) }

    SettingsCard("Importa da altre app", "Segnalibri del browser (file HTML), Pocket (CSV o HTML), Google Keep (zip di Google Takeout). Il formato si riconosce da solo; ciò che c'è già non si duplica.") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(enabled = !importing, onClick = {
                val file = FilePickers.open("Importa da altre app").firstOrNull() ?: return@OutlinedButton
                importing = true
                scope.launch {
                    val message = runCatching { services.importer.import(file) }.fold(
                        onSuccess = { "${it.source}: ${it.imported} importati" + if (it.skipped > 0) ", ${it.skipped} già presenti" else "" },
                        onFailure = { if (it is ExternalImporter.UnsupportedFileException) "Formato non riconosciuto" else "Importazione non riuscita: ${it.message}" }
                    )
                    importing = false
                    onMessage(message)
                }
            }) { Text("Scegli il file…") }
            if (importing) {
                Spacer(Modifier.width(12.dp))
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
    }

    SettingsCard("Link non raggiungibili", "Una volta a settimana si controllano i link salvati: quelli spariti (404, 410 o dominio inesistente) mostrano un avviso, con la copia offline o l'Internet Archive.") {
        val broken = services.linkChecker.broken(checks).size
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (checks.lastRun?.let { "Ultimo controllo: ${formatDate(it)}" } ?: "Mai controllati") + if (broken > 0) " · $broken non raggiungibili" else "",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            if (checking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            TextButton(enabled = !checking, onClick = { scope.launch { services.linkChecker.checkAll(); onMessage("Controllo dei link finito") } }) { Text("Controlla ora") }
        }
    }
}
