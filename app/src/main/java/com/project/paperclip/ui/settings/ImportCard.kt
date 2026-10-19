package com.project.paperclip.ui.settings

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.project.paperclip.importer.ExternalImporter
import kotlinx.coroutines.launch

/** "Importa da altre app": picks an export file and imports it (`ExternalImporter`). */
@Composable
fun ImportCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importer = remember { ExternalImporter(context.applicationContext) }
    var importing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, String>?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            message = try {
                val result = importer.import(uri)
                val skipped = when (result.skipped) {
                    0 -> ""
                    1 -> "\n1 era già nell'archivio ed è stato saltato."
                    else -> "\n${result.skipped} erano già nell'archivio e sono stati saltati."
                }
                "Importato da ${result.source}" to when (result.imported) {
                    1 -> "1 elemento aggiunto.$skipped"
                    else -> "${result.imported} elementi aggiunti.$skipped"
                }
            } catch (_: ExternalImporter.UnsupportedFileException) {
                "File non riconosciuto" to "Scegli un file di segnalibri esportato dal browser (.html), " +
                    "l'esportazione di Pocket (.csv) o l'archivio di Google Keep da Google Takeout (.zip)."
            } catch (e: Exception) {
                Log.w("ImportCard", "Import failed", e)
                "Importazione non riuscita" to "Il file non si può leggere o è danneggiato."
            }
            importing = false
        }
    }

    SettingsLinkCard(
        icon = Icons.Default.MoveToInbox,
        title = "Importa da altre app",
        text = "Segnalibri del browser (.html), Pocket (.csv) e Google Keep (.zip di Google Takeout). " +
            "Ciò che è già nell'archivio viene saltato.",
        onClick = { if (!importing) picker.launch(ExternalImporter.MIME_TYPES) }
    )

    if (importing) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Importazione") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(16.dp))
                    Text("Importazione in corso…")
                }
            },
            confirmButton = {}
        )
    }

    message?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text(title) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }
        )
    }
}
