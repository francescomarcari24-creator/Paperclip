package com.project.paperclip.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.desktop.update.Updates
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "Aggiornamenti" in Settings: the installed version, "Verifica aggiornamenti" and the project page. */
@Composable
fun UpdatesSection(onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var available by remember { mutableStateOf<Updates.Release?>(null) }

    SettingsCard(
        "Aggiornamenti",
        "Versione installata: ${Updates.installedVersion}. Le nuove versioni sono pubblicate sulla pagina del progetto su GitHub."
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    checking = true
                    scope.launch {
                        when (val result = Updates.check()) {
                            is Updates.Result.UpdateAvailable -> available = result.release
                            Updates.Result.UpToDate -> onMessage("Hai già l'ultima versione")
                            is Updates.Result.Failed -> onMessage(result.message)
                        }
                        checking = false
                    }
                },
                enabled = !checking
            ) {
                if (checking) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Verifica aggiornamenti")
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { scope.launch { MediaFiles.browse(Updates.PROJECT_URL) } }) { Text("GitHub") }
        }
    }

    available?.let { release -> UpdateDialog(release, onDismiss = { available = null }) }
}

/** The automatic check on the first start of the day: [UpdateDialog] when GitHub has a newer version. */
@Composable
fun DailyUpdatePrompt() {
    var available by remember { mutableStateOf<Updates.Release?>(null) }
    // Paperclip often stays open in the notification area for days: look again every hour, and
    // dailyCheck asks GitHub once a day (the dialog waits in the window until it is shown)
    LaunchedEffect(Unit) {
        while (true) {
            Updates.dailyCheck()?.let { available = it }
            delay(60 * 60 * 1000L)
        }
    }
    available?.let { release -> UpdateDialog(release, onDismiss = { available = null }) }
}

/** "Aggiornamento disponibile": what is new, and "Vai al download" to the release page. */
@Composable
fun UpdateDialog(release: Updates.Release, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val highlights = remember(release) { Updates.highlights(release.notes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aggiornamento disponibile") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "È disponibile la versione ${release.version} (installata: ${Updates.installedVersion}). " +
                        "Scarica il file .msi dalla pagina del progetto e aprilo: sostituisce la versione installata e l'archivio resta com'è."
                )
                if (highlights.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text("Novità", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Spacer(Modifier.height(4.dp))
                    Text(highlights, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onDismiss()
                scope.launch { MediaFiles.browse(release.pageUrl) }
            }) { Text("Vai al download") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Più tardi") }
        }
    )
}
