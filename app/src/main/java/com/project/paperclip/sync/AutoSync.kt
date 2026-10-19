package com.project.paperclip.sync

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.project.paperclip.R
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.sharing.TrustedDevices
import com.project.paperclip.ui.MainActivity
import com.project.paperclip.util.NearbyLink
import com.project.paperclip.util.P2PSyncManager
import com.project.paperclip.util.PeerDevice
import com.project.paperclip.util.localWifiAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps the user's paired devices (TrustedDevices) in sync by themselves while they are on the
 * same Wi-Fi, or close to each other with no network at all when [nearby] is on (NearbyLink:
 * Bluetooth, Wi-Fi Direct): a change here (new item, edit, deletion) is sent to the paired
 * devices in reach, and two devices catch up as soon as they see each other.
 *
 * Both sides must be listening: with [Mode.APP_OPEN] the server runs while the app is on
 * screen, with [Mode.ALWAYS] also in the background, kept alive by [AutoSyncService].
 */
object AutoSync {

    enum class Mode(val label: String) { OFF("Disattivata"), APP_OPEN("Con l'app aperta"), ALWAYS("Sempre") }

    private val _mode = MutableStateFlow(Mode.APP_OPEN)
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    private val _nearby = MutableStateFlow(true)
    /** Whether paired devices are also reached with no shared Wi-Fi, through Nearby. */
    val nearby: StateFlow<Boolean> = _nearby.asStateFlow()
    /** Bumped when permissions may have been granted: they are no flow, but decide whether to listen. */
    private val permissionsChanged = MutableStateFlow(0)

    private val appVisible = MutableStateFlow(false)
    private val onWifi = MutableStateFlow(false)
    /** Whether this holds the P2P server (startP2P) right now. */
    private var holding = false
    private val syncMutex = Mutex()
    private lateinit var appContext: Context

    /** Started with the process (PaperclipApplication). */
    @OptIn(FlowPreview::class)
    fun start(context: Context, scope: CoroutineScope) {
        appContext = context.applicationContext
        _mode.value = prefs(appContext).getString(KEY_MODE, null)
            ?.let { stored -> Mode.entries.firstOrNull { it.name == stored } } ?: Mode.APP_OPEN
        _nearby.value = prefs(appContext).getBoolean(KEY_NEARBY, true)
        watchWifi(appContext, scope)
        val manager = P2PSyncManager.Instance.get(appContext)
        val trusted = TrustedDevices.get(appContext)

        scope.launch { _nearby.collect { manager.setNearbyEnabled(it) } }
        scope.launch {
            val nearbyAllowed = combine(_nearby, permissionsChanged) { nearby, _ -> nearby }
            combine(_mode, appVisible, onWifi, trusted.devices, nearbyAllowed) { mode, visible, wifi, devices, nearby ->
                mode != Mode.OFF && (mode == Mode.ALWAYS || visible) && devices.isNotEmpty() &&
                    ((wifi && localNetworkGranted(appContext)) || (nearby && NearbyLink.permissionsGranted(appContext)))
            }.distinctUntilChanged().collectLatest { run ->
                // A change made just before leaving the app still goes out; back in time, nothing stops
                if (!run) delay(STOP_GRACE_MS)
                synchronized(this@AutoSync) {
                    if (run != holding) Log.i("AutoSync", if (run) "Listening for paired devices" else "Stopped listening")
                    if (run && !holding) manager.startP2P()
                    if (!run && holding) manager.stopP2P()
                    holding = run
                }
            }
        }
        // The service only keeps the process alive in the background, with its notification
        scope.launch {
            combine(_mode, trusted.devices) { mode, devices -> mode == Mode.ALWAYS && devices.isNotEmpty() }
                .distinctUntilChanged()
                .collect { always -> if (always) AutoSyncService.start(appContext) else AutoSyncService.stop(appContext) }
        }

        // A paired device just showed up: catch up. Only one of the two starts, or they'd sync twice
        manager.onTrustedPeerFound = { peer ->
            Log.i("AutoSync", "Paired device found: ${peer.name}")
            if (holding && manager.deviceId < peer.deviceId) scope.launch { syncWith(manager, listOf(peer)) }
        }

        // A change made here: send it to the paired devices in reach
        scope.launch {
            PaperclipDatabase.getDatabase(appContext).invalidationTracker
                .createFlow("archive_items", "folders", "tags", "item_tag_cross_ref", emitInitialState = false)
                .debounce(CHANGE_DEBOUNCE_MS)
                .collect {
                    if (!holding) return@collect
                    val peers = manager.discoveredPeers.value.filter { trusted.byId(it.deviceId) != null }
                    if (peers.isEmpty()) return@collect
                    // Unchanged since the last exchange: the change came from a sync, nothing to send
                    if (manager.archiveFingerprint() == manager.lastSyncedFingerprint) return@collect
                    Log.i("AutoSync", "Local change: syncing with ${peers.size} paired device(s)")
                    syncWith(manager, peers)
                }
        }
    }

    private suspend fun syncWith(manager: P2PSyncManager, peers: List<PeerDevice>) {
        syncMutex.withLock {
            peers.forEach { peer ->
                Log.i("AutoSync", "Sync with ${peer.name}: " + if (manager.syncNow(peer)) "done" else "failed")
            }
        }
    }

