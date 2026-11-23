package com.project.paperclip.desktop.sync

import com.google.gson.Gson
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.backup.BackupArchive
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.sync.Http.copyExactly
import com.project.paperclip.desktop.sync.Http.readBody
import com.project.paperclip.desktop.sync.Http.readHead
import com.project.paperclip.desktop.sync.Http.writeHead
import com.project.paperclip.desktop.sync.Protocol.isSignedBy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener

/**
 * A Paperclip device in reach. On the local network by default. [viaScan]: found by
 * [HotspotFinder] (the phone whose hotspot this PC uses), not by mDNS: that phone can't see this
 * PC, so the PC starts every exchange. Its [deviceId] is empty until it is known (pairing, or a
 * signed probe). [bluetoothAddress]: a paired device on no shared network, reached over
 * Bluetooth ([BluetoothLink]); its [ip] and [port] are then unused.
 */
data class Peer(
    val serviceName: String,
    val deviceId: String,
    val name: String,
    val ip: String,
    val port: Int,
    val viaScan: Boolean = false,
    val bluetoothAddress: String? = null,
) {
    val route: Route get() = bluetoothAddress?.let(Route::Bluetooth) ?: Route.Lan(ip, port)
    val viaBluetooth: Boolean get() = bluetoothAddress != null
}

/** Where a device's server answers: an address on the local network, or a Bluetooth address (the phone's PeerRoute). */
sealed interface Route {
    data class Lan(val ip: String, val port: Int) : Route
    data class Bluetooth(val address: String) : Route
}

/** A pairing waiting for the user to compare [code] on the two screens. */
data class PendingPairing(val deviceId: String, val name: String, val code: String, val secret: String, val outgoing: Boolean)

/**
 * The PC as one of the user's devices: the phone's P2P sync (P2PSyncManager) on the local
 * network. A small HTTP server on a random port, advertised over mDNS (jmDNS) like the phone's
 * NSD service; the same pairing, signatures, payload and merge rules. While the app is open it
 * syncs by itself like the phone's "Con l'app aperta" mode: when a paired device shows up (the
 * one with the smaller id starts) and a few seconds after a change made here.
 *
 * With no shared network (campus Wi-Fi that isolates its clients, the phone on mobile data) a
 * paired phone is reached over Bluetooth instead: RFCOMM ([BluetoothLink]) to the phone's own
 * Bluetooth server, the same signed requests. The phone's Nearby Connections needs Google Play
 * services, so it is not used here.
 */
