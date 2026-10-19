package com.project.paperclip.ui.sharing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.Folder
import com.project.paperclip.sharing.HtmlPage
import com.project.paperclip.sharing.ShareActions
import com.project.paperclip.sharing.SharePackage
import com.project.paperclip.sharing.ShareSelection
import kotlinx.coroutines.launch

/** The ways to share a folder: as a Paperclip file, as a web page, or kept in sync over Wi-Fi. */
@Composable
fun FolderShareDialog(folder: Folder, onShareOverWifi: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Condividi \"${folder.name}\"") },
        text = {
            Column {
                ShareOption(
                    icon = Icons.Default.Attachment,
                    title = "Invia a chi usa Paperclip",
                    text = "Un file con la cartella, le sottocartelle e i loro elementi: chi lo apre li aggiunge al suo archivio. Gli elementi privati non sono inclusi."
                ) {
                    // Closed once the file is ready: the dialog's scope ends with it
                    scope.launch {
                        ShareActions.share(context, "application/octet-stream", "Invia con") {
                            SharePackage(context).write(ShareSelection.ofFolder(PaperclipDatabase.getDatabase(context), folder.id), folder.name)
                        }
                        onDismiss()
                    }
                }
                ShareOption(
                    icon = Icons.Default.Language,
                    title = "Crea una pagina web",
                    text = "Una pagina da aprire in qualsiasi browser, anche senza Paperclip. È una copia di sola lettura."
                ) {
                    // Closed once the file is ready: the dialog's scope ends with it
                    scope.launch {
                        ShareActions.share(context, "text/html", "Invia la pagina con") {
                            HtmlPage(context).write(ShareSelection.ofFolder(PaperclipDatabase.getDatabase(context), folder.id), folder.name)
                        }
                        onDismiss()
                    }
                }
                ShareOption(
                    icon = Icons.Default.Wifi,
                    title = "Condividi in Wi-Fi",
                    text = "La cartella resta allineata con il telefono di un'altra persona quando siete sulla stessa rete Wi-Fi."
                ) {
                    onDismiss()
                    onShareOverWifi()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

@Composable
private fun ShareOption(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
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
