package com.project.paperclip.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.project.paperclip.desktop.sync.DesktopSync
import com.project.paperclip.desktop.sync.PendingPairing
import kotlinx.coroutines.launch

/** "Dispositivi": this PC on the network, devices found, pairing and sync (the phone's P2P screen). */
@Composable
fun DevicesPane(sync: DesktopSync, onClose: () -> Unit, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val peers by sync.peers.collectAsState()
    val trusted by sync.trusted.devices.collectAsState()
    val status by sync.status.collectAsState()
    val syncing by sync.syncing.collectAsState()
    val address by sync.address.collectAsState()
    val lastSync by sync.lastSync.collectAsState()
    val searchingHotspot by sync.searchingHotspot.collectAsState()
    val searchingBluetooth by sync.searchingBluetooth.collectAsState()
    val scope = rememberCoroutineScope()
    var unpair by remember { mutableStateOf<String?>(null) }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Dispositivi", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Chiudi") }
        }
        HorizontalDivider()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Computer, contentDescription = null, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sync.identity.deviceName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            address?.let { "Visibile sulla rete locale ($it)" } ?: "Non connesso a una rete locale",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (syncing) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Spacer(Modifier.height(24.dp))
            Text("Associati", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            if (trusted.isEmpty()) {
                Text(
                    "Nessun dispositivo associato. Sul telefono apri Sincronizzazione Wi-Fi P2P, sulla stessa rete di questo PC: il telefono compare qui sotto, poi premi Associa.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            trusted.forEach { device ->
                // The network first: faster than Bluetooth
                val peer = peers.filter { it.deviceId == device.deviceId }.minByOrNull { it.viaBluetooth }
                DeviceRow(
                    name = device.name,
                    detail = buildString {
                        append(
                            when {
                                peer == null -> "Non raggiungibile"
                                peer.viaBluetooth -> "Raggiungibile via Bluetooth"
                                peer.viaScan -> "Raggiungibile (hotspot di questo PC)"
                                else -> "Raggiungibile"
                            }
                        )
                        lastSync[device.deviceId]?.let { append(" · sincronizzato ${formatDate(it)}") }
                    },
                ) {
                    if (peer != null) {
                        FilledTonalButton(enabled = !syncing, onClick = {
                            scope.launch { onMessage(if (sync.syncNow(peer)) "Sincronizzato con ${peer.name}" else sync.status.value) }
                        }) {
                            Icon(Icons.Outlined.Sync, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Sincronizza")
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    TextButton(onClick = { unpair = device.deviceId }) { Text("Dissocia") }
                }
            }
            if (trusted.isNotEmpty() && sync.bluetoothSupported) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Su reti diverse ma vicini (Wi-Fi che isola i dispositivi, telefono con i dati mobili) il PC raggiunge il telefono via Bluetooth, se è accoppiato in Windows.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (searchingBluetooth) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    TextButton(enabled = !searchingBluetooth, onClick = { sync.searchBluetooth() }) { Text("Cerca via Bluetooth") }
                }
            }

            val others = peers.filter { peer -> !peer.viaBluetooth && trusted.none { it.deviceId == peer.deviceId } }
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sulla rete locale", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (searchingHotspot) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                TextButton(enabled = !searchingHotspot, onClick = { sync.searchHotspot() }) { Text("Cerca il telefono dell'hotspot") }
            }
            Spacer(Modifier.height(8.dp))
            if (others.isEmpty()) {
                Text(
                    "Nessun altro dispositivo Paperclip trovato. Il telefono deve avere aperta la schermata di sincronizzazione (o la sincronizzazione automatica attiva) ed essere sulla stessa rete. Se il PC usa l'hotspot del telefono, il telefono non può vederlo: lo cerca il PC (pulsante qui sopra), poi associa da qui.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            others.forEach { peer ->
                DeviceRow(name = peer.name, detail = "${peer.ip} · " + (if (peer.viaScan) "hotspot di questo PC, " else "") + "non associato") {
                    OutlinedButton(onClick = { sync.requestPairing(peer) }) { Text("Associa") }
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                "La sincronizzazione avviene sulla rete locale o via Bluetooth, senza server né Internet: tutto l'archivio va solo ai dispositivi associati, con richieste firmate. " +
                    "Con l'app aperta, il PC si sincronizza da solo quando un dispositivo associato compare e dopo ogni modifica. " +
                    "La prima volta Windows chiede di consentire a Paperclip l'accesso alle reti private: serve a farsi trovare dal telefono.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    unpair?.let { id ->
        val name = trusted.firstOrNull { it.deviceId == id }?.name ?: id
        ConfirmDialog(
            title = "Dissociare $name?",
            text = "Non potrà più sincronizzarsi con questo PC finché non lo associ di nuovo. Gli elementi già sincronizzati restano.",
            confirm = "Dissocia",
            onConfirm = { sync.unpair(id); unpair = null },
            onDismiss = { unpair = null }
        )
    }
}

@Composable
private fun DeviceRow(name: String, detail: String, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { actions() }
    }
}

/** The code to compare with the other screen: shown wherever the user is when a pairing arrives. */
@Composable
fun PairingDialog(pending: PendingPairing, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Associare ${pending.name}?") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (pending.outgoing) "Controlla che sul dispositivo compaia lo stesso codice, poi conferma su entrambi."
                    else "${pending.name} vuole associarsi a questo PC. Conferma solo se il codice è lo stesso che vedi sul dispositivo."
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    pending.code.chunked(3).joinToString(" "),
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Una volta associato, ${pending.name} può sincronizzare tutto l'archivio con questo PC.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Il codice è uguale, associa") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Annulla") } }
    )
}
