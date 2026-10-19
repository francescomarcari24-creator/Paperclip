package com.project.paperclip.ui.feed

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import com.project.paperclip.sharing.TrustedDevices
import com.project.paperclip.sync.AutoSync
import kotlinx.coroutines.launch

/**
 * Syncs now with the user's paired devices in reach, on the same Wi-Fi or through Nearby
 * (AutoSync.syncNow). Shown only once at least one device is paired; spins while syncing.
 * [onResult]: the message to show.
 *
 * Also where the permissions the sync needs are asked: once by itself, since the sync without
 * Wi-Fi is on by default and would otherwise never get them, then on a tap while missing.
 */
@Composable
fun ManualSyncButton(onResult: (String) -> Unit) {
    val context = LocalContext.current
    val devices by remember { TrustedDevices.get(context) }.devices.collectAsState()
    if (devices.isEmpty()) return
    val scope = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }
    val rotation = if (syncing) {
        rememberInfiniteTransition(label = "sync").animateFloat(
            initialValue = 0f,
            // The sync icon's arrows turn counterclockwise
            targetValue = -360f,
            animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
            label = "rotation"
        ).value
    } else 0f

    fun sync() {
        syncing = true
        scope.launch {
            val message = AutoSync.syncNow(context)
            syncing = false
            onResult(message)
        }
    }

    // Granted or not, a tap goes on with the sync: it says what is missing
    var syncAfterGrant by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        AutoSync.onPermissionsChanged(context)
        if (syncAfterGrant) sync()
        syncAfterGrant = false
    }
    LaunchedEffect(devices.isNotEmpty()) {
        if (AutoSync.shouldAskPermissionsOnce(context)) {
            permissionLauncher.launch(AutoSync.missingPermissions(context).toTypedArray())
        }
    }

    IconButton(
        onClick = {
            val missing = AutoSync.missingPermissions(context)
            if (missing.isEmpty()) sync()
            else {
                syncAfterGrant = true
                permissionLauncher.launch(missing.toTypedArray())
            }
        },
        enabled = !syncing
    ) {
        Icon(
            Icons.Default.Sync,
            contentDescription = if (syncing) "Sincronizzazione in corso" else "Sincronizza con i tuoi dispositivi",
            modifier = Modifier.rotate(rotation)
        )
    }
}
