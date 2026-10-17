package com.project.paperclip.ui.pdf

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.project.paperclip.data.model.PdfHighlight
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.PdfHighlightExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Exports the PDF with its highlights, then shares it or saves it to Download/Paperclip. */
@Composable
fun PdfExportDialog(
    pdfPath: String,
    title: String,
    highlights: List<PdfHighlight>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fileStorageManager = remember { FileStorageManager(context) }
    var isWorking by remember { mutableStateOf(false) }
    val fileName = remember(title) { exportFileName(title) }

    // Before Android 10 there is no Downloads collection: the user picks where to save
    var pendingExport by remember { mutableStateOf<File?>(null) }
    val createDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PDF_MIME_TYPE)
    ) { uri ->
        val exported = pendingExport
        pendingExport = null
        if (uri == null || exported == null) {
            onDismiss()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        exported.inputStream().use { it.copyTo(out) }
                    } != null
                }.getOrDefault(false)
            }
            Toast.makeText(context, if (saved) "PDF salvato" else "Impossibile salvare il PDF", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }

    /** Writes the annotated copy, then runs [then] with it; on failure tells the user and closes. */
    fun exportThen(then: suspend (File) -> Unit) {
        if (isWorking) return
        isWorking = true
        scope.launch {
            val output = File(PdfHighlightExporter.exportDir(context), fileName)
            val exported = runCatching {
                val source = FileStorageManager.resolveMediaFile(context, pdfPath)
                    ?: error("File PDF non trovato")
                PdfHighlightExporter.export(context, source, highlights, output)
                output
            }.onFailure { it.printStackTrace() }.getOrNull()
            if (exported == null) {
                Toast.makeText(context, "Impossibile esportare il PDF", Toast.LENGTH_LONG).show()
                onDismiss()
            } else {
                then(exported)
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        title = { Text("Esporta PDF evidenziato") },
        text = {
            if (isWorking) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.width(16.dp))
                    Text("Preparazione del PDF...")
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when (highlights.size) {
                            0 -> "Il PDF non ha evidenziazioni: verrà esportato così com'è."
                            1 -> "L'evidenziazione verrà salvata nel PDF come annotazione, modificabile anche in altre app."
                            else -> "Le ${highlights.size} evidenziazioni verranno salvate nel PDF come annotazioni, modificabili anche in altre app."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    ExportOption(
                        icon = Icons.Default.Share,
                        title = "Condividi",
                        subtitle = "Invia con WhatsApp, Gmail, Drive..."
                    ) {
                        exportThen { file ->
                            sharePdf(context, file)
                            onDismiss()
                        }
                    }
                    ExportOption(
                        icon = Icons.Default.Download,
                        title = "Salva sul telefono",
                        subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            "Nella cartella Download/Paperclip"
                        } else {
                            "Scegli dove salvarlo"
                        }
                    ) {
                        exportThen { file ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val saved = fileStorageManager.saveToDownloads(file.absolutePath, fileName, PDF_MIME_TYPE)
                                Toast.makeText(
                                    context,
                                    if (saved) "PDF salvato in Download/Paperclip" else "Impossibile salvare il PDF",
                                    Toast.LENGTH_SHORT
                                ).show()
                                onDismiss()
                            } else {
                                pendingExport = file
                                createDocumentLauncher.launch(fileName)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isWorking) {
                Text("Annulla")
            }
        }
    )
}

@Composable
private fun ExportOption(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

private fun sharePdf(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND)
        .setType(PDF_MIME_TYPE)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Condividi PDF con..."))
}

/** "<title> (evidenziato).pdf", without characters that file systems reject. */
private fun exportFileName(title: String): String {
    val safeTitle = title.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().take(80).ifBlank { "Documento" }
    return "$safeTitle (evidenziato).pdf"
}

private const val PDF_MIME_TYPE = "application/pdf"