@OptIn(FlowPreview::class)
class DesktopSync(
    private val database: DesktopDatabase,
    private val mediaDir: File,
    dataDir: File,
    private val scope: CoroutineScope,
    private val bluetooth: BluetoothTransport = BluetoothLink,
    /** False in tests of the Bluetooth path: no mDNS nor hotspot scan, the devices only meet over Bluetooth. */
    private val localNetwork: Boolean = true,
) {
    private val gson = Gson()
    val identity = DeviceIdentity(dataDir)
    val trusted = TrustedDeviceStore(dataDir)
    val deletedItems = DeletedItemStore(dataDir)
    private val merger = DesktopMerger(database)
    private val deviceId get() = identity.deviceId

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _pending = MutableStateFlow<PendingPairing?>(null)
    val pendingPairing: StateFlow<PendingPairing?> = _pending.asStateFlow()

    private val _status = MutableStateFlow("Sincronizzazione non attiva")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _address = MutableStateFlow<String?>(null)
    /** This PC's address on the local network, where the phones reach it. */
    val address: StateFlow<String?> = _address.asStateFlow()

    /** When each paired device last synced with this PC. */
    private val _lastSync = MutableStateFlow<Map<String, Long>>(emptyMap())
    val lastSync: StateFlow<Map<String, Long>> = _lastSync.asStateFlow()

    /** Archive fingerprint right after the last exchange: tells this PC's changes from those a sync brought. */
    @Volatile private var lastSyncedFingerprint: Long? = null

    private var server: ServerSocket? = null
    private var jmdns: JmDNS? = null
    private var jobs = mutableListOf<Job>()
    @Volatile var port: Int = 0
        private set
    private val syncMutex = Mutex()
    private val recentAutoSync = ConcurrentHashMap<String, Long>()

    // region Lifecycle

    @Synchronized
    fun start() {
        if (server != null) return
        val socket = ServerSocket(0)
        server = socket
        port = socket.localPort
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
        // The network may change (another Wi-Fi, a cable): advertise on the current address
        if (localNetwork) jobs += scope.launch(Dispatchers.IO) {
            while (isActive) {
                val address = lanAddress()
                val changed = address?.hostAddress != _address.value
                if (changed) restartDiscovery(address)
                runCatching { checkHotspot(force = false, networkChanged = changed) }
                delay(15_000)
            }
        }
        // Bluetooth: the server the phone fetches media from, and the paired devices off the network
        if (bluetooth.isSupported) {
            jobs += scope.launch(Dispatchers.IO) { serveBluetooth() }
            jobs += scope.launch(Dispatchers.IO) {
                delay(BLUETOOTH_FIRST_CHECK_MS)
                while (isActive) {
                    runCatching { checkBluetooth(force = false) }.onFailure { it.printStackTrace() }
                    delay(BLUETOOTH_CHECK_MS)
                }
            }
        }
        // A change made here: send it to the paired devices in reach
        jobs += scope.launch {
            database.invalidationTracker.createFlow("archive_items", "folders", "tags", "item_tag_cross_ref", emitInitialState = false)
                .debounce(CHANGE_DEBOUNCE_MS)
                .collect {
                    val paired = _peers.value.filter { pairedWith(it) != null }
                    if (paired.isEmpty()) return@collect
                    if (archiveFingerprint() == lastSyncedFingerprint) return@collect
                    paired.forEach { syncNow(it) }
                }
        }
        _status.value = "In attesa dei dispositivi sulla rete locale"
    }

    @Synchronized
    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        runCatching { server?.close() }
        server = null
        // Unblocks its accept()
        bluetoothServer?.close()
        bluetoothServer = null
        closeDiscovery()
        _peers.value = emptyList()
        _status.value = "Sincronizzazione non attiva"
    }

    private fun closeDiscovery() {
        val old = jmdns
        jmdns = null
        _address.value = null
        old?.let { runCatching { it.unregisterAllServices(); it.close() } }
    }

    /** (Re)starts mDNS on [address]: advertises this PC and looks for the others. */
    private fun restartDiscovery(address: InetAddress?) {
        closeDiscovery()
        _peers.value = emptyList()
        if (address == null) {
            _status.value = "Nessuna rete locale: collega il PC alla stessa Wi-Fi del telefono"
            return
        }
        val dns = runCatching { JmDNS.create(address, "paperclip-${deviceId.lowercase().filter { it.isLetterOrDigit() || it == '-' }}") }
            .getOrElse {
                _status.value = "Ricerca dispositivi non avviata: ${it.message}"
                return
            }
        jmdns = dns
        _address.value = address.hostAddress
        val info = ServiceInfo.create(
            Protocol.SERVICE_TYPE,
            Protocol.SERVICE_PREFIX + deviceId,
            port,
            0, 0,
            mapOf(Protocol.ATTRIBUTE_NAME to identity.deviceName.take(Protocol.MAX_NAME_LENGTH))
        )
        runCatching { dns.registerService(info) }
        dns.addServiceListener(Protocol.SERVICE_TYPE, object : ServiceListener {
            override fun serviceAdded(event: ServiceEvent) {
                if (deviceId in event.name) return
                dns.requestServiceInfo(event.type, event.name, 5000)
            }

            override fun serviceRemoved(event: ServiceEvent) {
                _peers.update { list -> list.filterNot { it.serviceName == event.name } }
            }

            override fun serviceResolved(event: ServiceEvent) {
                val info = event.info ?: return
                if (deviceId in event.name) return
                val ip = info.inet4Addresses.firstOrNull()?.hostAddress ?: return
                if (ip == _address.value) return
                val id = event.name.removePrefix(Protocol.SERVICE_PREFIX)
                val name = info.getPropertyString(Protocol.ATTRIBUTE_NAME)?.takeIf { it.isNotBlank() }
                    ?: trusted.byId(id)?.name ?: id
                val peer = Peer(event.name, id, name, ip, info.port)
                // Seen over mDNS: the address found by scanning the hotspot, or Bluetooth, are no longer needed
                _peers.update { list ->
                    list.filterNot { it.serviceName == peer.serviceName || (it.viaScan && it.ip == peer.ip) || (it.viaBluetooth && it.deviceId == id) } + peer
                }
                if (name != id) trusted.rename(id, name)
                onPeerFound(peer)
            }
        })
        _status.value = "In attesa dei dispositivi sulla rete locale"
    }

    // region Phone hotspot

    /** The phone found on the hotspot's gateway: its address and port, while it answers. */
    @Volatile private var hotspotPeer: Peer? = null
    @Volatile private var lastHotspotScan = 0L
    @Volatile private var hotspotSeenOnNetwork = false
    private val hotspotMutex = Mutex()

    private val _searchingHotspot = MutableStateFlow(false)
    val searchingHotspot: StateFlow<Boolean> = _searchingHotspot.asStateFlow()

    /** Looks for Paperclip on the phone whose hotspot this PC uses (the "Cerca" button). */
    fun searchHotspot() {
        scope.launch(Dispatchers.IO) { checkHotspot(force = true, networkChanged = false) }
    }

    /**
     * Keeps [hotspotPeer] up to date: checks the known port, and scans the gateway for Paperclip
     * when the network changed, when asked, or when a phone found here before stopped answering
     * (a restarted server has a new port). A gateway already seen over mDNS needs none of this.
     */
    private suspend fun checkHotspot(force: Boolean, networkChanged: Boolean) = hotspotMutex.withLock {
        if (networkChanged) {
            hotspotPeer?.let { old -> _peers.update { list -> list - old } }
            hotspotPeer = null
            hotspotSeenOnNetwork = false
        }
        val local = _address.value ?: return@withLock
        val gateway = HotspotFinder.gatewayOf(local) ?: return@withLock
        if (_peers.value.any { it.ip == gateway && !it.viaScan }) return@withLock
        val known = hotspotPeer
        if (known != null && known.ip == gateway && HotspotFinder.isPaperclip(gateway, known.port, deviceId)) {
            onHotspotPeer(known)
            return@withLock
        }
        known?.let { old -> _peers.update { list -> list - old } }
        hotspotPeer = null
        val now = System.currentTimeMillis()
        val due = force || networkChanged || (hotspotSeenOnNetwork && now - lastHotspotScan > HOTSPOT_RESCAN_MS)
        if (!due) return@withLock
        lastHotspotScan = now
        _searchingHotspot.value = true
        try {
            if (force) _status.value = "Ricerca di Paperclip sul telefono dell'hotspot…"
            val port = HotspotFinder.findPaperclip(gateway, deviceId)
            if (port == null) {
                if (force) _status.value = "Nessun Paperclip sul telefono dell'hotspot: apri la sincronizzazione sul telefono"
                return@withLock
            }
            hotspotSeenOnNetwork = true
            // Which of the paired devices it is: a signed request is answered only by that one
            val device = trusted.devices.value.firstOrNull { identifies(gateway, port, it) }
            val peer = Peer(
                serviceName = "hotspot:$gateway",
                deviceId = device?.deviceId.orEmpty(),
                name = device?.name ?: "Telefono dell'hotspot",
                ip = gateway,
                port = port,
                viaScan = true
            )
            hotspotPeer = peer
            _peers.update { list -> list.filterNot { it.viaScan } + peer }
            _status.value = "Trovato ${peer.name} sull'hotspot"
            onHotspotPeer(peer)
        } finally {
            _searchingHotspot.value = false
        }
    }

    /** Whether [device] is the one answering on [ip]:[port]: it accepts its signature (404, not 403). */
    private fun identifies(ip: String, port: Int, device: TrustedDeviceStore.Device): Boolean = runCatching {
        val path = "/media/paperclip-probe"
        exchange(ip, port, "GET $path", headers = Protocol.signedHeaders(device.secret, deviceId, "GET", path)) { head, _ -> head.status == 404 }
    }.getOrDefault(false)

    /** The hotspot's phone can't reach this PC: the PC syncs with it when found, and then regularly. */
    private fun onHotspotPeer(peer: Peer) {
        if (pairedWith(peer) == null) return
        val last = _lastSync.value[peer.deviceId] ?: 0L
        if (System.currentTimeMillis() - last >= HOTSPOT_SYNC_MS) scope.launch { syncNow(peer) }
    }

    // endregion

    // region Bluetooth

    @Volatile private var bluetoothServer: BluetoothTransport.Server? = null
    @Volatile private var lastBluetoothScan = 0L
    private val bluetoothMutex = Mutex()
    /** Bluetooth address of each paired device found that way, by device id: tried first next time. */
    private val bluetoothAddresses = ConcurrentHashMap<String, String>()

    /** Whether this PC can use Bluetooth at all (Windows' Bluetooth sockets). */
    val bluetoothSupported: Boolean get() = bluetooth.isSupported

    private val _searchingBluetooth = MutableStateFlow(false)
    val searchingBluetooth: StateFlow<Boolean> = _searchingBluetooth.asStateFlow()

    /** Looks at once for the paired devices that aren't on the network (the "Cerca via Bluetooth" button). */
    fun searchBluetooth() {
        scope.launch(Dispatchers.IO) { checkBluetooth(force = true) }
    }

    /**
     * Answers the phone over Bluetooth: after a sync this PC started, the phone downloads from
     * here the media it got. Opened again if Bluetooth was off or turned off meanwhile.
     */
    private suspend fun serveBluetooth() = coroutineScope {
        while (isActive) {
            val listening = bluetooth.listen()
            if (listening == null) {
                delay(BLUETOOTH_CHECK_MS)
                continue
            }
            bluetoothServer = listening
            try {
                while (isActive) {
                    val (streams, address) = listening.accept()
                    launch {
                        streams.use {
                            runCatching {
                                serve(streams.input.buffered(), streams.output, peerIp = null) { Route.Bluetooth(address) }
                                awaitPeerClose(streams.input)
                            }.onFailure { it.printStackTrace() }
                        }
                    }
                }
            } catch (_: IOException) {
                // Closed by stop(), or Bluetooth turned off
            } finally {
                listening.close()
                if (bluetoothServer === listening) bluetoothServer = null
            }
            delay(BLUETOOTH_CHECK_MS)
        }
    }

    /**
     * Waits for the caller to close the connection once it has read the whole answer (or for the
     * receive timeout). Closing first may drop the end of the answer: on Android, closing an
     * RFCOMM socket discards what is still in flight (a 43 KB archive arrived 3.5 KB short).
     */
    private fun awaitPeerClose(input: InputStream) {
        runCatching {
            val buffer = ByteArray(256)
            while (input.read(buffer) >= 0) Unit
        }
    }

    /**
     * The paired devices that aren't on the network, reached over Bluetooth instead: one already
     * found is synced regularly (it can't find this PC by itself), and dropped once it stops
     * answering or shows up on the network. The others are looked for among the devices paired
     * in Windows every [BLUETOOTH_RESCAN_MS], or at once when [force]d.
     */
    private suspend fun checkBluetooth(force: Boolean) = bluetoothMutex.withLock {
        val reachable = _peers.value.filterNot { it.viaBluetooth }.map { it.deviceId }.toSet()
        // Back on the network: faster there
        _peers.update { list -> list.filterNot { it.viaBluetooth && it.deviceId in reachable } }
        val missing = trusted.devices.value.filter { it.deviceId.isNotEmpty() && it.deviceId !in reachable }
        if (missing.isEmpty()) {
            if (force) _status.value = "I dispositivi associati sono già raggiungibili in rete"
            return@withLock
        }

        _peers.value.filter { it.viaBluetooth }.forEach { peer ->
            val last = _lastSync.value[peer.deviceId] ?: 0L
            if (force || System.currentTimeMillis() - last >= BLUETOOTH_SYNC_MS) {
                if (!syncNow(peer)) _peers.update { list -> list - peer }
            }
        }

        val notFound = missing.filter { device -> _peers.value.none { it.viaBluetooth && it.deviceId == device.deviceId } }
        val now = System.currentTimeMillis()
        if (notFound.isEmpty() || (!force && now - lastBluetoothScan < BLUETOOTH_RESCAN_MS)) return@withLock
        lastBluetoothScan = now
        _searchingBluetooth.value = true
        try {
            if (force) _status.value = "Ricerca dei dispositivi associati via Bluetooth…"
            val candidates = bluetooth.pairedDevices().filter { it.mayRunPaperclip }
            // Where each was found last time first: one connection instead of one per paired device
            val ordered = candidates.sortedByDescending { it.address in bluetoothAddresses.values }
            val found = mutableListOf<Peer>()
            for (candidate in ordered) {
                val remaining = notFound.filter { device -> found.none { it.deviceId == device.deviceId } }
                if (remaining.isEmpty()) break
                val known = remaining.firstOrNull { bluetoothAddresses[it.deviceId] == candidate.address }
                val device = identifyOverBluetooth(candidate.address, listOfNotNull(known) + remaining.filter { it !== known }) ?: continue
                bluetoothAddresses[device.deviceId] = candidate.address
                found += Peer(
                    serviceName = "bluetooth:${candidate.address}",
                    deviceId = device.deviceId,
                    name = device.name,
                    ip = "",
                    port = 0,
                    bluetoothAddress = candidate.address
                )
            }
            if (found.isEmpty()) {
                if (force) {
                    _status.value = if (candidates.isEmpty()) "Nessun telefono accoppiato al PC: accoppialo nelle impostazioni Bluetooth di Windows"
                    else "Nessun dispositivo associato raggiungibile via Bluetooth: apri Paperclip sul telefono"
                }
                return@withLock
            }
            _peers.update { list -> list.filterNot { peer -> found.any { it.deviceId == peer.deviceId && peer.viaBluetooth } } + found }
            found.forEach { peer ->
                _status.value = "Trovato ${peer.name} via Bluetooth"
                syncNow(peer)
            }
        } finally {
            _searchingBluetooth.value = false
        }
    }

    /**
     * Which of [devices] answers on the Paperclip service at [address]: the one whose signature
     * it accepts (404 for a missing file, not 403). Null if none, or if nothing answers there
     * (out of reach, Paperclip closed, not a Paperclip device): then the others aren't tried.
     */
    private fun identifyOverBluetooth(address: String, devices: List<TrustedDeviceStore.Device>): TrustedDeviceStore.Device? {
        val path = "/media/paperclip-probe"
        for (device in devices) {
            val accepted = try {
                exchange(Route.Bluetooth(address), "GET $path", headers = Protocol.signedHeaders(device.secret, deviceId, "GET", path)) { head, _ -> head.status == 404 }
            } catch (_: IOException) {
                return null
            }
            if (accepted) return device
        }
        return null
    }

    // endregion

    /** A paired device just showed up: catch up. Only one of the two starts, or they'd sync twice. */
    private fun onPeerFound(peer: Peer) {
        if (trusted.byId(peer.deviceId) == null || deviceId >= peer.deviceId) return
        val now = System.currentTimeMillis()
        val last = recentAutoSync[peer.deviceId]
        if (last != null && now - last < RECENT_SYNC_MS) return
        recentAutoSync[peer.deviceId] = now
        scope.launch { syncNow(peer) }
    }

    // endregion

    // region Sync

    /**
     * The pairing of [peer], if any. Version 1.0.1 saved a phone paired from the hotspot with an
     * empty id: it stands for the hotspot's phone until a sync learns the id and repairs it.
     */
    private fun pairedWith(peer: Peer): TrustedDeviceStore.Device? =
        trusted.byId(peer.deviceId) ?: trusted.byId("").takeIf { peer.viaScan }

    /** Syncs the whole archive with [peer]; false if it failed or [peer] is not paired. */
    suspend fun syncNow(peer: Peer): Boolean = withContext(Dispatchers.IO) {
        var device = pairedWith(peer) ?: return@withContext false
        syncMutex.withLock {
            _syncing.value = true
            _status.value = "Sincronizzazione con ${peer.name}…"
            try {
                val remote = exchange(peer.route, "GET /sync", headers = Protocol.signedHeaders(device.secret, deviceId, "GET", "/sync")) { head, input ->
                    if (head.status == 403) throw IOException(NOT_PAIRED_MESSAGE)
                    if (!head.isOk) throw IOException(head.firstLine)
                    gson.fromJson(input.readBody(head.contentLength), SyncPayload::class.java)
                }
                // The payload says who answered: the id of a pairing saved without one
                if (device.deviceId.isEmpty() && !remote.deviceId.isNullOrBlank()) {
                    trusted.remove("")
                    device = device.copy(deviceId = remote.deviceId)
                    trusted.add(device)
                    hotspotPeer = hotspotPeer?.takeIf { it.ip == peer.ip }?.copy(deviceId = remote.deviceId)
                    _peers.update { list -> list.map { if (it.viaScan && it.ip == peer.ip) it.copy(deviceId = remote.deviceId) else it } }
                }
                _status.value = "Ricezione dei dati da ${peer.name}…"
                mergePayload(remote, mediaRoute(peer.route, remote.port), device.secret)
                val local = gson.toJson(localPayload()).toByteArray(Charsets.UTF_8)
                exchange(peer.route, "POST /sync", local, Protocol.signedHeaders(device.secret, deviceId, "POST", "/sync")) { head, _ ->
                    if (head.status == 403) throw IOException(NOT_PAIRED_MESSAGE)
                    if (!head.isOk) throw IOException(head.firstLine)
                }
                lastSyncedFingerprint = archiveFingerprint()
                _lastSync.update { it + (peer.deviceId to System.currentTimeMillis()) }
                _status.value = "Sincronizzato con ${peer.name}"
                true
            } catch (e: Exception) {
                _status.value = "Sincronizzazione con ${peer.name} non riuscita: ${e.message ?: e.javaClass.simpleName}"
                false
            } finally {
                _syncing.value = false
            }
        }
    }

    /** Syncs with every paired device in reach; returns the message to show. */
    suspend fun syncAll(): String {
        if (trusted.devices.value.isEmpty()) return "Nessun dispositivo associato: associa il telefono da Dispositivi"
        // Those off the network: over Bluetooth, which also syncs the ones it finds
        val reachable = _peers.value.filter { pairedWith(it) != null && !it.viaBluetooth }.map { it.deviceId }.toSet()
        val viaBluetooth = if (bluetooth.isSupported && trusted.devices.value.any { it.deviceId !in reachable }) {
            withContext(Dispatchers.IO) { checkBluetooth(force = true) }
            _peers.value.filter { it.viaBluetooth && pairedWith(it) != null }
        } else {
            emptyList()
        }
        val paired = _peers.value.filter { pairedWith(it) != null && !it.viaBluetooth }
        if (paired.isEmpty()) {
            return if (viaBluetooth.isNotEmpty()) _status.value
            else "Nessun dispositivo associato raggiungibile: apri Paperclip sul telefono, sulla stessa rete o vicino al PC col Bluetooth acceso"
        }
        val failed = paired.filterNot { syncNow(it) }
        return when {
            failed.isEmpty() -> "Sincronizzato con " + paired.joinToString(", ") { it.name }
            failed.size == paired.size -> _status.value
            else -> "Non sincronizzato con " + failed.joinToString(", ") { it.name }
        }
    }

    private suspend fun localPayload() = SyncPayload(
        deviceId = deviceId,
        port = port,
        folders = database.folderDao().getAllFolders(),
        tags = database.tagDao().getAllTags(),
        items = database.archiveDao().getAllItems(),
        crossRefs = database.archiveDao().getAllCrossRefs(),
        contents = database.itemContentDao().getAllIndexed(),
        deletedItems = deletedItems.all()
    )

    /** Where the media of a payload received through [route] are downloaded: its sender's server, on [port] over the network. */
    private fun mediaRoute(route: Route, port: Int): Route = when (route) {
        is Route.Lan -> Route.Lan(route.ip, port)
        is Route.Bluetooth -> route
    }

    /** The peer's deletions first, then its items but those deleted here, then the merge; media from [mediaRoute]. */
    private suspend fun mergePayload(payload: SyncPayload, mediaRoute: Route, secret: String) {
        applyRemoteDeletions(payload.deletedItems.orEmpty())
        val rows = DesktopMerger.Rows(payload.folders.orEmpty(), payload.tags.orEmpty(), withoutDeleted(payload.items.orEmpty()), payload.crossRefs.orEmpty(), payload.contents)
        merger.merge(rows) { path -> localizeMedia(path, mediaRoute, secret) }
    }

    private suspend fun applyRemoteDeletions(deleted: List<DeletedItem>) {
        @Suppress("SENSELESS_COMPARISON")
        val valid = deleted.filter { it.title != null && it.itemType != null }
        if (valid.isEmpty()) return
        val candidates = database.archiveDao().getAllItems()
        val matcher = ItemMatcher(candidates, valid.map { it.identity }) { it.identity }
        val toDelete = valid.mapNotNull { entry -> matcher.match(entry.identity)?.takeIf { it.updatedAt <= entry.deletedAt } }
            .distinctBy { it.id }
        if (toDelete.isNotEmpty()) {
            database.archiveDao().deleteItems(toDelete)
            toDelete.filter { it.itemType in MEDIA_TYPES }.forEach { item ->
                BackupArchive.mediaFileName(item.contentUrl)?.let { File(mediaDir, it).delete() }
            }
        }
        deletedItems.record(valid)
    }

    private fun withoutDeleted(items: List<com.project.paperclip.data.model.ArchiveItem>): List<com.project.paperclip.data.model.ArchiveItem> {
        val deleted = deletedItems.all()
        if (deleted.isEmpty()) return items
        val matcher = ItemMatcher(deleted, items.map { it.identity }) { it.identity }
        return items.filter { item -> matcher.match(item.identity)?.let { item.updatedAt > it.deletedAt } ?: true }
    }

    /** Maps a peer's media path to the local media folder, downloading the file if missing. */
    private fun localizeMedia(path: String?, route: Route, secret: String): String? {
        if (path.isNullOrBlank() || path.startsWith("http://") || path.startsWith("https://")) return path
        val fileName = path.replace('\\', '/').substringAfterLast('/')
        if (fileName.isEmpty()) return path
        val localFile = File(mediaDir, fileName)
        if (!(localFile.isFile && localFile.length() > 0)) {
            val temp = File(mediaDir, "$fileName.part")
            try {
                exchange(route, "GET /media/$fileName", headers = Protocol.signedHeaders(secret, deviceId, "GET", "/media/$fileName")) { head, input ->
                    if (!head.isOk) return@exchange
                    temp.outputStream().use { out -> input.copyExactly(out, head.contentLength) }
                    temp.renameTo(localFile)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                temp.delete()
            }
        }
        // Written with "/": a phone recognizes media paths by "/media/"
        return BackupArchive.localMediaPath(mediaDir, fileName)
    }

    /** Changes whenever an item, folder or tag is added, edited or deleted here (phone: same formula). */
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

    // endregion

    // region Pairing

    /** Starts pairing with [peer]: both screens then show the same code to confirm. */
    fun requestPairing(peer: Peer) {
        scope.launch(Dispatchers.IO) {
            try {
                _status.value = "Associazione con ${peer.name}…"
                val pairing = Pairing()
                val request = PairingMessage(deviceId, identity.deviceName, pairing.publicKey)
                val response = exchange(peer.ip, peer.port, "POST /pair/request", gson.toJson(request).toByteArray(Charsets.UTF_8)) { head, input ->
                    if (!head.isOk) throw IOException(head.firstLine)
                    gson.fromJson(input.readBody(head.contentLength), PairingMessage::class.java)
                }
                // A phone found by scanning its hotspot: its id is learned from this answer
                if (peer.deviceId.isNotEmpty() && response.deviceId != peer.deviceId) throw IOException("Risposta da un altro dispositivo")
                if (peer.viaScan && peer.deviceId.isEmpty()) {
                    val known = peer.copy(deviceId = response.deviceId, name = response.name)
                    hotspotPeer = known
                    _peers.update { list -> list.map { if (it == peer) known else it } }
                }
                val result = pairing.derive(response.publicKey, requesterKey = pairing.publicKey, responderKey = response.publicKey)
                // The id the device gives itself: a phone found on the hotspot had none until now
                _pending.value = PendingPairing(response.deviceId, response.name, result.code, result.secret, outgoing = true)
            } catch (e: Exception) {
                _status.value = "Associazione non riuscita: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** The other side of [requestPairing]: answers with this PC's key and shows the code. */
    private fun answerPairing(request: PairingMessage): PairingMessage? = runCatching {
        val pairing = Pairing()
        val result = pairing.derive(request.publicKey, requesterKey = request.publicKey, responderKey = pairing.publicKey)
        _pending.value = PendingPairing(request.deviceId, request.name, result.code, result.secret, outgoing = false)
        PairingMessage(deviceId, identity.deviceName, pairing.publicKey)
    }.getOrNull()

    /** The user saw the same code on both screens. Each side confirms on its own. */
    fun confirmPairing() {
        val pending = _pending.value ?: return
        trusted.add(TrustedDeviceStore.Device(pending.deviceId, pending.name, pending.secret, System.currentTimeMillis()))
        _pending.value = null
        _status.value = "${pending.name} associato: ora potete sincronizzare tutto l'archivio"
        // Catch up at once, if it is in reach
        _peers.value.firstOrNull { it.deviceId == pending.deviceId }?.let { peer -> scope.launch { syncNow(peer) } }
    }

    fun cancelPairing() {
        _pending.value = null
    }

    fun unpair(deviceId: String) {
        trusted.remove(deviceId)
    }

    // endregion

    // region Server

    private suspend fun handleClient(socket: Socket) = socket.use {
        try {
            socket.soTimeout = Protocol.TIMEOUT_MS
            val peerIp = socket.inetAddress?.hostAddress
            serve(socket.getInputStream().buffered(), socket.getOutputStream().buffered(), peerIp) { port ->
                if (peerIp != null && port != null) Route.Lan(peerIp, port) else null
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Answers one request, from a socket or over Bluetooth. [peerIp]: the sender's address on the
     * network, null over Bluetooth. [routeBack]: how to reach the sender's own server, for the
     * media its payload brings, given the port it says it listens on.
     */
    private suspend fun serve(input: InputStream, output: java.io.OutputStream, peerIp: String?, routeBack: (port: Int?) -> Route?) {
        val head = input.readHead() ?: return
        val parts = head.firstLine.split(" ")
        val method = parts.getOrNull(0).orEmpty()
        val path = parts.getOrNull(1).orEmpty()
        val device = trusted.byId(head.headers[Protocol.HEADER_DEVICE])
            ?.takeIf { head.isSignedBy(it.secret, it.deviceId, method, path) }

        fun respond(status: String, body: ByteArray = ByteArray(0)) {
            output.writeHead(status, body.size.toLong())
            output.write(body)
            output.flush()
        }

        when {
            path == "/sync" && device == null -> respond(Protocol.STATUS_FORBIDDEN)
            method == "GET" && path == "/sync" -> respond(Protocol.STATUS_OK, gson.toJson(localPayload()).toByteArray(Charsets.UTF_8))
            method == "POST" && path == "/sync" -> {
                val payload = gson.fromJson(input.readBody(head.contentLength), SyncPayload::class.java)
                respond(Protocol.STATUS_OK)
                val route = payload?.let { routeBack(it.port) }
                if (payload != null && route != null && device != null) {
                    syncMutex.withLock {
                        _syncing.value = true
                        try {
                            mergePayload(payload, route, device.secret)
                            // What just arrived is not a change of this PC to send back
                            lastSyncedFingerprint = archiveFingerprint()
                            _lastSync.update { it + (device.deviceId to System.currentTimeMillis()) }
                            _status.value = "Sincronizzato con ${device.name}"
                        } finally {
                            _syncing.value = false
                        }
                    }
                }
            }
            method == "POST" && path == "/pair/request" -> {
                val request = runCatching { gson.fromJson(input.readBody(head.contentLength), PairingMessage::class.java) }.getOrNull()
                val response = request?.takeIf { it.deviceId == head.headers[Protocol.HEADER_DEVICE] }?.let(::answerPairing)
                if (response == null) respond(Protocol.STATUS_FORBIDDEN)
                else respond(Protocol.STATUS_OK, gson.toJson(response).toByteArray(Charsets.UTF_8))
            }
            method == "GET" && path.startsWith("/media/") -> {
                // Only from the media folder, by bare file name, and only to a paired device
                val name = path.substringAfterLast('/')
                val file = File(mediaDir, name).takeIf { name.isNotEmpty() && it.isFile }
                when {
                    device == null -> respond(Protocol.STATUS_FORBIDDEN)
                    file == null -> respond(Protocol.STATUS_NOT_FOUND)
                    else -> {
                        output.writeHead(Protocol.STATUS_OK, file.length())
                        file.inputStream().use { it.copyTo(output) }
                        output.flush()
                    }
                }
            }
            // Folders shared with other people are a phone feature
            path.startsWith("/share/") -> respond(Protocol.STATUS_FORBIDDEN)
            else -> respond(Protocol.STATUS_NOT_FOUND)
        }
    }

    /** Sends one request on a fresh connection to [ip]:[port] and hands the response to [readResponse]. */
    private fun <T> exchange(
        ip: String,
        port: Int,
        request: String,
        body: ByteArray = ByteArray(0),
        headers: Map<String, String> = emptyMap(),
        readResponse: (HttpHead, InputStream) -> T
    ): T = exchange(Route.Lan(ip, port), request, body, headers, readResponse)

    /** Sends one request on a fresh connection through [route] and hands the response to [readResponse]. */
    private fun <T> exchange(
        route: Route,
        request: String,
        body: ByteArray = ByteArray(0),
        headers: Map<String, String> = emptyMap(),
        readResponse: (HttpHead, InputStream) -> T
    ): T {
        val allHeaders = headers + (Protocol.HEADER_DEVICE to deviceId) + (Protocol.HEADER_PORT to port().toString())
        fun response(input: InputStream): T {
            val head = input.readHead() ?: throw IOException("Nessuna risposta dal dispositivo")
            return readResponse(head, input)
        }
        return when (route) {
            is Route.Lan -> Socket().use { socket ->
                socket.connect(InetSocketAddress(route.ip, route.port), Protocol.CONNECT_TIMEOUT_MS)
                socket.soTimeout = Protocol.TIMEOUT_MS
                val output = socket.getOutputStream().buffered()
                output.writeHead("$request HTTP/1.1", body.size.toLong(), allHeaders)
                output.write(body)
                output.flush()
                response(socket.getInputStream().buffered())
            }
            is Route.Bluetooth -> {
                val message = java.io.ByteArrayOutputStream().apply {
                    writeHead("$request HTTP/1.1", body.size.toLong(), allHeaders)
                    write(body)
                }.toByteArray()
                bluetooth.exchange(route.address, message, ::response)
            }
        }
    }

    private fun port() = port

    // endregion

    companion object {
        val MEDIA_TYPES = setOf(ItemType.PHOTO, ItemType.VIDEO, ItemType.AUDIO, ItemType.DRAWING, ItemType.PDF)
        const val CHANGE_DEBOUNCE_MS = 3_000L
        const val RECENT_SYNC_MS = 60_000L
        /** A phone found on the hotspot is synced by the PC this often (it can't start a sync itself). */
        const val HOTSPOT_SYNC_MS = 2 * 60_000L
        /** How often the hotspot's phone is looked for again once it stopped answering. */
        const val HOTSPOT_RESCAN_MS = 2 * 60_000L
        /** A paired device reached over Bluetooth is synced by the PC this often (it can't start a sync with the PC). */
        const val BLUETOOTH_SYNC_MS = 2 * 60_000L
        /** How often the paired devices off the network are looked for over Bluetooth. */
        const val BLUETOOTH_RESCAN_MS = 2 * 60_000L
        const val BLUETOOTH_CHECK_MS = 30_000L
        /** Mdns and the hotspot get a head start at launch: Bluetooth only for devices they didn't find. */
        const val BLUETOOTH_FIRST_CHECK_MS = 20_000L
        const val NOT_PAIRED_MESSAGE = "l'altro dispositivo non riconosce questo PC: associateli di nuovo"

        private val VIRTUAL = listOf("virtual", "vethernet", "hyper-v", "vmware", "vbox", "wsl", "bluetooth", "loopback", "tap", "tun", "vpn")

        /**
         * The PC's IPv4 address on the local network: a private address of an active physical
         * interface, Wi-Fi first (where the phones are), skipping virtual ones (Hyper-V, WSL, VPN).
         */
        fun lanAddress(): InetAddress? = runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .filter { nic -> VIRTUAL.none { nic.displayName.lowercase().contains(it) || nic.name.lowercase().contains(it) } }
                .flatMap { nic -> nic.inetAddresses.asSequence().filter { it is Inet4Address && it.isSiteLocalAddress }.map { nic to it } }
                .sortedBy { (nic, _) ->
                    val label = (nic.displayName + " " + nic.name).lowercase()
                    when {
                        "wi-fi" in label || "wireless" in label || "wlan" in label || "802.11" in label -> 0
                        "ethernet" in label || label.startsWith("eth") -> 1
                        else -> 2
                    }
                }
                .firstOrNull()?.second
        }.getOrNull()
    }
}
