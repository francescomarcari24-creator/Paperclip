package com.project.paperclip.readaloud

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Controls of the reading in progress, at the bottom of the screen showing [state]'s item. */
@Composable
fun ReadAloudBar(state: ReadAloud.State, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 3.dp
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { (state.index + 1).toFloat() / state.segments.size },
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    val speeds = ReadAloud.SPEEDS
                    val next = speeds[(speeds.indexOfFirst { it >= state.speed - 0.01f }.coerceAtLeast(0) + 1) % speeds.size]
                    ReadAloud.setSpeed(context, next)
                }) {
                    Text(formatSpeed(state.speed))
                }
                Text(
                    "${state.index + 1} / ${state.segments.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = ReadAloud::previous, enabled = state.index > 0) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Paragrafo precedente")
                }
                FilledIconButton(onClick = ReadAloud::toggle) {
                    Icon(
                        if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (state.playing) "Pausa" else "Riprendi"
                    )
                }
                IconButton(onClick = ReadAloud::next, enabled = state.index < state.segments.lastIndex) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Paragrafo successivo")
                }
                IconButton(onClick = ReadAloud::stop) {
                    Icon(Icons.Default.Close, contentDescription = "Interrompi la lettura")
                }
            }
        }
    }
}

/** "1×", "1,25×". */
private fun formatSpeed(speed: Float): String =
    (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString().replace('.', ',')) + "×"
