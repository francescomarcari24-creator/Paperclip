package com.project.paperclip.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.project.paperclip.sharing.TrustedDevices
import com.project.paperclip.sync.AutoSync

/** "Sincronizzazione automatica" of the paired devices (AutoSync): off, with the app open, always. */
// ACCESS_LOCAL_NETWORK is asked only when missing, which happens only on Android 17+
@SuppressLint("InlinedApi")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoSyncCard(onOpenP2PSyncClick: () -> Unit) {
    val context = LocalContext.current
    val mode by AutoSync.mode.collectAsState()
    val devices by remember { TrustedDevices.get(context) }.devices.collectAsState()
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Sync, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sincronizzazione automatica", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "I tuoi dispositivi associati si aggiornano da soli quando sono sulla stessa rete Wi-Fi: " +
                            "dopo ogni nuovo elemento o modifica, e appena si ritrovano.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AutoSync.Mode.entries.forEach { option ->
                    FilterChip(
                        selected = mode == option,
                        onClick = {
                            AutoSync.setMode(context, option)
                            if (option != AutoSync.Mode.OFF && !AutoSync.localNetworkGranted(context)) {
                                localNetworkLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                            }
                        },
                        label = { Text(option.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = when (mode) {
                    AutoSync.Mode.OFF -> "Sincronizzi tu, da Sincronizzazione Wi-Fi P2P."
                    AutoSync.Mode.APP_OPEN -> "Avviene mentre Paperclip è aperto su entrambi i dispositivi."
                    AutoSync.Mode.ALWAYS -> "Anche ad app chiusa: Paperclip resta in ascolto in Wi-Fi, con una notifica fissa e silenziosa. " +
                        "Usa un po' più di batteria; a schermo spento a lungo il sistema può rimandarla."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (devices.isEmpty() && mode != AutoSync.Mode.OFF) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Nessun dispositivo associato: associa prima i tuoi dispositivi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                TextButton(onClick = onOpenP2PSyncClick) { Text("Associa un dispositivo") }
            }
        }
    }
}
