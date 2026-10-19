package com.project.paperclip.ui.settings

import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.project.paperclip.export.ArchiveExporter
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "Esporta in altri formati": Markdown, browser bookmarks, highlights for Readwise (`ArchiveExporter`). */
@Composable
fun ExportCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = remember { ArchiveExporter(context) }
    var showChoice by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun run(what: String, block: suspend (Uri) -> ArchiveExporter.Result, uri: Uri?) {
        if (uri == null) return
        exporting = true
        scope.launch {
            message = try {
                val result = block(uri)
                val skipped = when (result.privateSkipped) {
                    0 -> ""
                    1 -> "\n1 elemento privato è stato escluso: mostra gli elementi privati per includerlo."
                    else -> "\n${result.privateSkipped} elementi privati sono stati esclusi: mostra gli elementi privati per includerli."
                }
                "Esportazione completata" to "$what: ${result.exported}.$skipped"
            } catch (e: Exception) {
                Log.w("ExportCard", "Export failed", e)
                "Esportazione non riuscita" to "Il file non si può scrivere: riprova scegliendo un'altra posizione."
            }
            exporting = false
        }
    }

    val markdownLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        run("Elementi esportati", exporter::exportMarkdown, it)
    }
    val bookmarksLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) {
        run("Link esportati", exporter::exportBookmarks, it)
    }
    val highlightsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        run("Evidenziazioni esportate", exporter::exportHighlightsCsv, it)
    }

    SettingsLinkCard(
        icon = Icons.Default.IosShare,
        title = "Esporta in altri formati",
        text = "Note e archivio in Markdown, link come segnalibri del browser, evidenziazioni per Readwise.",
        onClick = { if (!exporting) showChoice = true }
    )

    if (showChoice) {
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
        AlertDialog(
            onDismissRequest = { showChoice = false },
            title = { Text("Esporta in altri formati") },
            text = {
                Column {
                    ExportOption(
                        icon = Icons.Default.Description,
                        title = "Archivio in Markdown (.zip)",
                        text = "Un file .md per elemento, nelle cartelle dell'archivio, con foto e file allegati. Si apre con Obsidian e molte app di note."
                    ) {
                        showChoice = false
                        markdownLauncher.launch("paperclip_markdown_$stamp.zip")
                    }
                    ExportOption(
                        icon = Icons.Default.Bookmarks,
                        title = "Link come segnalibri (.html)",
                        text = "Importabile in Chrome, Firefox, Safari, Raindrop e altri, con cartelle ed etichette."
                    ) {
                        showChoice = false
                        bookmarksLauncher.launch("paperclip_segnalibri_$stamp.html")
                    }
                    ExportOption(
                        icon = Icons.Default.BorderColor,
                        title = "Evidenziazioni (.csv)",
                        text = "Passaggi evidenziati negli articoli e nei PDF, con le note, nel formato di importazione di Readwise."
                    ) {
                        showChoice = false
                        highlightsLauncher.launch("paperclip_evidenziazioni_$stamp.csv")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showChoice = false }) { Text("Annulla") } }
        )
    }

    if (exporting) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Esportazione") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(16.dp))
                    Text("Esportazione in corso…")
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

@Composable
private fun ExportOption(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
