package com.project.paperclip.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Reaches the user's paired devices with no shared network, through Nearby Connections
 * (Bluetooth, BLE, Wi-Fi Direct, chosen by Play services). It only carries the bytes of the
 * same signed requests P2PSyncManager sends over the LAN: each request and each response is a
 * STREAM payload, opened by a line naming it ("REQ <id>" / "RES <id>"), so [serve] reads and
 * writes them exactly as it does a socket.
 *
 * Only endpoints named after a paired device are kept and accepted ([accepts]); their requests
 * are still checked by their signatures, as on the LAN. Connections are opened on demand by
 * [exchange] and dropped after [IDLE_MS] without traffic, freeing the radio for other devices.
 */
class NearbyLink(
    context: Context,
    /** What this device advertises: its P2P device id, short enough for a BLE advertisement. */
    private val localName: String,
    private val accepts: (deviceId: String) -> Boolean,
    private val onFound: (Endpoint) -> Unit,
    private val serve: suspend (input: InputStream, output: OutputStream, endpointId: String) -> Unit
) {
    /** A paired device in reach: [deviceId] is its endpoint name. */
    data class Endpoint(val endpointId: String, val deviceId: String)

    private val client = Nearby.getConnectionsClient(context)
    private val serviceId = context.packageName
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _peers = MutableStateFlow<List<Endpoint>>(emptyList())
    val peers: StateFlow<List<Endpoint>> = _peers

    @Volatile private var running = false
    private var startJob: Job? = null

    private val connected = ConcurrentHashMap.newKeySet<String>()
    private val connecting = ConcurrentHashMap<String, CompletableFuture<Unit>>()
    /** Responses awaited by [exchange], by request id. */
    private val pending = ConcurrentHashMap<String, Pair<String, CompletableFuture<InputStream>>>()
    /** Streams being read or written, by endpoint: closed when it disconnects, so nothing waits forever. */
    private val open = ConcurrentHashMap<String, MutableSet<Closeable>>()
    /** Requests in flight per endpoint, both ways, and when it last carried anything. */
    private val busy = ConcurrentHashMap<String, Int>()
    private val lastActivity = ConcurrentHashMap<String, Long>()
    private val idleJobs = ConcurrentHashMap<String, Job>()

    /**
     * Starts advertising and discovering. Bluetooth may be off, or the radio busy: it is tried
     * again every [RETRY_MS] until both are running.
     */
    @Synchronized
    fun start() {
        if (running) return
        running = true
        startJob = scope.launch {
            var advertising = false
            var discovering = false
            while (isActive && running && !(advertising && discovering)) {
                if (!advertising) advertising = attempt("advertising") {
                    client.startAdvertising(localName, serviceId, lifecycle, AdvertisingOptions.Builder().setStrategy(STRATEGY).build())
                }
                if (!discovering) discovering = attempt("discovery") {
                    client.startDiscovery(serviceId, discovery, DiscoveryOptions.Builder().setStrategy(STRATEGY).build())
                }
                if (!(advertising && discovering)) delay(RETRY_MS)
            }
        }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        startJob?.cancel()
        startJob = null
        runCatching { client.stopAdvertising() }
        runCatching { client.stopDiscovery() }
        runCatching { client.stopAllEndpoints() }
        idleJobs.values.forEach { it.cancel() }
        idleJobs.clear()
        connected.toList().forEach(::dropEndpoint)
        _peers.value = emptyList()
    }

    private fun attempt(what: String, start: () -> Task<Void>): Boolean = try {
        Tasks.await(start(), TIMEOUT_MS, TimeUnit.MILLISECONDS)
        true
    } catch (e: Exception) {
        val code = ((e as? ExecutionException)?.cause as? ApiException)?.statusCode
        // Left running by a previous session of this process
        val alreadyRunning = code == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING || code == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING
        if (!alreadyRunning) Log.d(TAG, "Nearby $what not started: ${e.cause?.message ?: e.message}")
        alreadyRunning
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != serviceId || !accepts(info.endpointName)) return
            val endpoint = Endpoint(endpointId, info.endpointName)
            // A device seen again (restarted) comes back with a new endpoint id
            _peers.update { list -> list.filterNot { it.deviceId == endpoint.deviceId } + endpoint }
            onFound(endpoint)
        }

        override fun onEndpointLost(endpointId: String) {
            _peers.update { list -> list.filterNot { it.endpointId == endpointId } }
        }
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            // Not checked with the authentication digits: every request is signed with the
            // pairing secret anyway, and an unpaired name is refused here
            if (accepts(info.endpointName)) client.acceptConnection(endpointId, payloads)
            else client.rejectConnection(endpointId)
        }

        override fun onConnectionResult(endpointId: String, resolution: ConnectionResolution) {
            val future = connecting.remove(endpointId)
            if (resolution.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                connected.add(endpointId)
                touch(endpointId)
                future?.complete(Unit)
            } else {
                future?.completeExceptionally(IOException("Connessione rifiutata (${resolution.status.statusCode})"))
            }
        }

        override fun onDisconnected(endpointId: String) = dropEndpoint(endpointId)
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val input = payload.asStream()?.asInputStream() ?: return
            // Called on the main thread: reading blocks
            scope.launch { receive(endpointId, input) }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            touch(endpointId)
        }
    }

    private suspend fun receive(endpointId: String, input: InputStream) {
        track(endpointId, input)
        val line = runCatching { input.readHeaderLine() }.getOrNull()
        val kind = line?.substringBefore(' ')
        val id = line?.substringAfter(' ', "").orEmpty()
        when {
            kind == RESPONSE && id.isNotEmpty() -> {
                val waiting = pending[id]
                if (waiting != null && waiting.first == endpointId) waiting.second.complete(input) else input.close()
            }
            kind == REQUEST && id.isNotEmpty() -> answer(endpointId, id, input)
            else -> input.close()
        }
    }

    /** Runs [serve] on a request, streaming what it writes back as the response. */
    private suspend fun answer(endpointId: String, id: String, input: InputStream) {
        val pipe = BlockingPipe()
        track(endpointId, pipe)
        begin(endpointId)
        try {
            client.sendPayload(endpointId, Payload.fromStream(SequenceInputStream(header(RESPONSE, id), pipe.input)))
            pipe.buffered().use { output -> serve(input, output, endpointId) }
        } catch (e: Exception) {
            Log.w(TAG, "Request from $endpointId failed", e)
        } finally {
            pipe.close()
            input.close()
            untrack(endpointId, pipe, input)
            end(endpointId)
        }
    }

    /**
     * Sends [request] (an HTTP request, head and body) to [endpointId], connecting first if
     * needed, and hands its response to [readResponse]. Blocking, like the socket it replaces.
     */
    fun <T> exchange(endpointId: String, request: ByteArray, readResponse: (InputStream) -> T): T {
        connect(endpointId)
        val id = UUID.randomUUID().toString()
        val future = CompletableFuture<InputStream>()
        pending[id] = endpointId to future
        begin(endpointId)
        try {
            Tasks.await(
                client.sendPayload(endpointId, Payload.fromStream(SequenceInputStream(header(REQUEST, id), ByteArrayInputStream(request)))),
                TIMEOUT_MS, TimeUnit.MILLISECONDS
            )
            val input = try {
                future.get(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                throw IOException("Nessuna risposta dal dispositivo")
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
            return try {
                input.use(readResponse)
            } finally {
                untrack(endpointId, input)
            }
        } finally {
            pending.remove(id)
            end(endpointId)
        }
    }

    /** Connects to [endpointId] unless already connected; both sides may be calling each other. */
    private fun connect(endpointId: String) {
        repeat(CONNECT_ATTEMPTS) { attempt ->
            if (endpointId in connected) return
            val future = connecting.computeIfAbsent(endpointId) {
                CompletableFuture<Unit>().also { future ->
                    client.requestConnection(localName, endpointId, lifecycle).addOnFailureListener { e ->
                        if ((e as? ApiException)?.statusCode == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) {
                            connected.add(endpointId)
                            connecting.remove(endpointId, future)
                            future.complete(Unit)
                        } else scope.launch {
                            // The other side's request may be connecting the two right now
                            delay(CROSSED_REQUEST_GRACE_MS)
                            connecting.remove(endpointId, future)
                            future.completeExceptionally(e)
                        }
                    }
                }
            }
            try {
                future.get(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                return
            } catch (e: Exception) {
                connecting.remove(endpointId, future)
                if (endpointId in connected) return
                // Busy with another device (one connection at a time): wait for it to finish
                if (attempt == CONNECT_ATTEMPTS - 1) throw IOException("Dispositivo non raggiungibile via Bluetooth", e)
                Thread.sleep(CONNECT_RETRY_MS)
            }
        }
    }

    // region Idle connections

    private fun touch(endpointId: String) {
        lastActivity[endpointId] = System.currentTimeMillis()
    }

    private fun begin(endpointId: String) {
        busy.merge(endpointId, 1, Int::plus)
        touch(endpointId)
    }

    private fun end(endpointId: String) {
        busy.merge(endpointId, -1, Int::plus)
        touch(endpointId)
        if ((busy[endpointId] ?: 0) <= 0) scheduleIdleDisconnect(endpointId)
    }

    private fun scheduleIdleDisconnect(endpointId: String) {
        idleJobs[endpointId]?.cancel()
        idleJobs[endpointId] = scope.launch {
            while (isActive && endpointId in connected) {
                delay(IDLE_MS)
                val idle = System.currentTimeMillis() - (lastActivity[endpointId] ?: 0L)
                if ((busy[endpointId] ?: 0) <= 0 && idle >= IDLE_MS) {
                    client.disconnectFromEndpoint(endpointId)
                    dropEndpoint(endpointId)
                }
            }
        }
    }

    private fun dropEndpoint(endpointId: String) {
        connected.remove(endpointId)
        connecting.remove(endpointId)?.completeExceptionally(IOException("Dispositivo disconnesso"))
        pending.values.filter { it.first == endpointId }.forEach { it.second.completeExceptionally(IOException("Dispositivo disconnesso")) }
        open.remove(endpointId)?.forEach { runCatching { it.close() } }
        busy.remove(endpointId)
        lastActivity.remove(endpointId)
        idleJobs.remove(endpointId)?.cancel()
    }

    private fun track(endpointId: String, stream: Closeable) {
        open.computeIfAbsent(endpointId) { ConcurrentHashMap.newKeySet() }.add(stream)
    }

    private fun untrack(endpointId: String, vararg streams: Closeable) {
        open[endpointId]?.removeAll(streams.toSet())
    }

    // endregion

    private fun header(kind: String, id: String) = ByteArrayInputStream("$kind $id\n".toByteArray(Charsets.UTF_8))

    /** Reads the opening line byte by byte, leaving the HTTP message after it unread. */
    private fun InputStream.readHeaderLine(): String? {
        val bytes = ByteArrayOutputStream()
        while (bytes.size() < MAX_HEADER_LINE) {
            val c = read()
            if (c == -1) return null
            if (c == '\n'.code) return bytes.toString(Charsets.UTF_8.name())
            bytes.write(c)
        }
        return null
    }

    /**
     * A one-way pipe between threads. Unlike PipedInputStream it doesn't track the writing
     * thread, which changes as the coroutine of [serve] moves between threads.
     */
    private class BlockingPipe : OutputStream() {
        private val chunks = LinkedBlockingQueue<ByteArray>(PIPE_CHUNKS)
        @Volatile private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (closed) throw IOException("Trasferimento interrotto")
            if (len == 0) return
            // The reader (Play services) stopped taking: the transfer is gone
            if (!chunks.offer(b.copyOfRange(off, off + len), TIMEOUT_MS, TimeUnit.MILLISECONDS)) throw IOException("Trasferimento interrotto")
        }

        override fun close() {
            if (closed) return
            closed = true
            chunks.offer(END, TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }

        val input = object : InputStream() {
            private var current: ByteArray? = null
            private var position = 0

            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                var chunk = current
                if (chunk == null || position >= chunk.size) {
                    chunk = chunks.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS) ?: throw IOException("Trasferimento interrotto")
                    if (chunk === END) {
                        // Further reads see the end again
                        chunks.offer(END)
                        return -1
                    }
                    current = chunk
                    position = 0
                }
                val count = minOf(len, chunk.size - position)
                System.arraycopy(chunk, position, b, off, count)
                position += count
                return count
            }
        }

        private companion object {
            val END = ByteArray(0)
        }
    }

    companion object {
        private const val TAG = "NearbyLink"
        // Highest bandwidth (Wi-Fi Direct once connected), one connection at a time: fine, they're
        // opened per sync and closed when idle
        private val STRATEGY = Strategy.P2P_POINT_TO_POINT
        private const val REQUEST = "REQ"
        private const val RESPONSE = "RES"
        private const val MAX_HEADER_LINE = 128
        private const val TIMEOUT_MS = 60_000L
        private const val RETRY_MS = 30_000L
        private const val IDLE_MS = 20_000L
        private const val CONNECT_ATTEMPTS = 3
        private const val CONNECT_RETRY_MS = 3_000L
        private const val CROSSED_REQUEST_GRACE_MS = 3_000L
        private const val PIPE_CHUNKS = 64

        /** Runtime permissions Nearby Connections needs on this Android version ("Nearby devices", or location before 12L). */
        val permissions: Array<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.NEARBY_WIFI_DEVICES
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 -> arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }

        fun permissionsGranted(context: Context): Boolean = permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }
}