    /**
     * Syncs now with the paired devices in reach (the button in the feed), whatever the mode:
     * the server runs at least while looking for them. Returns the message to show.
     */
    suspend fun syncNow(context: Context): String {
        val manager = P2PSyncManager.Instance.get(context)
        val trusted = TrustedDevices.get(context)
        val onWifi = localWifiAddress() != null
        val wifiUsable = onWifi && localNetworkGranted(context)
        val nearbyUsable = _nearby.value && NearbyLink.permissionsGranted(context)
        if (!wifiUsable && !nearbyUsable) return when {
            onWifi -> "Consenti l'accesso alla rete locale da Sincronizzazione Wi-Fi P2P"
            _nearby.value -> "Senza Wi-Fi: consenti a Paperclip i dispositivi nelle vicinanze"
            else -> "Collegati alla stessa rete Wi-Fi dell'altro dispositivo"
        }
        manager.startP2P()
        try {
            fun paired() = manager.discoveredPeers.value.filter { trusted.byId(it.deviceId) != null }
            // Already listening: they're known. Otherwise give discovery a few seconds
            if (paired().isEmpty()) {
                withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) { manager.discoveredPeers.first { peers -> peers.any { trusted.byId(it.deviceId) != null } } }
            }
            val peers = paired()
            if (peers.isEmpty()) return "Nessun dispositivo associato raggiungibile: apri Paperclip sull'altro dispositivo"
            val failed = syncMutex.withLock { peers.filterNot { manager.syncNow(it) } }
            return when {
                failed.isEmpty() -> "Sincronizzato con " + peers.joinToString(", ") { it.name }
                failed.size == peers.size -> "Sincronizzazione non riuscita: ${manager.statusMessage.value.removePrefix("Errore di sincronizzazione: ")}"
                else -> "Non sincronizzato con " + failed.joinToString(", ") { it.name }
            }
        } finally {
            manager.stopP2P()
        }
    }

    /**
     * What is still to be granted for the paired devices to sync: the local network (Android 17+)
     * and, when [nearby] is on, the Nearby permissions. Empty without paired devices.
     */
    fun missingPermissions(context: Context): List<String> {
        if (TrustedDevices.get(context).devices.value.isEmpty()) return emptyList()
        return buildList {
            if (!localNetworkGranted(context)) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            if (_nearby.value && !NearbyLink.permissionsGranted(context)) addAll(NearbyLink.permissions)
        }
    }

    /**
     * Asked by itself once (the feed), so the sync without Wi-Fi works without visiting the
     * settings; afterwards only from the sync button and the settings.
     */
    fun shouldAskPermissionsOnce(context: Context): Boolean {
        if (prefs(context).getBoolean(KEY_PERMISSIONS_ASKED, false) || missingPermissions(context).isEmpty()) return false
        prefs(context).edit { putBoolean(KEY_PERMISSIONS_ASKED, true) }
        return true
    }

    /** After a permission request: start Nearby, or listen at all, if now allowed. */
    fun onPermissionsChanged(context: Context) {
        permissionsChanged.value++
        P2PSyncManager.Instance.get(context).refreshNearby()
    }

    fun setNearby(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_NEARBY, enabled) }
        _nearby.value = enabled
    }

    fun setAppVisible(visible: Boolean) {
        appVisible.value = visible
        // The service may not have been allowed to start in the background: now it is
        if (visible && _mode.value == Mode.ALWAYS && TrustedDevices.get(appContext).devices.value.isNotEmpty()) {
            AutoSyncService.start(appContext)
        }
    }

    fun setMode(context: Context, mode: Mode) {
        prefs(context).edit { putString(KEY_MODE, mode.name) }
        _mode.value = mode
    }

    /**
     * Keeps [onWifi] up to date: whether this device has an address on a Wi-Fi interface, as a
     * client or as the hotspot the others are connected to. A hotspot is not a network apps are
     * told about, so besides the network callbacks it is checked now and then.
     */
    private fun watchWifi(context: Context, scope: CoroutineScope) {
        fun check() {
            onWifi.value = localWifiAddress() != null
        }
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        connectivity.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = check()
            override fun onLost(network: Network) = check()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = check()
        })
        scope.launch {
            while (true) {
                check()
                delay(WIFI_CHECK_INTERVAL_MS)
            }
        }
    }

    /** Android 17+ blocks the local network until the user allows it (asked in the settings). */
    fun localNetworkGranted(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("auto_sync", Context.MODE_PRIVATE)

    private const val KEY_MODE = "mode"
    private const val KEY_NEARBY = "nearby"
    private const val KEY_PERMISSIONS_ASKED = "permissions_asked"
    /** Edits come in bursts (typing saves, tags rewritten): one sync for all of them. */
    private const val CHANGE_DEBOUNCE_MS = 3000L
    /** How long the server stays up after the app leaves the screen ("Con l'app aperta"). */
    private const val STOP_GRACE_MS = 20_000L
    /** How often the Wi-Fi address is checked, for the hotspot case. */
    private const val WIFI_CHECK_INTERVAL_MS = 30_000L
    /** How long the feed's sync button waits for a paired device to show up (Bluetooth is slower than NSD). */
    private const val DISCOVERY_TIMEOUT_MS = 12_000L
}

/**
 * Keeps the process alive in the background for [AutoSync.Mode.ALWAYS], so the paired devices
 * can reach this one with the app closed. Its notification is required for that and stays silent.
 */
class AutoSyncService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        return START_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Sincronizzazione automatica", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Mostrata mentre Paperclip resta in ascolto dei tuoi dispositivi associati"
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sincronizzazione automatica attiva")
            .setContentText("I tuoi dispositivi associati si aggiornano da soli quando sono vicini")
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "auto_sync"
        private const val NOTIFICATION_ID = 0x5A11

        fun start(context: Context) {
            // Not allowed from the background on Android 12+ (e.g. the process woken by a widget):
            // it starts again the next time the app is opened
            runCatching { ContextCompat.startForegroundService(context, Intent(context, AutoSyncService::class.java)) }
                .onFailure { Log.d("AutoSync", "Service not started now: ${it.message}") }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AutoSyncService::class.java))
        }
    }
}
