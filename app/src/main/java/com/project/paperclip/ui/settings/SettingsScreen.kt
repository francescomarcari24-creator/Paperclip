package com.project.paperclip.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.ui.graphics.vector.ImageVector
import com.project.paperclip.resurface.ResurfaceSettings
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.local.AccentColor
import com.project.paperclip.data.local.ThemeMode
import com.project.paperclip.data.model.ArchiveItem
import androidx.compose.material.icons.outlined.Delete
import com.project.paperclip.security.SecurityManager
import com.project.paperclip.security.SecurityPreferences
import kotlinx.coroutines.launch
import com.project.paperclip.ui.components.readableWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    accentColor: AccentColor,
    onAccentColorChange: (AccentColor) -> Unit,
    securityManager: SecurityManager,
    securityPreferences: SecurityPreferences,
    onBackClick: () -> Unit,
    onExportBackupClick: () -> Unit,
    onImportBackupClick: () -> Unit,
    onOpenP2PSyncClick: () -> Unit,
    onOpenTrashClick: () -> Unit,
    onOpenHighlightsClick: () -> Unit,
    onOpenRulesClick: () -> Unit,
    onOpenRssClick: () -> Unit,
    resurfaceSettings: ResurfaceSettings,
    onResurfaceSettingsChange: (ResurfaceSettings) -> Unit
) {
    val scope = rememberCoroutineScope()
    val isLockEnabled by securityPreferences.isLockEnabledFlow.collectAsState(initial = false)
    val isBiometricEnabled by securityPreferences.isBiometricEnabledFlow.collectAsState(initial = true)
    val lockTimeoutSeconds by securityPreferences.lockTimeoutSecondsFlow.collectAsState(initial = 0L)
    var timeoutDropdownExpanded by remember { mutableStateOf(false) }

    var showPinDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinConfirmInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Impostazioni") },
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
                .verticalScroll(rememberScrollState())
                .readableWidth()
                .padding(16.dp)
        ) {
            Text(
                text = "Aspetto",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Tema dell'app", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Scegli un tema chiaro, scuro o quello del sistema",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    ThemeModeSelector(selected = themeMode, onSelect = onThemeModeChange)

                    Spacer(modifier = Modifier.height(20.dp))
                    Text("Colore dell'app", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Usa i colori di sistema o scegli un colore base",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    AccentColorSelector(selected = accentColor, onSelect = onAccentColorChange)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Sicurezza & Protezione",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Blocco Archivio con PIN", style = MaterialTheme.typography.titleSmall)
                            Text("Richiedi il PIN all'apertura dell'app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = isLockEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    pinInput = ""
                                    pinConfirmInput = ""
                                    pinError = null
                                    showPinDialog = true
                                } else {
                                    scope.launch { securityPreferences.clearSecurity() }
                                }
                            }
                        )
                    }

                    if (isLockEnabled) {
                        Spacer(modifier = Modifier.height(16.dp))

                        // Lock Delay Timeout Selection Dropdown
                        Text("Ritardo di Blocco Automatico", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        ExposedDropdownMenuBox(
                            expanded = timeoutDropdownExpanded,
                            onExpandedChange = { timeoutDropdownExpanded = !timeoutDropdownExpanded }
                        ) {
                            OutlinedTextField(
                                value = LOCK_TIMEOUT_OPTIONS.firstOrNull { it.first == lockTimeoutSeconds }?.second
                                    ?: LOCK_TIMEOUT_OPTIONS.first().second,
                                onValueChange = {},
                                readOnly = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = timeoutDropdownExpanded) },
                                modifier = Modifier
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth(),
                                leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null) }
                            )
                            ExposedDropdownMenu(
                                expanded = timeoutDropdownExpanded,
                                onDismissRequest = { timeoutDropdownExpanded = false },
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                LOCK_TIMEOUT_OPTIONS.forEach { (seconds, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        onClick = {
                                            scope.launch { securityPreferences.setLockTimeoutSeconds(seconds) }
                                            timeoutDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        if (securityManager.canUseBiometrics()) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Sblocco Impronta / Volto", style = MaterialTheme.typography.titleSmall)
                                    Text("Usa la biometria per uno sblocco rapido", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(
                                    checked = isBiometricEnabled,
                                    onCheckedChange = { enabled ->
                                        scope.launch { securityPreferences.setBiometricEnabled(enabled) }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Backup e Ripristino Dati",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Esporta l'archivio completo (dati + immagini/audio) per trasferirlo su un altro dispositivo o conservare un file di sicurezza.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = onExportBackupClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Esporta File di Backup (.paperclip)")
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = onImportBackupClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Importa Backup da File")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            AutoBackupCard()

            Spacer(modifier = Modifier.height(12.dp))

            ImportCard()

            Spacer(modifier = Modifier.height(12.dp))

            SettingsLinkCard(
                icon = Icons.Default.RssFeed,
                title = "Feed RSS",
                text = "Segui siti e newsletter: i nuovi articoli arrivano da soli tra i Da leggere.",
                onClick = onOpenRssClick
            )

            Spacer(modifier = Modifier.height(12.dp))

            SettingsLinkCard(
                icon = Icons.Default.Rule,
                title = "Regole automatiche",
                text = "Sposta in una cartella o etichetta i nuovi elementi che corrispondono, per esempio i link di un sito.",
                onClick = onOpenRulesClick
            )

            Spacer(modifier = Modifier.height(12.dp))

            ResurfaceSettingsCard(resurfaceSettings, onResurfaceSettingsChange)

            Spacer(modifier = Modifier.height(12.dp))

            LinkCheckCard()

            Spacer(modifier = Modifier.height(12.dp))

            SettingsLinkCard(
                icon = Icons.Default.BorderColor,
                title = "Evidenziazioni",
                text = "Tutti i passaggi evidenziati negli articoli salvati e nei PDF, con le note.",
                onClick = onOpenHighlightsClick
            )

            Spacer(modifier = Modifier.height(12.dp))

            Card(
                onClick = onOpenTrashClick,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Cestino", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            "Gli elementi eliminati restano qui per ${ArchiveItem.TRASH_DAYS} giorni, poi vengono cancellati per sempre.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Sincronizzazione Wi-Fi P2P",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(8.dp))

            Card(
                onClick = onOpenP2PSyncClick,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sincronizza su Rete Wi-Fi", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                        Spacer(modifier = Modifier.height(2.dp))
                        Text("Sincronizza direttamente con un altro dispositivo Paperclip sulla stessa rete locale.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (showPinDialog) {
            AlertDialog(
                onDismissRequest = { showPinDialog = false },
                title = { Text("Imposta PIN (4 Cifre)") },
                text = {
                    Column {
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { if (it.length <= 4) pinInput = it },
                            label = { Text("PIN") },
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pinConfirmInput,
                            onValueChange = { if (it.length <= 4) pinConfirmInput = it },
                            label = { Text("Conferma PIN") },
                            singleLine = true
                        )
                        if (!pinError.isNullOrEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(pinError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (pinInput.length == 4 && pinInput == pinConfirmInput) {
                                scope.launch {
                                    securityPreferences.setPin(pinInput)
                                    showPinDialog = false
                                }
                            } else {
                                pinError = "I PIN non coincidono o non sono di 4 cifre"
                            }
                        }
                    ) {
                        Text("Conferma")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showPinDialog = false }) {
                        Text("Annulla")
                    }
                }
            )
        }
    }
}

private val LOCK_TIMEOUT_OPTIONS = listOf(
    0L to "Immediato (0 secondi)",
    60L to "Dopo 1 minuto",
    300L to "Dopo 5 minuti"
)

/** A settings entry that opens another screen. */
@Composable
internal fun SettingsLinkCard(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
