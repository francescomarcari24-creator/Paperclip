package com.project.paperclip.ui.audio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.project.paperclip.ui.components.AppTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.project.paperclip.ui.components.MicFilled
import com.project.paperclip.util.AudioRecorderManager
import com.project.paperclip.ui.components.readableWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioRecordingScreen(
    audioRecorderManager: AudioRecorderManager,
    onSaveClick: () -> Unit,
    onCancelClick: () -> Unit
) {
    val isRecording by audioRecorderManager.isRecording.collectAsState()
    val isPaused by audioRecorderManager.isPaused.collectAsState()
    val durationMs by audioRecorderManager.durationMs.collectAsState()
    val amplitude by audioRecorderManager.amplitudeLevel.collectAsState()

    val totalDurationMax = AudioRecorderManager.MAX_RECORDING_DURATION_MS
    val progress = (durationMs.toFloat() / totalDurationMax.toFloat()).coerceIn(0f, 1f)

    BackHandler {
        audioRecorderManager.cancelRecording()
        onCancelClick()
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Registratore Vocale") },
                navigationIcon = {
                    IconButton(onClick = {
                        audioRecorderManager.cancelRecording()
                        onCancelClick()
                    }) {
                        Icon(Icons.Default.Close, contentDescription = "Chiudi")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .readableWidth(maxWidth = 560.dp)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header Info & Time Progress Bar
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val totalSecs = durationMs / 1000
                val mins = totalSecs / 60
                val secs = totalSecs % 60
                val formattedTime = "%02d:%02d".format(mins, secs)

                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = "Massimo 01:00",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(16.dp))

                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            // Real-Time Input Volume Visualizer Bars
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Livello Volume Microfono",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val barCount = 11
                    for (i in 0 until barCount) {
                        // Create visualizer bar heights reacting to amplitude
                        val multiplier = when (i) {
                            5 -> 1.0f
                            4, 6 -> 0.85f
                            3, 7 -> 0.70f
                            2, 8 -> 0.50f
                            1, 9 -> 0.35f
                            else -> 0.20f
                        }

                        val targetHeight = if (isRecording && !isPaused) {
                            (12 + (amplitude * 100f * multiplier)).coerceIn(12f, 110f)
                        } else {
                            10f
                        }

                        val animatedHeight by animateFloatAsState(
                            targetValue = targetHeight,
                            animationSpec = tween(durationMillis = 80),
                            label = "BarHeight"
                        )

                        Box(
                            modifier = Modifier
                                .width(8.dp)
                                .height(animatedHeight.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isRecording && !isPaused) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }
            }

            // Controls: Big Play/Pause/Record Button & Save
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Big Central Play / Pause Button
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(
                            if (isRecording && !isPaused) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary
                        )
                        .clickable {
                            if (!isRecording) {
                                audioRecorderManager.startRecording()
                            } else if (isPaused) {
                                audioRecorderManager.resumeRecording()
                            } else {
                                audioRecorderManager.pauseRecording()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            !isRecording -> MicFilled
                            isPaused -> Icons.Default.PlayArrow
                            else -> Icons.Default.Pause
                        },
                        contentDescription = "Registra/Pausa",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(48.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = when {
                        !isRecording -> "Tocca per iniziare a registrare"
                        isPaused -> "Registrazione in pausa - Tocca per riprendere"
                        else -> "Registrazione in corso... Tocca per mettere in pausa"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(32.dp))

                // Bottom Actions: Save & Cancel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            audioRecorderManager.cancelRecording()
                            onCancelClick()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Annulla")
                    }

                    Button(
                        onClick = {
                            onSaveClick()
                        },
                        enabled = isRecording || durationMs > 500,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Salva")
                    }
                }
            }
        }
    }
}
