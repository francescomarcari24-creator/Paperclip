package com.project.paperclip.util

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.room.withTransaction
import com.google.gson.Gson
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.Tag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

data class PeerDevice(
    val id: String,
    val name: String,
    val ip: String,
    val port: Int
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
    val contents: List<ItemContent>? = null
)

/**
 * Local-network sync without a server. Each device runs a minimal HTTP server on a random port,
 * advertised over NSD. A sync pulls the peer's payload (GET /sync), merges it, then pushes the
 * local payload (POST /sync) so the peer merges too.
 */
class P2PSyncManager(
    private val context: Context,
    private val database: PaperclipDatabase
) {
    private val gson = Gson()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val mediaDir: File get() = FileStorageManager.mediaDir(context)

    val deviceName: String = Build.MODEL
    // Kept across launches: a new id each time made this device's leftover registrations look
    // like other devices, here and in the peers' lists
    private val deviceId: String = deviceName + "_" + stableIdSuffix(context)
    private var localPort: Int = 0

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

    private val _discoveredPeers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val discoveredPeers: StateFlow<List<PeerDevice>> = _discoveredPeers

    private val _isServerRunning = MutableStateFlow(false)
    val isServerRunning: StateFlow<Boolean> = _isServerRunning

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing

    private val _statusMessage = MutableStateFlow("P2P Non Attivo")
    val statusMessage: StateFlow<String> = _statusMessage

    private val _localIpAddress = MutableStateFlow<String?>(null)
    val localIpAddress: StateFlow<String?> = _localIpAddress

    fun startP2P() {
        val current = Any()
        synchronized(this) {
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
    }

    @Synchronized
    fun stopP2P() {
        session = null
        _isServerRunning.value = false
        runCatching { registrationListener?.let { nsdManager.unregisterService(it) } }
        runCatching { discoveryListener?.let { nsdManager.stopServiceDiscovery(it) } }
        runCatching { serverSocket?.close() }
        runCatching { if (multicastLock.isHeld) multicastLock.release() }
        registrationListener = null
        discoveryListener = null
        serverSocket = null
        synchronized(pendingResolves) {
            pendingResolves.clear()
            isResolving = false
        }
        _discoveredPeers.value = emptyList()
        _statusMessage.value = "P2P Disattivato"
    }

    fun syncWithPeer(peer: PeerDevice) {
        if (_isSyncing.value) return
        _isSyncing.value = true
        _statusMessage.value = "Sincronizzazione in corso con ${peer.name}..."

        scope.launch {
            try {
                val remotePayload = exchange(peer.ip, peer.port, "GET /sync") { head, input ->
                    if (!head.isOk) throw IOException(head.firstLine)
                    gson.fromJson(input.readBody(head.contentLength), SyncPayload::class.java)
                }
                _statusMessage.value = "Ricezione ed elaborazione dati da ${peer.name}..."
                mergePayload(remotePayload, peer.ip, peer.port)

                val localJson = gson.toJson(buildLocalPayload()).toByteArray(Charsets.UTF_8)
                exchange(peer.ip, peer.port, "POST /sync", localJson) { head, _ ->
                    if (!head.isOk) throw IOException(head.firstLine)
                }
                _statusMessage.value = "Sincronizzazione completata con successo con ${peer.name}!"
            } catch (e: Exception) {
                _statusMessage.value = "Errore di sincronizzazione: ${e.localizedMessage}"
            } finally {
                _isSyncing.value = false
            }
        }
    }

    // region NSD

    private fun registerNsdService(port: Int) {
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "Paperclip_$deviceId"
            serviceType = SERVICE_TYPE
            setPort(port)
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
                if (_discoveredPeers.value.any { it.id == service.serviceName }) return
                synchronized(pendingResolves) {
                    if (pendingResolves.none { it.serviceName == service.serviceName }) pendingResolves.addLast(service)
                }
                resolveNext()
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                _discoveredPeers.update { peers -> peers.filterNot { it.id == service.serviceName } }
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
                // Also skips this device's own registrations left by an older app version
                if (ip != null && ip != _localIpAddress.value) {
                    val peer = PeerDevice(
                        id = serviceInfo.serviceName,
                        name = serviceInfo.serviceName.substringAfter("Paperclip_"),
                        ip = ip,
                        port = serviceInfo.port
                    )
                    _discoveredPeers.update { peers ->
                        if (peers.any { it.id == peer.id }) peers else peers + peer
                    }
                }
                done()
            }
        })
    }

    // endregion

    // region HTTP server

    private suspend fun handleClient(socket: Socket): Unit = socket.use {
        try {
            socket.soTimeout = TIMEOUT_MS
            val input = socket.getInputStream().buffered()
            val output = socket.getOutputStream().buffered()
            val head = input.readHttpHead() ?: return
            val parts = head.firstLine.split(" ")
            val method = parts.getOrNull(0)
            val path = parts.getOrNull(1).orEmpty()

            when {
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
                    val peerIp = socket.inetAddress?.hostAddress
                    if (payload != null && peerIp != null) mergePayload(payload, peerIp, payload.port)
                }
                method == "GET" && path.startsWith("/media/") -> {
                    // Serve only from mediaDir, by bare file name (no path traversal)
                    val file = File(mediaDir, path.substringAfterLast('/')).takeIf { it.isFile }
                    if (file == null) {
                        output.writeHttpHead(STATUS_NOT_FOUND, 0)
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
        } catch (e: Exception) {
            e.printStackTrace()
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
        contents = database.itemContentDao().getAllIndexed()
    )

    /**
     * Merges a peer's snapshot. Items are matched by (title, createdAt) since ids are local to
     * each device; the most recently updated version wins. Folders match by path, tags by name.
     */
    private suspend fun mergePayload(payload: SyncPayload, peerIp: String, peerPort: Int) {
        val archiveDao = database.archiveDao()
        val folderDao = database.folderDao()
        val tagDao = database.tagDao()

        val localItems = archiveDao.getAllItems().associateBy { it.title to it.createdAt }
        val itemsToApply = payload.items
            .filter { remote ->
                val local = localItems[remote.title to remote.createdAt]
                local == null || remote.updatedAt > local.updatedAt
            }
            // Fetch missing media before the transaction: network I/O must not hold the DB lock
            .map { remote ->
                remote.copy(
                    contentUrl = localizeMedia(remote.contentUrl, peerIp, peerPort),
                    previewImageUrl = localizeMedia(remote.previewImageUrl, peerIp, peerPort)
                )
            }
        val remoteTagIdsByItem = payload.crossRefs.groupBy({ it.itemId }, { it.tagId })
        // Only content built from the item's current URL or file on the peer: an older one is stale
        val remoteUrls = payload.items.associate { it.id to it.contentUrl }
        val remoteContents = payload.contents.orEmpty()
            .filter { it.sourceKey == remoteUrls[it.itemId] }
            .associateBy { it.itemId }
        val contentDao = database.itemContentDao()

        database.withTransaction {
            // Folders match by their whole path ("Lavoro/Idee" and "Casa/Idee" stay apart).
            // Parents come first in the tree's order, so a new subfolder finds its parent's local id
            val localTree = FolderTree(folderDao.getAllFolders())
            val localByPath = localTree.entries.associateTo(mutableMapOf()) { localTree.pathOf(it.folder.id) to it.folder.id }
            val remoteTree = FolderTree(payload.folders)
            val folderIdMap = mutableMapOf<Long, Long>()
            remoteTree.entries.forEach { (folder, _) ->
                val path = remoteTree.pathOf(folder.id)
                folderIdMap[folder.id] = localByPath.getOrPut(path) {
                    folderDao.insertFolder(folder.copy(id = 0, parentId = folder.parentId?.let { folderIdMap[it] }))
                }
            }
            val localTags = tagDao.getAllTags().associateBy { it.name }
            val tagIdMap = payload.tags.associate { tag ->
                tag.id to (localTags[tag.name]?.id ?: tagDao.insertTag(tag.copy(id = 0)))
            }

            itemsToApply.forEach { remote ->
                val local = localItems[remote.title to remote.createdAt]
                val merged = remote.copy(id = local?.id ?: 0, folderId = remote.folderId?.let { folderIdMap[it] })
                val itemId = if (local != null) {
                    archiveDao.updateItem(merged)
                    local.id
                } else {
                    archiveDao.insertItem(merged)
                }
                archiveDao.clearTagsForItem(itemId)
                remoteTagIdsByItem[remote.id].orEmpty()
                    .mapNotNull { tagIdMap[it] }
                    .forEach { archiveDao.insertItemTagCrossRef(ItemTagCrossRef(itemId = itemId, tagId = it)) }
                // Keyed to the local media path, so the indexer doesn't extract the file again
                val mergedUrl = merged.contentUrl
                val content = remoteContents[remote.id]
                if (content != null && mergedUrl != null) {
                    contentDao.upsert(content.copy(itemId = itemId, sourceKey = mergedUrl))
                }
            }
        }
    }

    /** Maps a peer's media path to the local media folder, downloading the file if missing. */
    private fun localizeMedia(path: String?, peerIp: String, peerPort: Int): String? {
        if (path.isNullOrBlank() || path.startsWith("http://") || path.startsWith("https://")) return path
        val fileName = path.substringAfterLast('/')
        val localFile = File(mediaDir, fileName)
        if (!(localFile.isFile && localFile.length() > 0)) {
            downloadMedia(peerIp, peerPort, fileName, localFile)
        }
        return localFile.absolutePath
    }

    private fun downloadMedia(peerIp: String, peerPort: Int, fileName: String, destFile: File) {
        val tempFile = File(destFile.parentFile, "${destFile.name}.part")
        try {
            exchange(peerIp, peerPort, "GET /media/$fileName") { head, input ->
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

    // region Minimal HTTP framing

    private class HttpHead(val firstLine: String, val contentLength: Long) {
        // Request lines start with the method, responses with "HTTP/1.1 <code>"
        val isOk: Boolean get() = firstLine.split(" ").getOrNull(1) == "200"
    }

    /** Sends one request on a fresh connection and hands the response to [readResponse]. */
    private fun <T> exchange(
        ip: String,
        port: Int,
        request: String,
        body: ByteArray = ByteArray(0),
        readResponse: (HttpHead, InputStream) -> T
    ): T = Socket(ip, port).use { socket ->
        socket.soTimeout = TIMEOUT_MS
        val output = socket.getOutputStream().buffered()
        output.writeHttpHead("$request HTTP/1.1", body.size.toLong())
        output.write(body)
        output.flush()
        val input = socket.getInputStream().buffered()
        val head = input.readHttpHead() ?: throw IOException("Nessuna risposta dal dispositivo")
        readResponse(head, input)
    }

    private fun OutputStream.writeHttpHead(firstLine: String, contentLength: Long) {
        write("$firstLine\r\nContent-Length: $contentLength\r\n\r\n".toByteArray(Charsets.UTF_8))
    }

    private fun InputStream.readHttpHead(): HttpHead? {
        val firstLine = readLine() ?: return null
        var contentLength = 0L
        while (true) {
            val line = readLine()
            if (line.isNullOrEmpty()) break
            if (line.startsWith("content-length:", ignoreCase = true)) {
                contentLength = line.substringAfter(':').trim().toLongOrNull() ?: 0L
            }
        }
        return HttpHead(firstLine, contentLength)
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

    /** IPv4 of the Wi-Fi interface, including when this device is the hotspot (swlan/ap). */
    private fun getLocalIpAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback && WIFI_INTERFACE_PREFIXES.any(it.name::startsWith) }
            .flatMap { it.inetAddresses.asSequence() }
            .firstOrNull { it is Inet4Address }
            ?.hostAddress
    }.getOrNull()

    private companion object {
        const val SERVICE_TYPE = "_paperclip-sync._tcp"
        const val TIMEOUT_MS = 60_000
        const val STATUS_OK = "HTTP/1.1 200 OK"
        const val STATUS_NOT_FOUND = "HTTP/1.1 404 Not Found"
        val WIFI_INTERFACE_PREFIXES = listOf("wlan", "swlan", "ap")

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
}
