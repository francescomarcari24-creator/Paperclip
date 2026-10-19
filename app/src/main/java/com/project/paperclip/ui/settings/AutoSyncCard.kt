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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.project.paperclip.sharing.TrustedDevices
import com.project.paperclip.sync.AutoSync
import com.project.paperclip.util.NearbyLink

/** "Sincronizzazione automatica" of the paired devices (AutoSync): off, with the app open, always. */
// ACCESS_LOCAL_NETWORK is asked only when missing, which happens only on Android 17+; the
// Nearby permissions are those of this Android version (NearbyLink.permissions)
@SuppressLint("InlinedApi")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoSyncCard(onOpenP2PSyncClick: () -> Unit) {
    val context = LocalContext.current
    val mode by AutoSync.mode.collectAsState()
    val devices by remember { TrustedDevices.get(context) }.devices.collectAsState()
    val nearby by AutoSync.nearby.collectAsState()
    // Local network and Nearby are both "Nearby devices" on Android 17+: one dialog
    var nearbyGranted by remember { mutableStateOf(NearbyLink.permissionsGranted(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        nearbyGranted = NearbyLink.permissionsGranted(context)
        AutoSync.onPermissionsChanged(context)
    }
    // Back from the app settings, where they may have been allowed
    LifecycleResumeEffect(Unit) {
        nearbyGranted = NearbyLink.permissionsGranted(context)
        onPauseOrDispose { }
    }
    fun requestMissing(withNearby: Boolean) {
        val missing = buildList {
            if (!AutoSync.localNetworkGranted(context)) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            if (withNearby && !NearbyLink.permissionsGranted(context)) addAll(NearbyLink.permissions)
        }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }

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
                        "I tuoi dispositivi associati si aggiornano da soli quando sono sulla stessa rete Wi-Fi " +
                            "(o vicini, se attivi l'opzione qui sotto): dopo ogni nuovo elemento o modifica, e appena si ritrovano.",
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
                            if (option != AutoSync.Mode.OFF) requestMissing(nearby)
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
                    AutoSync.Mode.ALWAYS -> "Anche ad app chiusa: Paperclip resta in ascolto, con una notifica fissa e silenziosa. " +
                        "Usa un po' più di batteria; a schermo spento a lungo il sistema può rimandarla."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Anche senza Wi-Fi", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Quando non siete sulla stessa rete, i dispositivi associati vicini si sincronizzano via Bluetooth " +
                            "e Wi-Fi Direct. Usa un po' più di batteria.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = nearby,
                    onCheckedChange = { enabled ->
                        AutoSync.setNearby(context, enabled)
                        if (enabled) requestMissing(withNearby = true)
                    }
                )
            }
            if (nearby && !nearbyGranted && devices.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Per trovarsi senza Wi-Fi serve il permesso \"Dispositivi nelle vicinanze\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                TextButton(onClick = { requestMissing(withNearby = true) }) { Text("Consenti") }
            }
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
