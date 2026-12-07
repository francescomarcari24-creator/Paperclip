package com.project.paperclip.ui.settings

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.project.paperclip.update.UpdateChecker
import com.project.paperclip.util.RichText
import kotlinx.coroutines.launch

/**
 * "Aggiornamenti": the installed version, "Verifica aggiornamenti" (GitHub Releases) and the
 * project page. A newer release opens [UpdateDialog], which leads to its page, where the APK is.
 */
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed = remember { UpdateChecker.installedVersion(context) }
    var checking by remember { mutableStateOf(false) }
    var available by remember { mutableStateOf<UpdateChecker.Release?>(null) }

    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Aggiornamenti", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        "Versione installata: $installed. Le nuove versioni sono pubblicate sulla pagina del progetto su GitHub.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        checking = true
                        scope.launch {
                            when (val result = UpdateChecker.check(context.applicationContext)) {
                                is UpdateChecker.Result.UpdateAvailable -> available = result.release
                                UpdateChecker.Result.UpToDate ->
                                    Toast.makeText(context, "Hai già l'ultima versione", Toast.LENGTH_SHORT).show()
                                is UpdateChecker.Result.Failed ->
                                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                            }
                            checking = false
                        }
                    },
                    enabled = !checking
                ) {
                    if (checking) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Verifica aggiornamenti")
                }
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(onClick = { openPage(context, UpdateChecker.PROJECT_URL) }) { Text("GitHub") }
            }
        }
    }

    available?.let { release -> UpdateDialog(release, installed, onDismiss = { available = null }) }
}

/**
 * The automatic check on the first opening of the day ([UpdateChecker.dailyCheck]): shows
 * [UpdateDialog] when GitHub has a newer version. Put it where the app is past its lock screen.
 * It runs every time the app comes back on screen, not only when the process starts: a process
 * kept in memory overnight would otherwise skip the next day. `dailyCheck` asks once a day.
 */
@Composable
fun DailyUpdatePrompt() {
    val context = LocalContext.current
    var available by remember { mutableStateOf<UpdateChecker.Release?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            UpdateChecker.dailyCheck(context.applicationContext)?.let { available = it }
        }
    }
    available?.let { release ->
        UpdateDialog(release, remember { UpdateChecker.installedVersion(context) }, onDismiss = { available = null })
    }
}

/** "Aggiornamento disponibile": what is new, and "Vai al download" to the release page. */
@Composable
fun UpdateDialog(release: UpdateChecker.Release, installed: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val highlights = remember(release) { RichText.strip(UpdateChecker.highlights(release.notes)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.SystemUpdate, contentDescription = null) },
        title = { Text("Aggiornamento disponibile") },
        text = {
            Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                Text("È disponibile la versione ${release.version} (installata: $installed). Scarica l'APK dalla pagina del progetto e aprilo per installarlo: l'archivio resta com'è.")
                if (highlights.isNotBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Novità", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(highlights, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onDismiss()
                openPage(context, release.pageUrl)
            }) { Text("Vai al download") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Più tardi") }
        }
    )
}

private fun openPage(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Nessun browser per aprire $url", Toast.LENGTH_LONG).show()
    }
}
