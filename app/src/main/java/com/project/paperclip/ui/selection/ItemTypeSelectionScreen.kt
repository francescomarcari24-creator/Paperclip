package com.project.paperclip.ui.selection

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.project.paperclip.ui.components.AppTopBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.ui.components.MicFilled

data class ItemTypeOption(
    val type: ItemType,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    /** Opens the entry's tool right away: the text scanner for a note, the file picker for audio, the document scanner for a PDF. */
    val openTool: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemTypeSelectionScreen(
    onTypeSelected: (type: ItemType, openTool: Boolean) -> Unit,
    onBackClick: () -> Unit
) {
    val options = listOf(
        ItemTypeOption(
            type = ItemType.NOTE,
            title = "Nota di Testo",
            subtitle = "Crea una nota di testo semplice o un'idea veloce",
            icon = Icons.AutoMirrored.Filled.Notes
        ),
        ItemTypeOption(
            type = ItemType.NOTE,
            title = "Scansiona Testo",
            subtitle = "Inquadra un documento e trasformalo in una nota di testo",
            icon = Icons.Default.DocumentScanner,
            openTool = true
        ),
        ItemTypeOption(
            type = ItemType.LINK,
            title = "Link Web",
            subtitle = "Salva un indirizzo web con anteprima automatica",
            icon = Icons.Default.Link
        ),
        ItemTypeOption(
            type = ItemType.PHOTO,
            title = "Immagine",
            subtitle = "Scatta una foto o sceglila dalla galleria",
            icon = Icons.Default.PhotoCamera
        ),
        ItemTypeOption(
            type = ItemType.VIDEO,
            title = "Video",
            subtitle = "Aggiungi un video salvato dalla tua galleria",
            icon = Icons.Default.Videocam
        ),
        ItemTypeOption(
            type = ItemType.AUDIO,
            title = "Registrazione Audio",
            subtitle = "Apri il registratore vocale e incidi una nota",
            icon = MicFilled
        ),
        ItemTypeOption(
            type = ItemType.AUDIO,
            title = "File Audio",
            subtitle = "Importa un audio dai file del dispositivo: MP3, M4A, WAV, OGG, FLAC e altri",
            icon = Icons.Default.AudioFile,
            openTool = true
        ),
        ItemTypeOption(
            type = ItemType.PDF,
            title = "Documento PDF",
            subtitle = "Archivia un PDF dai file del dispositivo e leggilo nell'app",
            icon = Icons.Default.PictureAsPdf
        ),
        ItemTypeOption(
            type = ItemType.PDF,
            title = "Scansiona Documento",
            subtitle = "Fotografa pagine di carta: ritagliate da sole e unite in un PDF",
            icon = Icons.Default.DocumentScanner,
            openTool = true
        ),
        ItemTypeOption(
            type = ItemType.CHECKLIST,
            title = "Checklist / Lista",
            subtitle = "Crea una lista di elementi con caselle spuntabili",
            icon = Icons.Default.Checklist
        ),
        ItemTypeOption(
            type = ItemType.DRAWING,
            title = "Disegno",
            subtitle = "Fai uno schizzo veloce a mano libera",
            icon = Icons.Default.Brush
        )
    )

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Nuovo Elemento") },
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
                .padding(16.dp)
        ) {
            Text(
                text = "Cosa vuoi aggiungere al tuo archivio?",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            // One column on phones, a grid of options on tablets
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 360.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(options) { option ->
                    Card(
                        onClick = { onTypeSelected(option.type, option.openTool) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = option.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                // Always two lines, so every card has the same height
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    minLines = 2,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
