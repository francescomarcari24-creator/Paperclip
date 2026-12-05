package com.project.paperclip.util

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.google.gson.Gson
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.reminder.ReminderScheduler
import com.project.paperclip.sharing.ArchiveMerger
import com.project.paperclip.sharing.ArchiveRows
import com.project.paperclip.sharing.DeletedItem
import com.project.paperclip.sharing.DeletedItems
import com.project.paperclip.sharing.ItemMatcher
import com.project.paperclip.sharing.identity
import com.project.paperclip.sharing.ShareSelection
import com.project.paperclip.sharing.SharedFolders
import com.project.paperclip.sharing.TrustedDevices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Where a peer's server is reached: an address on the local network, a Nearby Connections
 * endpoint, or a Bluetooth address (BluetoothLink, the Windows app).
 */
sealed interface PeerRoute {
    data class Lan(val ip: String, val port: Int) : PeerRoute
    data class Nearby(val endpointId: String) : PeerRoute
    data class Bluetooth(val address: String) : PeerRoute
}

data class PeerDevice(
    val id: String,
    /** The device id the peer uses in its requests. */
    val deviceId: String,
    val name: String,
    val route: PeerRoute
) {
    /** Reached over Bluetooth or Wi-Fi Direct (NearbyLink) rather than a shared Wi-Fi network. */
    val isNearby: Boolean get() = route is PeerRoute.Nearby
}

private const val SERVICE_PREFIX = "Paperclip_"

/** Another phone offering to share one of its folders with this one. */
data class FolderInvite(
    val shareId: String,
    val folderName: String,
    val fromDeviceId: String,
    val fromName: String,
    val secret: String,
    val port: Int,
    /** Filled in from the connection, not trusted from the body. */
    val ip: String = ""
)

/** A pairing request or its answer (POST /pair/request): who it is and its public key. */
data class PairingMessage(val deviceId: String, val name: String, val publicKey: String)

/** A pairing waiting for the user to compare [code] on the two phones. */
data class PendingPairing(
    val deviceId: String,
    val name: String,
    val code: String,
    val secret: String,
    /** Started here (true) or by the other device. */
    val outgoing: Boolean
)

/** The rows of a shared folder, sent to a partner: [rootFolderId] is the shared folder among [folders]. */
data class SharedFolderPayload(
    val rootFolderId: Long,
    val folders: List<Folder>,
    val tags: List<Tag>,
    val items: List<ArchiveItem>,
    val crossRefs: List<ItemTagCrossRef>,
    val contents: List<ItemContent>?,
    /** Items deleted for good that were in the folder; null from a peer with an older version. */
    val deletedItems: List<DeletedItem>? = null
)

/** Database snapshot exchanged by peers. Media files are fetched separately via GET /media/<name>. */
data class SyncPayload(
    val deviceId: String,
    val port: Int,
    val folders: List<Folder>,
    val tags: List<Tag>,
    val items: List<ArchiveItem>,
    val crossRefs: List<ItemTagCrossRef>,
    /** Offline copies and extracted text; null from a peer with an older version of the app. */
    val contents: List<ItemContent>? = null,
    /** Items deleted for good (DeletedItems); null from a peer with an older version of the app. */
    val deletedItems: List<DeletedItem>? = null
)

/**
 * Local-network sync without a server. Each device runs a minimal HTTP server on a random port,
 * advertised over NSD. A sync pulls the peer's payload (GET /sync), merges it, then pushes the
 * local payload (POST /sync) so the peer merges too.
 *
 * The whole archive goes only to the user's own devices, paired once (TrustedDevices, POST
 * /pair/request): /sync and /media requests are signed with the key agreed then, others refused.
 *
 * Shared folders (SharedFolders) use the same server with other people's phones: an invitation
 * (POST /share/invite) agrees on a secret, then GET and POST /share/<id> exchange only that
 * folder, signed with it. Those partners are refused the whole-archive /sync.
 *
 * With no shared network, paired devices still find each other through Nearby Connections
 * (NearbyLink, Bluetooth and Wi-Fi Direct): the same signed requests travel there instead of a
 * socket. Only for paired devices: pairing and shared folders need the Wi-Fi.
 *
 * One instance per process ([get]): the sync screen and the automatic sync (AutoSync) share the
 * server, each holding it with [startP2P] and letting it go with [stopP2P].
 */
