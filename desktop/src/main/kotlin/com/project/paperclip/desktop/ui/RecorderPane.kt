package com.project.paperclip.desktop.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.media.AudioRecorder
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A recording from the microphone (phone: `AudioRecordingScreen`), saved as an audio item. */
@Composable
fun RecorderPane(state: ArchiveState, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val recorder = remember { AudioRecorder() }
    val level by recorder.level.collectAsState()
    val elapsed by recorder.elapsedMs.collectAsState()
    var recording by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    // Leaving the pane while recording throws the recording away
    DisposableEffect(Unit) { onDispose { if (recorder.isRecording) recorder.discard() } }

    fun stopAndSave() {
        val result = runCatching { recorder.stop() }.getOrNull()
        recording = false
        if (result == null) return
        scope.launch {
            val now = System.currentTimeMillis()
            val id = state.repository.saveItemWithTags(
                ArchiveItem(
                    title = title.ifBlank { "Registrazione del " + SimpleDateFormat("d MMM HH:mm", Locale.ITALIAN).format(Date(now)) },
                    itemType = ItemType.AUDIO,
                    contentUrl = result.path,
                    audioDurationMs = result.durationMs,
                    folderId = (state.section.value as? Section.InFolder)?.folderId,
                    createdAt = now,
                    updatedAt = now
                ),
                emptyList()
            )
            state.open(id)
            onMessage("Registrazione salvata")
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Nuova registrazione", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { if (recorder.isRecording) recorder.discard(); state.closePane() }) { Text("Annulla") }
        }
        HorizontalDivider()
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true, placeholder = { Text("Titolo (facoltativo)") }, modifier = Modifier.width(400.dp))
            Spacer(Modifier.height(32.dp))
            Text(
                "%d:%02d".format(elapsed / 60000, (elapsed / 1000) % 60),
                style = MaterialTheme.typography.displayMedium,
                color = if (recording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(progress = { if (recording) level.coerceIn(0f, 1f) else 0f }, modifier = Modifier.width(300.dp))
            Spacer(Modifier.height(32.dp))
            FilledIconButton(
                onClick = {
                    if (recording) stopAndSave()
                    else runCatching { recorder.start(); recording = true }
                        .onFailure { onMessage("Microfono non disponibile: controlla Impostazioni di Windows → Privacy → Microfono (${it.message})") }
                },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.size(88.dp)
            ) {
                Icon(if (recording) Icons.Outlined.Stop else Icons.Outlined.Mic, contentDescription = if (recording) "Ferma e salva" else "Registra", modifier = Modifier.size(40.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (recording) "Registrazione in corso: premi per fermare e salvare" else "Premi per registrare dal microfono del PC",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
