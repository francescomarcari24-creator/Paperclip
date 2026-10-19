package com.project.paperclip.wear.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.project.paperclip.wear.PhoneClient
import kotlinx.coroutines.launch

/**
 * Plays an audio item on the watch (speaker or Bluetooth earbuds). The file is fetched from the
 * phone on the first tap, then kept while the screen is open; later taps pause and resume.
 */
@Composable
fun AudioPlayButton(itemId: Long, durationMs: Long?, phoneClient: PhoneClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var loading by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { player?.release() }
    }

    fun toggle() {
        player?.let {
            if (playing) it.pause() else it.start()
            playing = !playing
            return
        }
        loading = true
        scope.launch {
            val file = phoneClient.fetchAudio(itemId)
            loading = false
            val ready = file?.let {
                runCatching {
                    MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        setDataSource(it.absolutePath)
                        prepare()
                        // At the end: back to the start, ready to listen again
                        setOnCompletionListener { finished ->
                            playing = false
                            finished.seekTo(0)
                        }
                    }
                }.getOrNull()
            }
            if (ready == null) {
                Toast.makeText(context, "Audio non disponibile", Toast.LENGTH_SHORT).show()
                return@launch
            }
            player = ready
            ready.start()
            playing = true
        }
    }

    Button(
        onClick = ::toggle,
        enabled = !loading,
        icon = {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            } else {
                Icon(if (playing) PauseIcon else Icons.Default.PlayArrow, contentDescription = null)
            }
        },
        label = { Text(if (loading) "Caricamento…" else if (playing) "Pausa" else "Ascolta") },
        secondaryLabel = durationMs?.let { { Text(formatDuration(it)) } },
        modifier = Modifier.fillMaxWidth()
    )
}

private fun formatDuration(ms: Long): String {
    val seconds = ms / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private val PauseIcon: ImageVector by lazy {
    ImageVector.Builder("Pause", 24.dp, 24.dp, 24f, 24f).apply {
        // No default fill on hand-built paths: without it the icon is invisible
        path(fill = SolidColor(Color.Black)) {
            moveTo(6f, 19f); horizontalLineToRelative(4f); verticalLineTo(5f); horizontalLineTo(6f); close()
            moveTo(14f, 5f); verticalLineToRelative(14f); horizontalLineToRelative(4f); verticalLineTo(5f); close()
        }
    }.build()
}
