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
 * A Paperclip device found on the local network. [viaScan]: found by [HotspotFinder] (the phone
 * whose hotspot this PC uses), not by mDNS: that phone can't see this PC, so the PC starts every
 * exchange. Its [deviceId] is empty until it is known (pairing, or a signed probe).
 */
data class Peer(val serviceName: String, val deviceId: String, val name: String, val ip: String, val port: Int, val viaScan: Boolean = false)

/** A pairing waiting for the user to compare [code] on the two screens. */
data class PendingPairing(val deviceId: String, val name: String, val code: String, val secret: String, val outgoing: Boolean)

/**
 * The PC as one of the user's devices: the phone's P2P sync (P2PSyncManager) on the local
 * network. A small HTTP server on a random port, advertised over mDNS (jmDNS) like the phone's
 * NSD service; the same pairing, signatures, payload and merge rules. While the app is open it
 * syncs by itself like the phone's "Con l'app aperta" mode: when a paired device shows up (the
 * one with the smaller id starts) and a few seconds after a change made here.
 *
 * LAN only: the phone's Bluetooth fallback (Nearby Connections) needs Google Play services.
 */
@OptIn(FlowPreview::class)
class DesktopSync(
    private val database: DesktopDatabase,
    private val mediaDir: File,
    dataDir: File,
    private val scope: CoroutineScope,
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
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive) {
                val address = lanAddress()
                val changed = address?.hostAddress != _address.value
                if (changed) restartDiscovery(address)
                runCatching { checkHotspot(force = false, networkChanged = changed) }
                delay(15_000)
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
                // Seen over mDNS: the address found by scanning the hotspot is no longer needed
                _peers.update { list -> list.filterNot { it.serviceName == peer.serviceName || (it.viaScan && it.ip == peer.ip) } + peer }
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
                val remote = exchange(peer.ip, peer.port, "GET /sync", headers = Protocol.signedHeaders(device.secret, deviceId, "GET", "/sync")) { head, input ->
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
                mergePayload(remote, peer.ip, device.secret)
                val local = gson.toJson(localPayload()).toByteArray(Charsets.UTF_8)
                exchange(peer.ip, peer.port, "POST /sync", local, Protocol.signedHeaders(device.secret, deviceId, "POST", "/sync")) { head, _ ->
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
        val paired = _peers.value.filter { pairedWith(it) != null }
        if (paired.isEmpty()) {
            return if (trusted.devices.value.isEmpty()) "Nessun dispositivo associato: associa il telefono da Dispositivi"
            else "Nessun dispositivo associato raggiungibile: apri Paperclip sul telefono, sulla stessa rete"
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

    /** The peer's deletions first, then its items but those deleted here, then the merge. */
    private suspend fun mergePayload(payload: SyncPayload, peerIp: String, secret: String) {
        applyRemoteDeletions(payload.deletedItems.orEmpty())
        val rows = DesktopMerger.Rows(payload.folders.orEmpty(), payload.tags.orEmpty(), withoutDeleted(payload.items.orEmpty()), payload.crossRefs.orEmpty(), payload.contents)
        merger.merge(rows) { path -> localizeMedia(path, peerIp, payload.port, secret) }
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
    private fun localizeMedia(path: String?, ip: String, port: Int, secret: String): String? {
        if (path.isNullOrBlank() || path.startsWith("http://") || path.startsWith("https://")) return path
        val fileName = path.replace('\\', '/').substringAfterLast('/')
        if (fileName.isEmpty()) return path
        val localFile = File(mediaDir, fileName)
        if (!(localFile.isFile && localFile.length() > 0)) {
            val temp = File(mediaDir, "$fileName.part")
            try {
                exchange(ip, port, "GET /media/$fileName", headers = Protocol.signedHeaders(secret, deviceId, "GET", "/media/$fileName")) { head, input ->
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
            serve(socket.getInputStream().buffered(), socket.getOutputStream().buffered(), socket.inetAddress?.hostAddress)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private suspend fun serve(input: InputStream, output: java.io.OutputStream, peerIp: String?) {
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
                if (payload != null && peerIp != null && device != null) {
                    syncMutex.withLock {
                        _syncing.value = true
                        try {
                            mergePayload(payload, peerIp, device.secret)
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

    /** Sends one request on a fresh connection and hands the response to [readResponse]. */
    private fun <T> exchange(
        ip: String,
        port: Int,
        request: String,
        body: ByteArray = ByteArray(0),
        headers: Map<String, String> = emptyMap(),
        readResponse: (HttpHead, InputStream) -> T
    ): T = Socket().use { socket ->
        socket.connect(InetSocketAddress(ip, port), Protocol.CONNECT_TIMEOUT_MS)
        socket.soTimeout = Protocol.TIMEOUT_MS
        val output = socket.getOutputStream().buffered()
        val allHeaders = headers + (Protocol.HEADER_DEVICE to deviceId) + (Protocol.HEADER_PORT to port().toString())
        output.writeHead("$request HTTP/1.1", body.size.toLong(), allHeaders)
        output.write(body)
        output.flush()
        val input = socket.getInputStream().buffered()
        val head = input.readHead() ?: throw IOException("Nessuna risposta dal dispositivo")
        readResponse(head, input)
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
