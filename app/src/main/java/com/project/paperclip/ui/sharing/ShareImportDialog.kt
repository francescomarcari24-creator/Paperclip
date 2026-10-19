package com.project.paperclip.ui.sharing

import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.sharing.SharePackage
import kotlinx.coroutines.launch

/**
 * A `.paperclip` file opened from another app (chat, mail, files): says what it holds and adds
 * it to the archive once confirmed. [onDone] when it's closed, imported or not.
 */
@Composable
fun ShareImportDialog(uri: Uri, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sharePackage = remember { SharePackage(context) }
    var summary by remember { mutableStateOf<SharePackage.Summary?>(null) }
    var importing by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        summary = try {
            sharePackage.readSummary(uri)
        } catch (e: SharePackage.NotASharePackageException) {
            Toast.makeText(
                context,
                if (e.isBackup) "È un backup: ripristinalo da Impostazioni → Backup e Ripristino Dati"
                else "Questo file non è un elemento condiviso da Paperclip",
                Toast.LENGTH_LONG
            ).show()
            onDone()
            return@LaunchedEffect
        } catch (e: Exception) {
            Log.w("ShareImportDialog", "Unreadable share file", e)
            Toast.makeText(context, "Il file non si può leggere", Toast.LENGTH_LONG).show()
            onDone()
            return@LaunchedEffect
        }
    }

    val current = summary ?: return
    AlertDialog(
        onDismissRequest = { if (!importing) onDone() },
        icon = { Icon(Icons.Default.MoveToInbox, contentDescription = null) },
        title = { Text(current.title.ifBlank { "Elementi condivisi" }) },
        text = {
            if (importing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(16.dp))
                    Text("Importazione in corso…")
                }
            } else {
                Text(describe(current))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !importing,
                onClick = {
                    importing = true
                    scope.launch {
                        val message = try {
                            val result = sharePackage.import(uri)
                            when {
                                result.added + result.updated == 0 -> "Era già tutto nel tuo archivio"
                                result.updated == 0 -> if (result.added == 1) "1 elemento aggiunto" else "${result.added} elementi aggiunti"
                                else -> "${result.added} aggiunti, ${result.updated} aggiornati"
                            }
                        } catch (e: Exception) {
                            Log.w("ShareImportDialog", "Import failed", e)
                            "Importazione non riuscita: il file è danneggiato"
                        }
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        onDone()
                    }
                }
            ) { Text("Aggiungi all'archivio") }
        },
        dismissButton = { TextButton(enabled = !importing, onClick = onDone) { Text("Annulla") } }
    )
}

private fun describe(summary: SharePackage.Summary): String {
    val what = when (summary.itemCount) {
        0 -> "Nessun elemento"
        1 -> "1 elemento"
        else -> "${summary.itemCount} elementi"
    }
    val types = summary.types.mapNotNull { TYPE_NAMES[it] }.sorted().joinToString(", ")
    val from = summary.sender?.let { " da $it" } ?: ""
    val folder = if (summary.folderCount > 0) " La cartella \"${summary.title}\" verrà aggiunta alle tue." else ""
    return "$what condiviso$from" + (if (types.isNotEmpty()) " ($types)." else ".") + folder +
        " Se qualcosa c'è già, resta la versione più recente."
}

private val TYPE_NAMES = mapOf(
    ItemType.LINK to "link",
    ItemType.NOTE to "note",
    ItemType.CHECKLIST to "liste",
    ItemType.PHOTO to "foto",
    ItemType.VIDEO to "video",
    ItemType.AUDIO to "audio",
    ItemType.DRAWING to "disegni",
    ItemType.PDF to "PDF"
)
