package com.project.paperclip.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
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
import androidx.compose.ui.unit.dp
import com.project.paperclip.desktop.AppServices
import com.project.paperclip.desktop.backup.AutoBackup
import com.project.paperclip.desktop.backup.BackupPassword
import com.project.paperclip.desktop.WindowBehavior
import com.project.paperclip.desktop.WindowsStartup
import com.project.paperclip.desktop.security.PrivateItems
import com.project.paperclip.desktop.security.WindowsHello
import kotlinx.coroutines.launch
import java.io.File

/**
 * "Impostazioni": the phone's settings that make sense on the PC, one card per topic. Sections
 * are added by the features that need them ([extraSections]).
 */
@Composable
fun SettingsPane(
    services: AppServices,
    actions: FileActions,
    archive: ArchiveState,
    onClose: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    extraSections: @Composable ColumnScope.() -> Unit = {},
) {
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Impostazioni", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Chiudi") }
        }
        HorizontalDivider()
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            extraSections()
            WindowsSection(services, onMessage)
            ResurfaceSettingsCard()
            RulesCard(services, archive, onMessage)
            RssCard(services, onMessage)
            ImportAndLinksCard(services, onMessage)
            BackupSection(services, actions, onMessage)
            ExportSection(actions)
            UpdatesSection(onMessage)
            ChangelogSection()
            AboutSection()
        }
    }
}

/** A titled card of settings. */
@Composable
fun SettingsCard(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            subtitle?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** A setting with a switch on the right. */
@Composable
fun SwitchRow(label: String, detail: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun WindowsSection(services: AppServices, onMessage: (String) -> Unit) {
    var closeToTray by remember { mutableStateOf(WindowBehavior.closeToTray) }
    var startup by remember { mutableStateOf(WindowsStartup.isEnabled()) }
    var reminders by remember { mutableStateOf(services.reminders.enabled) }
    val unlocked by PrivateItems.unlocked.collectAsState()
    val scope = rememberCoroutineScope()
    val installed = WindowsStartup.executable != null

    SettingsCard("Windows") {
        SwitchRow(
            "Chiudendo, resta nell'area di notifica",
            "Paperclip continua a sincronizzarsi, a fare i backup e a ricordarti i promemoria. Per chiuderlo davvero: Esci, dal menu File o dall'icona.",
            checked = closeToTray,
            onChange = { closeToTray = it; WindowBehavior.closeToTray = it }
        )
        SwitchRow(
            "Avvia con Windows",
            if (installed) "All'accesso parte nell'area di notifica, senza finestra" else "Disponibile nell'app installata",
            checked = startup,
            onChange = { enabled ->
                if (WindowsStartup.setEnabled(enabled)) startup = enabled else onMessage("Impostazione non riuscita")
            }
        )
        SwitchRow(
            "Promemoria come notifiche",
            "I promemoria degli elementi, impostati qui o sul telefono, arrivano anche come notifiche di Windows",
            checked = reminders,
            onChange = { reminders = it; services.reminders.enabled = it }
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Elementi privati", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (unlocked) "Visibili fino a quando chiudi o riduci la finestra" else "Nascosti: si sbloccano con Windows Hello",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (unlocked) TextButton(onClick = { PrivateItems.lock() }) { Text("Nascondi") }
            else TextButton(onClick = {
                scope.launch {
                    if (PrivateItems.unlock() != WindowsHello.Result.VERIFIED) onMessage("Elementi privati non sbloccati")
                }
            }) { Text("Sblocca") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupSection(services: AppServices, actions: FileActions, onMessage: (String) -> Unit) {
    val auto by services.autoBackup.state.collectAsState()
    var passwordSet by remember { mutableStateOf(BackupPassword.isSet()) }
    var askPassword by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    SettingsCard("Backup", "Un file con tutto l'archivio, nello stesso formato del telefono: si ripristina su entrambi.") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { actions.createBackup() }) { Text("Crea un backup…") }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Password dei backup", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (passwordSet) "Impostata: i backup sono cifrati e si aprono solo con la password (come quelli del telefono che la usano)"
                    else "Non impostata: i backup non sono cifrati",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { askPassword = true }) { Text(if (passwordSet) "Cambia" else "Imposta") }
            if (passwordSet) TextButton(onClick = { BackupPassword.set(null); passwordSet = false; onMessage("Password dei backup rimossa") }) { Text("Rimuovi") }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        SwitchRow(
            "Backup automatico",
            "Mentre Paperclip è aperto (anche solo nell'area di notifica). Restano gli ultimi ${AutoBackup.KEEP_FILES}.",
            checked = auto.enabled,
            onChange = { enabled ->
                if (enabled && auto.folder == null) {
                    FilePickers.folder("Cartella dei backup automatici")?.let { services.autoBackup.setFolder(it) } ?: return@SwitchRow
                }
                services.autoBackup.setEnabled(enabled)
            }
        )
        if (auto.enabled) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Cartella: ${auto.folder ?: "nessuna"}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { FilePickers.folder("Cartella dei backup automatici", auto.folder?.let(::File))?.let { services.autoBackup.setFolder(it) } }) {
                    Text("Cambia")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Ogni", style = MaterialTheme.typography.bodyMedium)
                listOf(1 to "giorno", 7 to "settimana").forEach { (days, label) ->
                    FilterChip(selected = auto.intervalDays == days, onClick = { services.autoBackup.setIntervalDays(days) }, label = { Text(label) })
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    auto.running -> "Backup in corso…"
                    auto.lastError != null -> "Ultimo tentativo non riuscito: ${auto.lastError}"
                    auto.lastSuccess != null -> "Ultimo backup: ${formatDate(auto.lastSuccess!!)}"
                    else -> "Nessun backup automatico ancora"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (auto.lastError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(enabled = !auto.running, onClick = { scope.launch { services.autoBackup.runNow() } }) { Text("Esegui ora") }
        }
    }

    if (askPassword) {
        BackupPasswordDialog(
            onConfirm = { password ->
                BackupPassword.set(password)
                password.fill(' ')
                passwordSet = true
                askPassword = false
                onMessage("Password dei backup impostata")
            },
            onDismiss = { askPassword = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportSection(actions: FileActions) {
    SettingsCard(
        "Esporta in altri formati",
        "Per aprire l'archivio con altre app. Elementi nel cestino e privati esclusi."
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { actions.exportMarkdown() }) { Text("Markdown (Obsidian)…") }
            OutlinedButton(onClick = { actions.exportBookmarks() }) { Text("Segnalibri del browser…") }
            OutlinedButton(onClick = { actions.exportHighlights() }) { Text("Evidenziazioni (Readwise CSV)…") }
        }
    }
}

/** A new backup password, typed twice. */
@Composable
private fun BackupPasswordDialog(onConfirm: (CharArray) -> Unit, onDismiss: () -> Unit) {
    val first = rememberTextFieldState()
    val second = rememberTextFieldState()
    val tooShort = first.text.length < MIN_PASSWORD
    val different = first.text.toString() != second.text.toString()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Password dei backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Senza la password i backup non si aprono, né sul PC né sul telefono: conservala. È la stessa da usare sul telefono per aprire questi backup.")
                OutlinedSecureTextField(state = first, label = { Text("Password") })
                OutlinedSecureTextField(
                    state = second,
                    label = { Text("Ripeti la password") },
                    isError = second.text.isNotEmpty() && different,
                    supportingText = { if (second.text.isNotEmpty() && different) Text("Le password non coincidono") }
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !tooShort && !different, onClick = { onConfirm(first.text.toString().toCharArray()) }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

private const val MIN_PASSWORD = 6
