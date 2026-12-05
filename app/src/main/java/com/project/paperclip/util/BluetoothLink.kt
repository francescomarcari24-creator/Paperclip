package com.project.paperclip.util

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Plain Bluetooth (RFCOMM) link to the user's paired devices that can't use Nearby Connections:
 * the Windows app, with the phone on another network (campus Wi-Fi that isolates its clients,
 * the phone on mobile data). Nearby is a Play services protocol, missing on Windows; RFCOMM is
 * the Bluetooth standard every system speaks.
 *
 * It carries the same signed requests as the LAN socket, one per connection: [serve] reads the
 * request and writes the answer as it does for a socket, and the signatures decide who gets
 * what. The link itself is the Bluetooth one of devices paired in the system settings
 * (secure RFCOMM), so it is also encrypted by the radio.
 */
class BluetoothLink(
    private val context: Context,
    private val serve: suspend (input: InputStream, output: OutputStream, address: String) -> Unit
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile private var serverSocket: BluetoothServerSocket? = null

    private val adapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** Starts answering on [SERVICE_UUID], if Bluetooth is on and allowed; no-op if already running. */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun start() {
        if (serverSocket != null || !permissionsGranted(context)) return
        val adapter = adapter?.takeIf { it.isEnabled } ?: return
        val socket = try {
            adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
        } catch (e: IOException) {
            Log.w(TAG, "RFCOMM server not started", e)
            return
        } catch (e: SecurityException) {
            Log.w(TAG, "RFCOMM server not allowed", e)
            return
        }
        serverSocket = socket
        scope.launch {
            try {
                while (serverSocket === socket) {
                    val client = socket.accept()
                    launch { handle(client) }
                }
            } catch (_: IOException) {
                // accept() throws once stop() closes the socket, or Bluetooth is turned off
            } finally {
                synchronized(this@BluetoothLink) { if (serverSocket === socket) serverSocket = null }
            }
        }
    }

    @Synchronized
    fun stop() {
        val socket = serverSocket ?: return
        serverSocket = null
        runCatching { socket.close() }
    }

    /** Whether the server is listening: false once Bluetooth was turned off, so [start] opens it again. */
    val isRunning: Boolean get() = serverSocket != null

    private suspend fun handle(client: BluetoothSocket) = client.use {
        try {
            serve(client.inputStream.buffered(), client.outputStream.buffered(), client.remoteDevice.address)
            awaitPeerClose(client)
        } catch (e: Exception) {
            Log.w(TAG, "Bluetooth request failed", e)
        }
    }

    /**
     * Waits for the caller to close the connection, once it has read the whole answer: closing
     * an RFCOMM socket here first discards what is still in flight (a 43 KB archive reached the
     * PC 3.5 KB short). Reads have no timeout, so a watchdog closes it after [CLOSE_WAIT_MS].
     */
    private suspend fun awaitPeerClose(client: BluetoothSocket) = coroutineScope {
        val watchdog = launch {
            delay(CLOSE_WAIT_MS)
            runCatching { client.close() }
        }
        runCatching {
            val buffer = ByteArray(256)
            while (client.inputStream.read(buffer) >= 0) Unit
        }
        watchdog.cancel()
    }

    /**
     * Sends [request] (a whole HTTP request) to the device at [address] and reads its answer with
     * [readResponse], on a connection of its own. Blocking: call it off the main thread.
     */
    @SuppressLint("MissingPermission")
    fun <T> exchange(address: String, request: ByteArray, readResponse: (InputStream) -> T): T {
        if (!permissionsGranted(context)) throw IOException("Permesso Bluetooth mancante")
        val adapter = adapter?.takeIf { it.isEnabled } ?: throw IOException("Bluetooth spento")
        return adapter.getRemoteDevice(address).createRfcommSocketToServiceRecord(SERVICE_UUID).use { socket ->
            socket.connect()
            val output = socket.outputStream.buffered()
            output.write(request)
            output.flush()
            readResponse(socket.inputStream.buffered())
        }
    }

    companion object {
        private const val TAG = "BluetoothLink"
        const val SERVICE_NAME = "Paperclip sync"
        private const val CLOSE_WAIT_MS = 30_000L

        /** The Paperclip sync service, the same on the phone and on Windows. */
        val SERVICE_UUID: UUID = UUID.fromString("7a1e5c0d-3b8f-4e2a-9c61-5d0f2b8a4e17")

        fun permissionsGranted(context: Context): Boolean {
            val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Manifest.permission.BLUETOOTH_CONNECT
            } else {
                Manifest.permission.BLUETOOTH
            }
            return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
    }
}
