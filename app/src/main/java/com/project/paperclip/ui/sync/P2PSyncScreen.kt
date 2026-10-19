package com.project.paperclip.ui.sync

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phonelink
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.sharing.SharedFolders
import com.project.paperclip.sharing.TrustedDevices
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.sync.AutoSync
import com.project.paperclip.ui.components.readableWidth
import com.project.paperclip.util.NearbyLink
import com.project.paperclip.util.P2PSyncManager
import com.project.paperclip.util.PeerDevice
import com.project.paperclip.util.PeerRoute
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local Wi-Fi sync. Without [shareFolderId]: the whole archive with the user's own devices, and
 * the shared folders with the people they're shared with. With it: sharing that folder, by
 * inviting nearby phones (SharedFolders).
 */
// ACCESS_LOCAL_NETWORK is requested only when missing, which happens only on Android 17+
@SuppressLint("InlinedApi")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun P2PSyncScreen(
    p2pSyncManager: P2PSyncManager,
    onBackClick: () -> Unit,
    shareFolderId: Long? = null
) {
    val discoveredPeers by p2pSyncManager.discoveredPeers.collectAsState()
    val isServerRunning by p2pSyncManager.isServerRunning.collectAsState()
    val isSyncing by p2pSyncManager.isSyncing.collectAsState()
    val statusMessage by p2pSyncManager.statusMessage.collectAsState()
    val localIpAddress by p2pSyncManager.localIpAddress.collectAsState()
    val invites by p2pSyncManager.incomingInvites.collectAsState()

    val context = LocalContext.current
    val sharedFolders = remember { SharedFolders.get(context) }
    val shares by sharedFolders.shares.collectAsState()
    val folders by remember { PaperclipDatabase.getDatabase(context).folderDao().getAllFoldersFlow() }
        .collectAsState(initial = null)
    val folderNames = folders.orEmpty().associate { it.id to it.name }
    // A shared folder deleted here is no longer shared
    LaunchedEffect(folders) { folders?.let { list -> sharedFolders.removeMissingFolders(list.map { it.id }.toSet()) } }
    val share = shareFolderId?.let { id -> shares.firstOrNull { it.folderId == id } }
    val partnerIds = shares.flatMap { s -> s.partners.map { it.deviceId } }.toSet()
    val trustedDevices = remember { TrustedDevices.get(context) }
    val trusted by trustedDevices.devices.collectAsState()
    val pairing by p2pSyncManager.pendingPairing.collectAsState()

    // Android 17+ blocks local network traffic (NSD, LAN sockets) until the user allows it
    fun localNetworkGranted() = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
    var hasLocalNetwork by remember { mutableStateOf(localNetworkGranted()) }
    // Asked together with the Nearby ones, for the paired devices with no shared Wi-Fi: on
    // Android 17+ they are all "Nearby devices", one dialog
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasLocalNetwork = localNetworkGranted()
        AutoSync.onPermissionsChanged(context)
    }
    fun requestPermissions() {
        val missing = buildList {
            if (!localNetworkGranted()) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            if (shareFolderId == null && trusted.isNotEmpty() && AutoSync.nearby.value && !NearbyLink.permissionsGranted(context)) {
                addAll(NearbyLink.permissions)
            }
        }
        if (missing.isNotEmpty()) localNetworkLauncher.launch(missing.toTypedArray())
    }
    LaunchedEffect(Unit) { requestPermissions() }
    // Back from the app settings, where it may have been allowed
    LifecycleResumeEffect(Unit) {
        hasLocalNetwork = localNetworkGranted()
        p2pSyncManager.refreshNearby()
        onPauseOrDispose { }
    }

    DisposableEffect(hasLocalNetwork) {
        if (hasLocalNetwork) p2pSyncManager.startP2P()
        onDispose {
            if (hasLocalNetwork) p2pSyncManager.stopP2P()
        }
    }

    val folderName = shareFolderId?.let { folderNames[it] }

    Scaffold(
        topBar = {
            AppTopBar(
                title = {
                    Text(
                        if (shareFolderId != null) "Condividi in Wi-Fi" else "Sincronizzazione Wi-Fi P2P",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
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
                .verticalScroll(rememberScrollState())
                .readableWidth()
                .padding(16.dp)
        ) {
            DeviceCard(
                name = p2pSyncManager.deviceName,
                ip = localIpAddress,
                status = when {
                    !hasLocalNetwork -> "In attesa del permesso per la rete locale"
                    isServerRunning -> "P2P Attivo • In ascolto"
                    else -> "Avvio P2P in corso..."
                }
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (!hasLocalNetwork) {
                LocalNetworkPermissionCard(
                    onRequest = { requestPermissions() },
                    onOpenSettings = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                        )
                    }
                )
                return@Column
            }

            InfoCard(
                if (shareFolderId != null) {
                    "Chiedi all'altra persona di aprire Paperclip → Impostazioni → Sincronizzazione Wi-Fi P2P, sulla stessa rete Wi-Fi, poi toccala qui sotto per invitarla. " +
                        "Riceverà solo questa cartella; da allora si allineerà ogni volta che avrete entrambi questa schermata aperta."
                } else {
                    "Assicurati che entrambi i dispositivi siano sulla stessa rete Wi-Fi ed abbiano questa schermata aperta. " +
                        "La prima volta associa i tuoi dispositivi: solo quelli associati possono sincronizzare tutto l'archivio, " +
                        "e da allora si trovano anche senza Wi-Fi, via Bluetooth, quando sono vicini. " +
                        "Per condividere con altre persone, usa Condividi su una cartella."
                }
            )

            if (shareFolderId != null) {
                Spacer(modifier = Modifier.height(20.dp))
                SectionTitle("Cartella \"${folderName ?: "…"}\"")
                Spacer(modifier = Modifier.height(8.dp))
                val partners = share?.partners.orEmpty()
                if (partners.isEmpty()) {
                    Text(
                        "Non è ancora condivisa con nessuno.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                partners.forEach { partner ->
                    PartnerRow(
                        name = partner.name,
                        detail = partner.lastSyncAt?.let { "Ultima sincronizzazione: ${formatDate(it)}" } ?: "In attesa che accetti l'invito",
                        onRemove = { share?.let { sharedFolders.removePartner(it.id, partner.deviceId) } }
                    )
                }
            }

            if (shareFolderId == null && trusted.isNotEmpty()) {
                Spacer(modifier = Modifier.height(20.dp))
                SectionTitle("I tuoi dispositivi")
                Spacer(modifier = Modifier.height(8.dp))
                trusted.forEach { device ->
                    PartnerRow(
                        name = device.name,
                        detail = "Associato il ${formatDate(device.pairedAt)}",
                        removeTitle = "Dissociare ${device.name}?",
                        removeText = "Non potrà più sincronizzare l'archivio con questo telefono finché non lo associ di nuovo.",
                        removeLabel = "Dissocia",
                        onRemove = { trustedDevices.remove(device.deviceId) }
                    )
                }
            }

            if (shareFolderId == null && shares.isNotEmpty()) {
                Spacer(modifier = Modifier.height(20.dp))
                SectionTitle("Cartelle condivise")
                Spacer(modifier = Modifier.height(8.dp))
                shares.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        Icon(Icons.Default.FolderShared, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(folderNames[s.folderId] ?: "…", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Con " + s.partners.joinToString(", ") { it.name },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("Dispositivi Nelle Vicinanze (${discoveredPeers.size})")
                if (isSyncing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            if (discoveredPeers.isEmpty()) {
                EmptyPeersCard()
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    discoveredPeers.forEach { peer ->
                        val isPartner = peer.deviceId in partnerIds
                        val isTrusted = trusted.any { it.deviceId == peer.deviceId }
                        val sharedHere = share?.partners?.any { it.deviceId == peer.deviceId } == true
                        PeerCard(
                            peer = peer,
                            subtitle = when {
                                isTrusted && peer.isNearby -> "Tuo dispositivo associato • via Bluetooth"
                                isTrusted -> "Tuo dispositivo associato"
                                isPartner -> "Condividi: " + shares.filter { s -> s.partners.any { it.deviceId == peer.deviceId } }
                                    .joinToString(", ") { folderNames[it.folderId] ?: "…" }
                                else -> (peer.route as? PeerRoute.Lan)?.let { "IP: ${it.ip}" }.orEmpty()
                            },
                            icon = if (isPartner && !isTrusted) Icons.Default.Person else Icons.Default.Phonelink,
                            action = when {
                                shareFolderId != null && !sharedHere -> PeerAction("Invita", Icons.Default.PersonAdd) {
                                    folderName?.let { p2pSyncManager.invite(peer, shareFolderId, it) }
                                }
                                isTrusted -> PeerAction("Sincronizza", Icons.Default.Sync, primary = true) { p2pSyncManager.syncWithPeer(peer) }
                                // Another person: only the folders shared with them, never the whole archive
                                isPartner -> PeerAction("Sincronizza cartelle", Icons.Default.Sync) {
                                    p2pSyncManager.syncSharedFolders(peer)
                                }
                                else -> PeerAction("Associa", Icons.Default.Link) { p2pSyncManager.requestPairing(peer) }
                            },
                            enabled = !isSyncing
                        )
                    }
                }
            }
        }
    }

    pairing?.let { pending ->
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(Icons.Default.Link, contentDescription = null) },
            title = { Text("Associa ${pending.name}") },
            text = {
                Column {
                    Text(
                        if (pending.outgoing) "Controlla che sull'altro telefono compaia lo stesso codice, poi conferma su entrambi."
                        else "${pending.name} vuole associarsi a questo telefono per sincronizzare tutto l'archivio. " +
                            "Conferma solo se è un tuo dispositivo e mostra lo stesso codice."
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        pending.code.chunked(3).joinToString(" "),
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            },
            confirmButton = { TextButton(onClick = p2pSyncManager::confirmPairing) { Text("Il codice è uguale") } },
            dismissButton = { TextButton(onClick = p2pSyncManager::cancelPairing) { Text("Annulla") } }
        )
    }

    invites.firstOrNull()?.let { invite ->
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(Icons.Default.FolderShared, contentDescription = null) },
            title = { Text("Cartella condivisa") },
            text = {
                Text(
                    "${invite.fromName} vuole condividere con te la cartella \"${invite.folderName}\". " +
                        "Se accetti, la trovi tra le tue cartelle e resta allineata con la sua quando siete sulla stessa rete Wi-Fi."
                )
            },
            confirmButton = { TextButton(onClick = { p2pSyncManager.acceptInvite(invite) }) { Text("Accetta") } },
            dismissButton = { TextButton(onClick = { p2pSyncManager.declineInvite(invite) }) { Text("Rifiuta") } }
        )
    }
}

/** [primary]: the whole-archive sync, shown filled; the others are outlined. */
private class PeerAction(val label: String, val icon: ImageVector, val primary: Boolean = false, val onClick: () -> Unit)

@Composable
private fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
}

@Composable
private fun DeviceCard(name: String, ip: String?, status: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (ip != null) "IP Wi-Fi: $ip" else "Connessione Wi-Fi...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun InfoCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** A person a folder is shared with, or a paired device, with the button that removes it after asking. */
@Composable
private fun PartnerRow(
    name: String,
    detail: String,
    onRemove: () -> Unit,
    removeTitle: String = "Smettere di condividere?",
    removeText: String = "$name non riceverà più gli aggiornamenti di questa cartella. Quello che ha già ricevuto resta sul suo telefono.",
    removeLabel: String = "Smetti"
) {
    var confirm by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { confirm = true }) {
            Icon(Icons.Default.Close, contentDescription = "$removeLabel: $name")
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(removeTitle) },
            text = { Text(removeText) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onRemove()
                }) { Text(removeLabel, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annulla") } }
        )
    }
}

@Composable
private fun EmptyPeersCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Default.CellTower,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "In attesa di altri dispositivi Paperclip...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PeerCard(peer: PeerDevice, subtitle: String, icon: ImageVector, action: PeerAction, enabled: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = peer.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val content: @Composable () -> Unit = {
                Icon(action.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(action.label)
            }
            if (action.primary) {
                Button(onClick = action.onClick, enabled = enabled, shape = RoundedCornerShape(12.dp)) { content() }
            } else {
                OutlinedButton(onClick = action.onClick, enabled = enabled, shape = RoundedCornerShape(12.dp)) { content() }
            }
        }
    }
}

private fun formatDate(millis: Long): String = SimpleDateFormat("d MMM, HH:mm", Locale.ITALIAN).format(Date(millis))

/** Shown when "Nearby devices" (local network) access is denied: sync can't see or reach other devices. */
@Composable
private fun LocalNetworkPermissionCard(onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Accesso alla rete locale necessario",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Per trovare gli altri dispositivi Paperclip sulla stessa rete Wi-Fi e scambiare i dati, consenti a Paperclip l'accesso ai \"Dispositivi nelle vicinanze\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRequest) { Text("Consenti") }
                TextButton(onClick = onOpenSettings) { Text("Impostazioni") }
            }
        }
    }
}
