package com.project.paperclip.wear.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.project.paperclip.wear.PhoneClient
import com.project.paperclip.wear.WearRecorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class RecordState { IDLE, RECORDING, SENDING }

/** Records a voice note on the watch and sends it to the phone as an audio item. */
@Composable
fun RecordAudioScreen(phoneClient: PhoneClient, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember { WearRecorder(context.applicationContext) }
    var state by remember { mutableStateOf(RecordState.IDLE) }
    var elapsedMs by remember { mutableLongStateOf(0L) }

    // Leaving the screen while recording throws the recording away
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }

    LaunchedEffect(state) {
        while (state == RecordState.RECORDING) {
            elapsedMs = recorder.elapsedMs
            if (elapsedMs >= MAX_RECORDING_MS) break
            delay(200)
        }
        // A long recording stops by itself: a watch transfer of several minutes isn't practical
        if (state == RecordState.RECORDING && elapsedMs >= MAX_RECORDING_MS) stopAndSend(recorder, phoneClient, context, scope, { state = it }, onDone)
    }

    fun startRecording() {
        if (recorder.start()) {
            elapsedMs = 0
            state = RecordState.RECORDING
        } else {
            Toast.makeText(context, "Microfono non disponibile", Toast.LENGTH_SHORT).show()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else Toast.makeText(context, "Serve il permesso del microfono", Toast.LENGTH_SHORT).show()
    }

    ScreenScaffold {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = when (state) {
                    RecordState.IDLE -> "Nota vocale"
                    RecordState.RECORDING -> "%d:%02d".format(elapsedMs / 60_000, elapsedMs / 1000 % 60)
                    RecordState.SENDING -> "Invio al telefono..."
                },
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            when (state) {
                RecordState.SENDING -> CircularProgressIndicator(Modifier.size(56.dp))
                else -> {
                    val recording = state == RecordState.RECORDING
                    Button(
                        onClick = {
                            when {
                                recording -> stopAndSend(recorder, phoneClient, context, scope, { state = it }, onDone)
                                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                    PackageManager.PERMISSION_GRANTED -> startRecording()
                                else -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        colors = if (recording) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                                iconColor = MaterialTheme.colorScheme.onError
                            )
                        } else ButtonDefaults.buttonColors(),
                        icon = { Icon(if (recording) StopIcon else MicIcon, contentDescription = if (recording) "Ferma e salva" else "Registra") },
                        label = { Text(if (recording) "Ferma e salva" else "Registra") }
                    )
                }
            }
        }
    }
}

private fun stopAndSend(
    recorder: WearRecorder,
    phoneClient: PhoneClient,
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    setState: (RecordState) -> Unit,
    onDone: () -> Unit
) {
    val file = recorder.stop()
    if (file == null) {
        setState(RecordState.IDLE)
        Toast.makeText(context, "Registrazione troppo breve", Toast.LENGTH_SHORT).show()
        return
    }
    setState(RecordState.SENDING)
    scope.launch {
        val ok = phoneClient.sendAudio(file)
        file.delete()
        Toast.makeText(context, if (ok) "Salvato sul telefono" else "Telefono non raggiungibile", Toast.LENGTH_SHORT).show()
        if (ok) onDone() else setState(RecordState.IDLE)
    }
}

/** Five minutes: about 2.4 MB at 64 kbps. */
private const val MAX_RECORDING_MS = 5 * 60_000L

/** Material "mic" icon (not in the core icon set). */
val MicIcon: ImageVector by lazy {
    ImageVector.Builder("Mic", 24.dp, 24.dp, 24f, 24f).apply {
        // No default fill on hand-built paths: without it the icon is invisible
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 14f)
            curveToRelative(1.66f, 0f, 2.99f, -1.34f, 2.99f, -3f); lineTo(15f, 5f)
            curveToRelative(0f, -1.66f, -1.34f, -3f, -3f, -3f); reflectiveCurveTo(9f, 3.34f, 9f, 5f)
            verticalLineToRelative(6f); curveToRelative(0f, 1.66f, 1.34f, 3f, 3f, 3f); close()
            moveTo(17.3f, 11f)
            curveToRelative(0f, 3f, -2.54f, 5.1f, -5.3f, 5.1f); reflectiveCurveTo(6.7f, 14f, 6.7f, 11f)
            horizontalLineTo(5f); curveToRelative(0f, 3.41f, 2.72f, 6.23f, 6f, 6.72f)
            verticalLineTo(21f); horizontalLineToRelative(2f); verticalLineToRelative(-3.28f)
            curveToRelative(3.28f, -0.48f, 6f, -3.3f, 6f, -6.72f); horizontalLineToRelative(-1.7f); close()
        }
    }.build()
}

private val StopIcon: ImageVector by lazy {
    ImageVector.Builder("Stop", 24.dp, 24.dp, 24f, 24f).apply {
        // No default fill on hand-built paths: without it the icon is invisible
        path(fill = SolidColor(Color.Black)) {
            moveTo(6f, 6f); horizontalLineToRelative(12f); verticalLineToRelative(12f); horizontalLineTo(6f); close()
        }
    }.build()
}
