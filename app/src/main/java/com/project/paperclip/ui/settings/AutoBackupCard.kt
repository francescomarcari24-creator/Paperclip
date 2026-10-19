package com.project.paperclip.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.project.paperclip.backup.AutoBackup
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settings of the automatic backup: on/off, folder, frequency, last result. */
@Composable
fun AutoBackupCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val autoBackup = remember { AutoBackup(context) }
    val state by autoBackup.stateFlow.collectAsState(initial = null)
    val isRunning by autoBackup.isRunningFlow.collectAsState(initial = false)
    val current = state ?: return

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                autoBackup.setFolder(uri)
                // Picking the folder from the switch means the user wants backups on
                if (!current.enabled) autoBackup.setEnabled(true)
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Backup automatico", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Salva un backup completo in una cartella, anche ad app chiusa. Vengono tenuti gli ultimi ${AutoBackup.KEEP_FILES}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = current.enabled && current.folderUri != null,
                    onCheckedChange = { enabled ->
                        if (enabled && current.folderUri == null) {
                            folderPicker.launch(null)
                        } else {
                            scope.launch { autoBackup.setEnabled(enabled) }
                        }
                    }
                )
            }

            if (current.enabled && current.folderUri != null) {
                Spacer(modifier = Modifier.height(16.dp))

                Text("Frequenza", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    INTERVALS.forEach { (days, label) ->
                        FilterChip(
                            selected = current.intervalDays == days,
                            onClick = { scope.launch { autoBackup.setIntervalDays(days) } },
                            label = { Text(label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = AutoBackup.folderLabel(current.folderUri),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { folderPicker.launch(null) }) { Text("Cambia") }
                }

                Text(
                    text = when {
                        isRunning -> "Backup in corso…"
                        current.lastError != null -> "Ultimo backup non riuscito: ${current.lastError}"
                        current.lastSuccessAt != null -> "Ultimo backup: " +
                            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.ITALIAN).format(Date(current.lastSuccessAt))
                        else -> "Nessun backup ancora eseguito"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (current.lastError != null && !isRunning) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = {
                        autoBackup.runNow()
                        Toast.makeText(context, "Backup avviato", Toast.LENGTH_SHORT).show()
                    },
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Esegui backup ora")
                }
            }
        }
    }
}

private val INTERVALS = listOf(1 to "Ogni giorno", 7 to "Ogni settimana")