class P2PSyncManager private constructor(
    private val context: Context,
    private val database: PaperclipDatabase
) {
    private val gson = Gson()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val mediaDir: File get() = FileStorageManager.mediaDir(context)

    /** The name the user gave this device ("Galaxy S23 di Anna"), shown to the others. */
    val deviceName: String = ShareSelection.deviceName(context)
    // Kept across launches: a new id each time made this device's leftover registrations look
    // like other devices, here and in the peers' lists
    // Built from the model, not the name: renaming the device must not undo its pairings and shares
    val deviceId: String = Build.MODEL + "_" + stableIdSuffix(context)
    private var localPort: Int = 0

    /** Holders of the running server (screens, AutoSync): it stops when the last one lets go. */
    private var users = 0

    /**
     * Fingerprint of the archive right after the last exchange with a paired device: AutoSync
     * compares it to tell the user's own changes from those a sync just brought in.
     */
    @Volatile var lastSyncedFingerprint: Long? = null
        private set

    /** Told when a paired device of the user shows up on the network (AutoSync). */
    @Volatile var onTrustedPeerFound: ((PeerDevice) -> Unit)? = null

    /** Identity of the running P2P session; null when stopped. A start that loses the race with a stop gives up. */
    @Volatile private var session: Any? = null

    private var serverSocket: ServerSocket? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    // Many Wi-Fi drivers (e.g. on Android 12 phones) drop incoming multicast unless an app holds
    // this lock: the device is still seen by others but never receives their mDNS answers
    private val multicastLock: WifiManager.MulticastLock =
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createMulticastLock("paperclip-p2p")
            .apply { setReferenceCounted(false) }

    // Before Android 14 the system resolves one service at a time: a resolve started while another
    // is running fails with FAILURE_ALREADY_ACTIVE, so found services are resolved in turn
    private val pendingResolves = ArrayDeque<NsdServiceInfo>()
    private var isResolving = false

    /** Devices found on the local network (NSD). */
    private val lanPeers = MutableStateFlow<List<PeerDevice>>(emptyList())

    private val _isServerRunning = MutableStateFlow(false)
    val isServerRunning: StateFlow<Boolean> = _isServerRunning

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing

    private val _statusMessage = MutableStateFlow("P2P Non Attivo")
    val statusMessage: StateFlow<String> = _statusMessage

    private val _localIpAddress = MutableStateFlow<String?>(null)
    val localIpAddress: StateFlow<String?> = _localIpAddress

    private val sharedFolders = SharedFolders.get(context)
    private val trustedDevices = TrustedDevices.get(context)
    private val merger = ArchiveMerger(database)
    private val deletedItems = DeletedItems.get(context)

    private val nearby = NearbyLink(
        context,
        localName = deviceId,
        accepts = { trustedDevices.byId(it) != null },
        onFound = { endpoint ->
            // Also when it is listed on the Wi-Fi: that entry may be stale (NSD doesn't always
            // report a device gone), and syncNow falls back to Nearby. Not twice in a row, though
            val recent = lastSyncAt[endpoint.deviceId]?.let { System.currentTimeMillis() - it < RECENT_SYNC_MS } == true
            if (!recent) onTrustedPeerFound?.invoke(lanPeers.value.firstOrNull { it.deviceId == endpoint.deviceId } ?: nearbyPeer(endpoint))
        },
        serve = { input, output, endpointId -> serve(input.buffered(), output, peerIp = null) { PeerRoute.Nearby(endpointId) } }
    )

    /** The Windows app, with no shared network: it connects, the media it brings are fetched back the same way. */
    private val bluetooth = BluetoothLink(context) { input, output, address ->
        serve(input, output, peerIp = null) { PeerRoute.Bluetooth(address) }
    }

    /** When each paired device last synced with this one, by device id. */
    private val lastSyncAt = ConcurrentHashMap<String, Long>()

    /** Whether paired devices are also looked for with no shared network (setting of AutoSync). */
    @Volatile private var nearbyEnabled = true

    /** Devices in reach: on the local network, and paired ones through Nearby unless also on the network, which is faster. */
    val discoveredPeers: StateFlow<List<PeerDevice>> = combine(lanPeers, nearby.peers) { lan, near ->
        lan + near.filter { endpoint -> lan.none { it.deviceId == endpoint.deviceId } }.map(::nearbyPeer)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun nearbyPeer(endpoint: NearbyLink.Endpoint) = PeerDevice(
        id = "nearby:${endpoint.endpointId}",
        deviceId = endpoint.deviceId,
        name = trustedDevices.byId(endpoint.deviceId)?.name ?: endpoint.deviceId,
        route = PeerRoute.Nearby(endpoint.endpointId)
    )

    private val _pendingPairing = MutableStateFlow<PendingPairing?>(null)
    val pendingPairing: StateFlow<PendingPairing?> = _pendingPairing

    /** Invitations received while P2P runs, waiting for the user's answer. */
    private val _incomingInvites = MutableStateFlow<List<FolderInvite>>(emptyList())
    val incomingInvites: StateFlow<List<FolderInvite>> = _incomingInvites

    /** Partners already synced in this session: shared folders sync once, when the partner shows up. */
    private val autoSynced = mutableSetOf<String>()

    fun startP2P() {
        val current = Any()
        synchronized(this) {
            users++
            if (session != null) return
            session = current
        }
        _localIpAddress.value = getLocalIpAddress()
        multicastLock.acquire()

        scope.launch {
            try {
                val socket = ServerSocket(0)
                synchronized(this@P2PSyncManager) {
                    // Stopped while the socket was opening: registering now would leave an
                    // orphan NSD service that nothing unregisters
                    if (session !== current) {
                        socket.close()
                        return@launch
                    }
                    serverSocket = socket
                    localPort = socket.localPort
                    _isServerRunning.value = true
                    _statusMessage.value = "In ascolto sulla rete Wi-Fi locale (porta $localPort)..."
                    registerNsdService(localPort)
                    startNsdDiscovery()
                }
                launch {
                    while (session === current) {
                        runCatching { refreshHotspotMdns() }
                        // Bluetooth may have been turned on (or back on) since
                        if (!bluetooth.isRunning) refreshNearby()
                        delay(HOTSPOT_CHECK_MS)
                    }
                }
                while (session === current) {
                    val client = socket.accept()
                    launch { handleClient(client) }
                }
            } catch (e: Exception) {
                // accept() throws once stopP2P() closes the socket
                if (session === current) {
                    _statusMessage.value = "Errore durante l'avvio P2P: ${e.localizedMessage}"
                }
            }
        }
        refreshNearby()
    }

    fun setNearbyEnabled(enabled: Boolean) {
        nearbyEnabled = enabled
        refreshNearby()
    }

    /**
     * Runs Nearby and the Bluetooth server while P2P runs, if they are enabled and allowed and
     * there are paired devices to look for. Called again when one of those changes (a pairing,
     * the permission granted).
     */
    @Synchronized
    fun refreshNearby() {
        val wanted = session != null && nearbyEnabled && trustedDevices.devices.value.isNotEmpty()
        if (wanted && NearbyLink.permissionsGranted(context)) nearby.start() else nearby.stop()
        if (wanted) bluetooth.start() else bluetooth.stop()
    }

    @Synchronized
    fun stopP2P() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        session = null
        _isServerRunning.value = false
        runCatching { registrationListener?.let { nsdManager.unregisterService(it) } }
        runCatching { discoveryListener?.let { nsdManager.stopServiceDiscovery(it) } }
        runCatching { serverSocket?.close() }
        scope.launch { hotspotMdns.stop() }
        runCatching { if (multicastLock.isHeld) multicastLock.release() }
        registrationListener = null
        discoveryListener = null
        serverSocket = null
        synchronized(pendingResolves) {
            pendingResolves.clear()
            isResolving = false
        }
        nearby.stop()
        bluetooth.stop()
        lanPeers.value = emptyList()
        _incomingInvites.value = emptyList()
        _pendingPairing.value = null
        synchronized(autoSynced) { autoSynced.clear() }
        _statusMessage.value = "P2P Disattivato"
    }

    /** Syncs the whole archive with [peer], one of the user's paired devices (TrustedDevices). */
    fun syncWithPeer(peer: PeerDevice) {
        scope.launch { syncNow(peer) }
    }

    /** Serializes syncs: the screen's button and AutoSync may ask at the same time. */
    private val syncMutex = Mutex()

    /** [syncWithPeer], waiting for it; false if it failed or [peer] is not paired. */
    // On IO whatever the caller: from the feed's button it runs on the main thread, where the
    // sockets throw NetworkOnMainThreadException
    suspend fun syncNow(peer: PeerDevice): Boolean = withContext(Dispatchers.IO) {
        val trusted = trustedDevices.byId(peer.deviceId) ?: return@withContext false
        syncMutex.withLock {
            _isSyncing.value = true
            _statusMessage.value = "Sincronizzazione in corso con ${peer.name}..."
            try {
                val routes = routesTo(peer)
                for ((index, route) in routes.withIndex()) {
                    try {
                        syncVia(peer, route, trusted.secret)
                        break
                    } catch (e: IOException) {
                        // A device that left the Wi-Fi is not always reported gone by NSD: its
                        // old address no longer answers, but it may be in reach through Nearby
                        if (index == routes.lastIndex || e.message == NOT_PAIRED_MESSAGE) throw e
                        Log.i("P2PSync", "${peer.name} not reachable at $route, trying ${routes[index + 1]}: ${e.message}")
                        if (route is PeerRoute.Lan) lanPeers.update { peers -> peers.filterNot { it.id == peer.id } }
                    }
                }
                lastSyncedFingerprint = archiveFingerprint()
                lastSyncAt[peer.deviceId] = System.currentTimeMillis()
                _statusMessage.value = "Sincronizzazione completata con successo con ${peer.name}!"
                true
            } catch (e: Exception) {
                Log.w("P2PSync", "Sync with ${peer.name} failed", e)
                _statusMessage.value = "Errore di sincronizzazione: ${e.localizedMessage ?: e.javaClass.simpleName}"
                false
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /** Where [peer] may be reached: where it was found, then through Nearby if it's in reach there too. */
    private fun routesTo(peer: PeerDevice): List<PeerRoute> {
        val viaNearby = nearby.peers.value.firstOrNull { it.deviceId == peer.deviceId }?.let { PeerRoute.Nearby(it.endpointId) }
        // Off the Wi-Fi, an address found there can't answer
        val viaLan = peer.route.takeIf { it !is PeerRoute.Lan || localWifiAddress() != null }
        return listOfNotNull(viaLan, viaNearby).distinct().ifEmpty { listOf(peer.route) }
    }

    /** Pulls [peer]'s archive, merges it, then pushes this one, all through [route]. */
    private suspend fun syncVia(peer: PeerDevice, route: PeerRoute, secret: String) {
        val remotePayload = exchange(route, "GET /sync", headers = signedHeaders(secret, "GET", "/sync")) { head, input ->
            if (head.status == 403) throw IOException(NOT_PAIRED_MESSAGE)
            if (!head.isOk) throw IOException(head.firstLine)
            gson.fromJson(input.readBody(head.contentLength), SyncPayload::class.java)
        }
        _statusMessage.value = "Ricezione ed elaborazione dati da ${peer.name}..."
        mergePayload(remotePayload, route, secret)

        val localJson = gson.toJson(buildLocalPayload()).toByteArray(Charsets.UTF_8)
        exchange(route, "POST /sync", localJson, signedHeaders(secret, "POST", "/sync")) { head, _ ->
            if (head.status == 403) throw IOException(NOT_PAIRED_MESSAGE)
            if (!head.isOk) throw IOException(head.firstLine)
        }
    }

    /**
     * Changes whenever an item, folder or tag is added, edited or deleted here: what a sync
     * would carry. Ids are local, so it only compares states of this archive.
     */
    suspend fun archiveFingerprint(): Long {
        var hash = 17L
        database.archiveDao().getAllItems().sortedBy { it.id }.forEach { item ->
            hash = hash * 31 + item.id
            hash = hash * 31 + item.updatedAt
            hash = hash * 31 + (item.deletedAt ?: 0L)
        }
        database.folderDao().getAllFolders().forEach { hash = hash * 31 + it.hashCode() }
        database.tagDao().getAllTags().forEach { hash = hash * 31 + it.hashCode() }
        hash = hash * 31 + database.archiveDao().getAllCrossRefs().sortedWith(compareBy({ it.itemId }, { it.tagId })).hashCode()
        return hash
    }

    // region NSD

    private fun registerNsdService(port: Int) {
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "Paperclip_$deviceId"
            serviceType = SERVICE_TYPE
            setPort(port)
            // The readable name travels in the TXT record: the service name must stay the stable id
            setAttribute(ATTRIBUTE_NAME, deviceName.take(MAX_NAME_LENGTH))
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private fun startNsdDiscovery() {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                _statusMessage.value = "Ricerca dispositivi Paperclip in corso..."
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceName.contains(deviceId)) return
                // Found again, already listed: resolved anyway, it may have restarted on another port
                synchronized(pendingResolves) {
                    if (pendingResolves.none { it.serviceName == service.serviceName }) pendingResolves.addLast(service)
                }
                resolveNext()
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                lanPeers.update { peers -> peers.filterNot { it.id == service.serviceName } }
            }

            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager.stopServiceDiscovery(this) }
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager.stopServiceDiscovery(this) }
            }
        }
        discoveryListener = listener
        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    /** Resolves the next queued service, unless a resolve is already running. */
    private fun resolveNext() {
        val service = synchronized(pendingResolves) {
            if (isResolving) return
            pendingResolves.removeFirstOrNull()?.also { isResolving = true }
        } ?: return

        fun done() {
            synchronized(pendingResolves) { isResolving = false }
            resolveNext()
        }

        @Suppress("DEPRECATION") // replacement (registerServiceInfoCallback) is API 34+
        nsdManager.resolveService(service, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = done()

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                val ip = serviceInfo.host?.hostAddress
                if (ip != null) {
                    onLanPeerResolved(
                        serviceInfo.serviceName, ip, serviceInfo.port,
                        serviceInfo.attributes[ATTRIBUTE_NAME]?.toString(Charsets.UTF_8)
                    )
                }
                done()
            }
        })
    }

    /**
     * A device found on the local network, by NSD or on this phone's hotspot ([HotspotMdns]):
     * listed, renamed where it was saved under another name, and synced when it should be.
     */
    private fun onLanPeerResolved(serviceName: String, ip: String, port: Int, announcedName: String?) {
        // Also skips this device's own registrations left by an older app version
        if (ip == _localIpAddress.value || ip == hotspotMdns.address || serviceName.contains(deviceId)) return
        val id = serviceName.removePrefix(SERVICE_PREFIX)
        val peer = PeerDevice(
            id = serviceName,
            deviceId = id,
            // Its name; from an older version, the one given at pairing, or the bare id
            name = announcedName?.takeIf { it.isNotBlank() }
                ?: trustedDevices.byId(id)?.name
                ?: id,
            route = PeerRoute.Lan(ip, port)
        )
        lanPeers.update { peers ->
            peers.filterNot { it.id == peer.id } + peer
        }
        // Saved under an older name (the model, before names were announced, or renamed since)
        if (peer.name != id) {
            trustedDevices.byId(id)?.takeIf { it.name != peer.name }?.let { trustedDevices.add(it.copy(name = peer.name)) }
            sharedFolders.renamePartner(id, peer.name)
        }
        // Someone a folder is shared with: their screen is open too, sync it now
        if (peer.deviceId in sharedFolders.partnerIds() && synchronized(autoSynced) { autoSynced.add(peer.deviceId) }) {
            syncSharedFolders(peer)
        }
        if (trustedDevices.byId(peer.deviceId) != null) onTrustedPeerFound?.invoke(peer)
    }

    /** NSD leaves out this phone's own hotspot: mDNS runs there too while P2P runs (see [HotspotMdns]). */
    private val hotspotMdns = HotspotMdns(
        onResolved = { serviceName, ip, port, name -> onLanPeerResolved(serviceName, ip, port, name) },
        onLost = { serviceName -> lanPeers.update { peers -> peers.filterNot { it.id == serviceName } } }
    )

    /** Starts [hotspotMdns] when the hotspot is on, stops it when off. Blocking. */
    private fun refreshHotspotMdns() {
        val hotspot = HotspotMdns.hotspotAddress()
        if (session == null || hotspot == null) {
            hotspotMdns.stop()
            return
        }
        hotspotMdns.start(hotspot, SERVICE_PREFIX + deviceId, localPort, deviceName.take(MAX_NAME_LENGTH), deviceId)
    }

    // endregion

    // region HTTP server

    private suspend fun handleClient(socket: Socket): Unit = socket.use {
        try {
            socket.soTimeout = TIMEOUT_MS
            val peerIp = socket.inetAddress?.hostAddress
            serve(socket.getInputStream().buffered(), socket.getOutputStream().buffered(), peerIp) { port ->
                if (peerIp != null && port != null) PeerRoute.Lan(peerIp, port) else null
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Answers one request, from a socket or a Nearby endpoint. [peerIp]: the sender's address on
     * the network, null through Nearby. [routeBack]: how to reach the sender's own server, for
     * the media its payload brings, given the port it says it listens on.
     */
    private suspend fun serve(input: InputStream, output: OutputStream, peerIp: String?, routeBack: (port: Int?) -> PeerRoute?) {
        val head = input.readHttpHead() ?: return
        val parts = head.firstLine.split(" ")
        val method = parts.getOrNull(0)
        val path = parts.getOrNull(1).orEmpty()

        // The whole archive (and any file) only to a paired device of the user, with a valid
        // signature; the people folders are shared with get those folders only
        val trusted = trustedDevices.byId(head.headers[HEADER_DEVICE])
            ?.takeIf { head.isSignedBy(it.secret, it.deviceId, method.orEmpty(), path) }

        when {
            path == "/sync" && trusted == null -> {
                output.writeHttpHead(STATUS_FORBIDDEN, 0)
                output.flush()
            }
            method == "GET" && path == "/sync" -> {
                val body = gson.toJson(buildLocalPayload()).toByteArray(Charsets.UTF_8)
                output.writeHttpHead(STATUS_OK, body.size.toLong())
                output.write(body)
                output.flush()
            }
            method == "POST" && path == "/sync" -> {
                val payload = gson.fromJson(input.readBody(head.contentLength), SyncPayload::class.java)
                output.writeHttpHead(STATUS_OK, 0)
                output.flush()
                val route = payload?.let { routeBack(it.port) }
                if (payload != null && route != null && trusted != null) {
                    mergePayload(payload, route, trusted.secret)
                    // What just arrived is not a change of this device to send back
                    lastSyncedFingerprint = archiveFingerprint()
                }
            }
            method == "POST" && path == "/pair/request" -> {
                val request = runCatching {
                    gson.fromJson(input.readBody(head.contentLength), PairingMessage::class.java)
                }.getOrNull()
                val response = request?.takeIf { it.deviceId == head.headers[HEADER_DEVICE] }?.let(::answerPairing)
                if (response == null) {
                    output.writeHttpHead(STATUS_FORBIDDEN, 0)
                } else {
                    val body = gson.toJson(response).toByteArray(Charsets.UTF_8)
                    output.writeHttpHead(STATUS_OK, body.size.toLong())
                    output.write(body)
                }
                output.flush()
            }
            method == "POST" && path == "/share/invite" -> {
                val invite = runCatching {
                    gson.fromJson(input.readBody(head.contentLength), FolderInvite::class.java)
                }.getOrNull()
                val valid = invite != null && peerIp != null && invite.fromDeviceId == head.headers[HEADER_DEVICE]
                output.writeHttpHead(if (valid) STATUS_OK else STATUS_FORBIDDEN, 0)
                output.flush()
                if (valid) {
                    // Already accepted (invited again): nothing to ask
                    if (sharedFolders.byId(invite.shareId) == null) {
                        _incomingInvites.update { list -> list.filterNot { it.shareId == invite.shareId } + invite.copy(ip = peerIp) }
                    }
                }
            }
            path.startsWith("/share/") -> {
                val signed = head.signedPartner(path.removePrefix("/share/"), method.orEmpty(), path)
                when {
                    signed == null -> {
                        output.writeHttpHead(STATUS_FORBIDDEN, 0)
                        output.flush()
                    }
                    method == "GET" -> {
                        val body = gson.toJson(sharedPayload(signed.first)).toByteArray(Charsets.UTF_8)
                        output.writeHttpHead(STATUS_OK, body.size.toLong())
                        output.write(body)
                        output.flush()
                    }
                    method == "POST" -> {
                        val payload = gson.fromJson(input.readBody(head.contentLength), SharedFolderPayload::class.java)
                        output.writeHttpHead(STATUS_OK, 0)
                        output.flush()
                        val (share, partner) = signed
                        // Where its own server listens, to download the media it brings
                        val route = routeBack(head.headers[HEADER_PORT]?.toIntOrNull())
                        if (payload != null && route != null) {
                            mergeShared(share, partner, payload, route)
                            sharedFolders.markSynced(share.id, partner.deviceId)
                        }
                    }
                }
            }
            method == "GET" && path.startsWith("/media/") -> {
                // Serve only from mediaDir, by bare file name (no path traversal)
                val name = path.substringAfterLast('/')
                val file = File(mediaDir, name).takeIf { it.isFile }
                // A paired device gets any file, a partner only those of the folder shared with them
                val allowed = trusted != null || head.headers[HEADER_SHARE]?.let { shareId ->
                    head.signedPartner(shareId, "GET", path)?.let { (share, _) -> sharedMediaNames(share).contains(name) }
                } == true
                if (file == null || !allowed) {
                    output.writeHttpHead(if (allowed) STATUS_NOT_FOUND else STATUS_FORBIDDEN, 0)
                } else {
                    output.writeHttpHead(STATUS_OK, file.length())
                    file.inputStream().use { it.copyTo(output) }
                }
                output.flush()
            }
            else -> {
                output.writeHttpHead(STATUS_NOT_FOUND, 0)
                output.flush()
            }
        }
    }

    // endregion

    // region Payload & merge

    private suspend fun buildLocalPayload() = SyncPayload(
        deviceId = deviceId,
        port = localPort,
        folders = database.folderDao().getAllFolders(),
        tags = database.tagDao().getAllTags(),
        items = database.archiveDao().getAllItems(),
        crossRefs = database.archiveDao().getAllCrossRefs(),
        contents = database.itemContentDao().getAllIndexed(),
        deletedItems = deletedItems.all()
    )

    /**
     * Merges a peer's snapshot (ArchiveMerger): items by (title, createdAt), the most recently
     * updated version wins; folders by path, tags by name.
     */
    // First the peer's deletions, then its items but those deleted here
    private suspend fun mergePayload(payload: SyncPayload, route: PeerRoute, secret: String) {
        applyRemoteDeletions(payload.deletedItems.orEmpty())
        val rows = ArchiveRows(payload.folders, payload.tags, withoutDeleted(payload.items), payload.crossRefs, payload.contents)
        merger.merge(rows, ArchiveMerger.FolderPlacement.ByPath) { path ->
            localizeMedia(path, route, signedHeaders(secret, "GET", "/media/${path?.substringAfterLast('/')}"))
        }
    }

    /**
     * Deletes the items a peer deleted for good, unless changed here since (only those in
     * [allowedItemIds], if given), and remembers the deletions to pass them on.
     */
    private suspend fun applyRemoteDeletions(deleted: List<DeletedItem>, allowedItemIds: Set<Long>? = null) {
        // From another device, a field may be missing whatever Kotlin says
        @Suppress("SENSELESS_COMPARISON")
        val valid = deleted.filter { it.title != null && it.itemType != null }
        if (valid.isEmpty()) return
        val candidates = database.archiveDao().getAllItems().filter { allowedItemIds == null || it.id in allowedItemIds }
        val matcher = ItemMatcher(candidates, valid.map { it.identity }) { it.identity }
        val toDelete = valid.mapNotNull { entry -> matcher.match(entry.identity)?.takeIf { it.updatedAt <= entry.deletedAt } }
            .distinctBy { it.id }
        if (toDelete.isNotEmpty()) {
            database.archiveDao().deleteItems(toDelete)
            val reminders = ReminderScheduler(context)
            toDelete.forEach { reminders.cancel(it.id) }
            toDelete.filter { it.itemType in MEDIA_TYPES }.forEach { FileStorageManager(context).deleteFile(it.contentUrl) }
            Log.i("P2PSync", "Deleted ${toDelete.size} items deleted on another device")
        }
        deletedItems.record(valid)
    }

    /** [items] without those deleted here after their last change: they must not come back. */
    private fun withoutDeleted(items: List<ArchiveItem>): List<ArchiveItem> {
        val deleted = deletedItems.all()
        if (deleted.isEmpty()) return items
        val matcher = ItemMatcher(deleted, items.map { it.identity }) { it.identity }
        return items.filter { item -> matcher.match(item.identity)?.let { item.updatedAt > it.deletedAt } ?: true }
    }

    /** Maps a peer's media path to the local media folder, downloading the file if missing. */
    private fun localizeMedia(path: String?, route: PeerRoute, headers: Map<String, String>): String? {
        if (path.isNullOrBlank() || path.startsWith("http://") || path.startsWith("https://")) return path
        val fileName = path.substringAfterLast('/')
        val localFile = File(mediaDir, fileName)
        if (!(localFile.isFile && localFile.length() > 0)) {
            downloadMedia(route, fileName, localFile, headers)
        }
        return localFile.absolutePath
    }

    private fun downloadMedia(route: PeerRoute, fileName: String, destFile: File, headers: Map<String, String>) {
        val tempFile = File(destFile.parentFile, "${destFile.name}.part")
        try {
            exchange(route, "GET /media/$fileName", headers = headers) { head, input ->
                if (!head.isOk) return@exchange
                tempFile.outputStream().use { out -> input.copyExactly(out, head.contentLength) }
                tempFile.renameTo(destFile)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            tempFile.delete()
        }
    }

    // endregion

    // region Shared folders

    /**
     * Offers the folder [folderId] to [peer]: it is stored as a partner of the share at once,
     * and synced once the other side accepts.
     */
    fun invite(peer: PeerDevice, folderId: Long, folderName: String) {
        scope.launch {
            val secret = SharedFolders.newSecret()
            val shareId = sharedFolders.addPartner(folderId, SharedFolders.Partner(peer.deviceId, peer.name, secret))
            val invite = FolderInvite(shareId, folderName, deviceId, ShareSelection.deviceName(context), secret, localPort)
            try {
                exchange(peer.route, "POST /share/invite", gson.toJson(invite).toByteArray(Charsets.UTF_8)) { head, _ ->
                    if (!head.isOk) throw IOException(head.firstLine)
                }
                _statusMessage.value = "Invito inviato a ${peer.name}: deve accettarlo sul suo telefono"
            } catch (e: Exception) {
                sharedFolders.removePartner(shareId, peer.deviceId)
                _statusMessage.value = "Invito non inviato: ${e.localizedMessage}"
            }
        }
    }

    /** Accepts [invite]: a new folder here becomes the shared one, filled by a first sync. */
    fun acceptInvite(invite: FolderInvite) {
        _incomingInvites.update { list -> list.filterNot { it.shareId == invite.shareId } }
        scope.launch {
            val existing = database.folderDao().getAllFolders().filter { it.parentId == null }.map { it.name }.toSet()
            val name = if (invite.folderName !in existing) invite.folderName else "${invite.folderName} (${invite.fromName})"
            val folderId = database.folderDao().insertFolder(Folder(name = name))
            sharedFolders.addPartner(folderId, SharedFolders.Partner(invite.fromDeviceId, invite.fromName, invite.secret), invite.shareId)
            val share = sharedFolders.byId(invite.shareId) ?: return@launch
            val partner = share.partners.first { it.deviceId == invite.fromDeviceId }
            syncShare(share, partner, PeerRoute.Lan(invite.ip, invite.port))
        }
    }

    fun declineInvite(invite: FolderInvite) {
        _incomingInvites.update { list -> list.filterNot { it.shareId == invite.shareId } }
    }

    /** Syncs every folder shared with [peer]. */
    fun syncSharedFolders(peer: PeerDevice) {
        scope.launch {
            sharedFolders.shares.value.forEach { share ->
                share.partners.firstOrNull { it.deviceId == peer.deviceId }?.let { syncShare(share, it, peer.route) }
            }
        }
    }

    private suspend fun syncShare(share: SharedFolders.Share, partner: SharedFolders.Partner, route: PeerRoute) {
        val folderName = database.folderDao().getAllFolders().firstOrNull { it.id == share.folderId }?.name ?: return
        _isSyncing.value = true
        _statusMessage.value = "Sincronizzazione di \"$folderName\" con ${partner.name}..."
        try {
            val path = "/share/${share.id}"
            val remote = exchange(route, "GET $path", headers = signedHeaders(partner.secret, "GET", path)) { head, input ->
                if (!head.isOk) throw IOException(if (head.status == 403) "${partner.name} non condivide più questa cartella" else head.firstLine)
                gson.fromJson(input.readBody(head.contentLength), SharedFolderPayload::class.java)
            }
            mergeShared(share, partner, remote, route)
            val local = gson.toJson(sharedPayload(share)).toByteArray(Charsets.UTF_8)
            exchange(route, "POST $path", local, signedHeaders(partner.secret, "POST", path)) { head, _ ->
                if (!head.isOk) throw IOException(head.firstLine)
            }
            sharedFolders.markSynced(share.id, partner.deviceId)
            _statusMessage.value = "\"$folderName\" sincronizzata con ${partner.name}"
        } catch (e: Exception) {
            _statusMessage.value = "Cartella \"$folderName\" non sincronizzata: ${e.localizedMessage}"
        } finally {
            _isSyncing.value = false
        }
    }

    /** File names of the media in the shared folder: all a partner may download. */
    private suspend fun sharedMediaNames(share: SharedFolders.Share): Set<String> =
        ShareSelection.ofFolder(database, share.folderId, includeTrashed = true).items
            .flatMap { listOfNotNull(it.contentUrl, it.previewImageUrl) }
            .map { it.substringAfterLast('/') }
            .toSet()

    private suspend fun sharedPayload(share: SharedFolders.Share): SharedFolderPayload {
        val rows = ShareSelection.ofFolder(database, share.folderId, includeTrashed = true)
        // Only the deletions of items that were in the folder: the rest of the archive is not theirs to know
        val folderIds = rows.folders.map { it.id }.toSet()
        val deleted = deletedItems.all().filter { it.folderId in folderIds }
        return SharedFolderPayload(share.folderId, rows.folders, rows.tags, rows.items, rows.crossRefs, rows.contents, deleted)
    }

    private suspend fun mergeShared(
        share: SharedFolders.Share,
        partner: SharedFolders.Partner,
        payload: SharedFolderPayload,
        route: PeerRoute
    ) {
        // Their deletions only touch the items of the shared folder
        val sharedItemIds = ShareSelection.ofFolder(database, share.folderId, includeTrashed = true).items.map { it.id }.toSet()
        applyRemoteDeletions(payload.deletedItems.orEmpty(), sharedItemIds)
        val rows = ArchiveRows(payload.folders, payload.tags, withoutDeleted(payload.items), payload.crossRefs, payload.contents)
        merger.merge(rows, ArchiveMerger.FolderPlacement.IntoFolder(payload.rootFolderId, share.folderId)) { path ->
            val name = path?.substringAfterLast('/')
            localizeMedia(path, route, signedHeaders(partner.secret, "GET", "/media/$name") + (HEADER_SHARE to share.id))
        }
    }

    /** The share [shareId] and its partner that signed this request; null if none did. */
    private fun HttpHead.signedPartner(shareId: String, method: String, path: String): Pair<SharedFolders.Share, SharedFolders.Partner>? {
        val share = sharedFolders.byId(shareId) ?: return null
        val partner = share.partners.firstOrNull { it.deviceId == headers[HEADER_DEVICE] } ?: return null
        return if (isSignedBy(partner.secret, partner.deviceId, method, path)) share to partner else null
    }

    // endregion

    // region Signed requests and pairing

    /**
     * Headers that prove a request comes from this device, holder of [secret] (a paired device's
     * or a shared folder partner's): see [isSignedBy].
     */
    private fun signedHeaders(secret: String, method: String, path: String): Map<String, String> {
        val time = System.currentTimeMillis().toString()
        return mapOf(
            HEADER_TIME to time,
            HEADER_SIGNATURE to SharedFolders.sign(secret, "$method $path $time $deviceId")
        )
    }

    /** Whether the request was signed recently by [senderId] with [secret]. */
    private fun HttpHead.isSignedBy(secret: String, senderId: String, method: String, path: String): Boolean {
        val time = headers[HEADER_TIME]?.toLongOrNull() ?: return false
        if (abs(System.currentTimeMillis() - time) > SIGNATURE_MAX_AGE_MS) return false
        val expected = SharedFolders.sign(secret, "$method $path $time $senderId")
        val given = headers[HEADER_SIGNATURE] ?: return false
        return MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())
    }

    /** Starts pairing with [peer]: both screens then show the same code to confirm. */
    fun requestPairing(peer: PeerDevice) {
        scope.launch {
            try {
                val pairing = TrustedDevices.Pairing()
                val request = PairingMessage(deviceId, ShareSelection.deviceName(context), pairing.publicKey)
                val response = exchange(peer.route, "POST /pair/request", gson.toJson(request).toByteArray(Charsets.UTF_8)) { head, input ->
                    if (!head.isOk) throw IOException(head.firstLine)
                    gson.fromJson(input.readBody(head.contentLength), PairingMessage::class.java)
                }
                if (response.deviceId != peer.deviceId) throw IOException("Risposta da un altro dispositivo")
                val result = pairing.derive(response.publicKey, requesterKey = pairing.publicKey, responderKey = response.publicKey)
                _pendingPairing.value = PendingPairing(peer.deviceId, response.name, result.code, result.secret, outgoing = true)
            } catch (e: Exception) {
                _statusMessage.value = "Associazione non riuscita: ${e.localizedMessage}"
            }
        }
    }

    /** The other side of [requestPairing]: answers with this device's key and shows the code. */
    private fun answerPairing(request: PairingMessage): PairingMessage? = runCatching {
        val pairing = TrustedDevices.Pairing()
        val result = pairing.derive(request.publicKey, requesterKey = request.publicKey, responderKey = pairing.publicKey)
        _pendingPairing.value = PendingPairing(request.deviceId, request.name, result.code, result.secret, outgoing = false)
        PairingMessage(deviceId, ShareSelection.deviceName(context), pairing.publicKey)
    }.getOrNull()

    /** The user saw the same code on both phones. Each side confirms on its own. */
    fun confirmPairing() {
        val pending = _pendingPairing.value ?: return
        trustedDevices.add(TrustedDevices.Device(pending.deviceId, pending.name, pending.secret, System.currentTimeMillis()))
        _pendingPairing.value = null
        _statusMessage.value = "${pending.name} associato: ora potete sincronizzare tutto l'archivio"
        // Now there is a paired device to look for without the Wi-Fi
        refreshNearby()
    }

    fun cancelPairing() {
        _pendingPairing.value = null
    }

    // endregion

    // region Minimal HTTP framing

    /** [headers]: by lowercase name. */
    private class HttpHead(val firstLine: String, val contentLength: Long, val headers: Map<String, String>) {
        // Request lines start with the method, responses with "HTTP/1.1 <code>"
        val status: Int? get() = firstLine.split(" ").getOrNull(1)?.toIntOrNull()
        val isOk: Boolean get() = status == 200
    }

    /**
     * Sends one request on a fresh connection, or through Nearby, and hands the response to
     * [readResponse]. Every request says which device it comes from ([HEADER_DEVICE]).
     */
    private fun <T> exchange(
        route: PeerRoute,
        request: String,
        body: ByteArray = ByteArray(0),
        headers: Map<String, String> = emptyMap(),
        readResponse: (HttpHead, InputStream) -> T
    ): T {
        val allHeaders = headers + (HEADER_DEVICE to deviceId) + (HEADER_PORT to localPort.toString())
        fun response(input: InputStream): T {
            val head = input.readHttpHead() ?: throw IOException("Nessuna risposta dal dispositivo")
            return readResponse(head, input)
        }
        return when (route) {
            // A short connect timeout: an address left over from a Wi-Fi now gone fails fast
            is PeerRoute.Lan -> Socket().use { socket ->
                socket.connect(InetSocketAddress(route.ip, route.port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = TIMEOUT_MS
                val output = socket.getOutputStream().buffered()
                output.writeHttpHead("$request HTTP/1.1", body.size.toLong(), allHeaders)
                output.write(body)
                output.flush()
                response(socket.getInputStream().buffered())
            }
            is PeerRoute.Nearby -> {
                val message = ByteArrayOutputStream().apply {
                    writeHttpHead("$request HTTP/1.1", body.size.toLong(), allHeaders)
                    write(body)
                }.toByteArray()
                nearby.exchange(route.endpointId, message) { input -> response(input.buffered()) }
            }
            is PeerRoute.Bluetooth -> {
                val message = ByteArrayOutputStream().apply {
                    writeHttpHead("$request HTTP/1.1", body.size.toLong(), allHeaders)
                    write(body)
                }.toByteArray()
                bluetooth.exchange(route.address, message) { input -> response(input) }
            }
        }
    }

    private fun OutputStream.writeHttpHead(firstLine: String, contentLength: Long, headers: Map<String, String> = emptyMap()) {
        val extra = headers.entries.joinToString("") { (name, value) -> "$name: $value\r\n" }
        write("$firstLine\r\nContent-Length: $contentLength\r\n$extra\r\n".toByteArray(Charsets.UTF_8))
    }

    private fun InputStream.readHttpHead(): HttpHead? {
        val firstLine = readLine() ?: return null
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine()
            if (line.isNullOrEmpty()) break
            val name = line.substringBefore(':', "").trim().lowercase()
            if (name.isNotEmpty()) headers[name] = line.substringAfter(':').trim()
        }
        return HttpHead(firstLine, headers["content-length"]?.toLongOrNull() ?: 0L, headers)
    }

    /** Reads one CRLF-terminated line byte by byte, so the body that follows stays unread. */
    private fun InputStream.readLine(): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val c = read()
            if (c == -1) return if (bytes.size() == 0) null else bytes.toString(Charsets.UTF_8.name())
            if (c == '\n'.code) return bytes.toString(Charsets.UTF_8.name())
            if (c != '\r'.code) bytes.write(c)
        }
    }

    private fun InputStream.readBody(length: Long): String {
        val bytes = ByteArray(length.toInt())
        DataInputStream(this).readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun InputStream.copyExactly(out: OutputStream, length: Long) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var remaining = length
        while (remaining > 0) {
            val read = read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read == -1) throw IOException("Trasferimento interrotto")
            out.write(buffer, 0, read)
            remaining -= read
        }
    }

    // endregion

    private fun getLocalIpAddress(): String? = localWifiAddress()

    private companion object {
        val MEDIA_TYPES = setOf(ItemType.PHOTO, ItemType.VIDEO, ItemType.AUDIO, ItemType.DRAWING, ItemType.PDF)
        const val SERVICE_TYPE = "_paperclip-sync._tcp"
        /** NSD TXT attribute with the device's readable name. */
        const val ATTRIBUTE_NAME = "name"
        /** TXT values are limited to 255 bytes; a name is much shorter anyway. */
        const val MAX_NAME_LENGTH = 60
        const val TIMEOUT_MS = 60_000
        const val CONNECT_TIMEOUT_MS = 5_000
        /** A device found again through Nearby within this time of a sync is not synced again. */
        const val RECENT_SYNC_MS = 60_000L
        const val STATUS_OK = "HTTP/1.1 200 OK"
        const val STATUS_NOT_FOUND = "HTTP/1.1 404 Not Found"
        const val STATUS_FORBIDDEN = "HTTP/1.1 403 Forbidden"
        const val NOT_PAIRED_MESSAGE = "l'altro dispositivo non ti riconosce: associateli di nuovo"
        // Lowercase: readHttpHead stores names that way
        const val HEADER_DEVICE = "x-paperclip-device"
        /** Port of the sender's own server, where its media can be downloaded. */
        const val HEADER_PORT = "x-paperclip-port"
        const val HEADER_TIME = "x-paperclip-time"
        const val HEADER_SIGNATURE = "x-paperclip-signature"
        /** On a media request of a partner: the share the file belongs to. */
        const val HEADER_SHARE = "x-paperclip-share"
        /** Allowed clock difference between the two phones, and replay window of a signed request. */
        const val SIGNATURE_MAX_AGE_MS = 10 * 60 * 1000L
        /** How often P2P checks whether this phone's hotspot was turned on or off. */
        const val HOTSPOT_CHECK_MS = 15_000L

        /**
         * Random suffix generated once per installation. Kept in noBackupFilesDir: restored onto
         * another phone, a shared id would make the two devices ignore each other as "self".
         */
        fun stableIdSuffix(context: Context): String {
            val file = File(context.noBackupFilesDir, "p2p_device_id")
            runCatching { file.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            return UUID.randomUUID().toString().take(6).also { runCatching { file.writeText(it) } }
        }
    }

    object Instance {
        @Volatile private var instance: P2PSyncManager? = null

        /** The process' only instance: one server, one NSD registration. */
        fun get(context: Context): P2PSyncManager = instance ?: synchronized(this) {
            instance ?: P2PSyncManager(context.applicationContext, PaperclipDatabase.getDatabase(context)).also { instance = it }
        }
    }
}

private val WIFI_INTERFACE_PREFIXES = listOf("wlan", "swlan", "ap")

/**
 * IPv4 of the Wi-Fi interface, including when this device is the hotspot the others connect to
 * (swlan/ap): then it is on no Wi-Fi network as a client, yet on the same local network.
 */
fun localWifiAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback && WIFI_INTERFACE_PREFIXES.any(it.name::startsWith) }
        .flatMap { it.inetAddresses.asSequence() }
        .firstOrNull { it is Inet4Address }
        ?.hostAddress
}.getOrNull()
