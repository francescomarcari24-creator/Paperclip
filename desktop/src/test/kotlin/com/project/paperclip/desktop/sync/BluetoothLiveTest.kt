package com.project.paperclip.desktop.sync

import com.project.paperclip.desktop.DesktopStorage
import com.project.paperclip.desktop.sync.Http.readHead
import com.project.paperclip.desktop.sync.Http.writeHead
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * With the real phone in Bluetooth reach and Paperclip open on it (PAPERCLIP_BT_LIVE set): a
 * signed GET /sync, the biggest answer of the protocol, must arrive whole. Reads this PC's
 * pairing keys from its archive and changes nothing, on either side.
 */
class BluetoothLiveTest {
    @Test
    fun wholeArchiveArrivesFromThePhone() {
        assumeTrue(System.getenv("PAPERCLIP_BT_LIVE") != null && BluetoothLink.isSupported)
        val identity = DeviceIdentity(DesktopStorage.dataDir)
        val trusted = TrustedDeviceStore(DesktopStorage.dataDir).devices.value.filter { it.deviceId.isNotEmpty() }
        val candidates = BluetoothLink.pairedDevices().filter { it.mayRunPaperclip }
        println("Associati: ${trusted.map { it.name }}; accoppiati candidati: ${candidates.map { it.address }}")

        for (candidate in candidates) for (device in trusted) {
            val headers = Protocol.signedHeaders(device.secret, identity.deviceId, "GET", "/sync") + (Protocol.HEADER_DEVICE to identity.deviceId)
            val request = ByteArrayOutputStream().apply { writeHead("GET /sync HTTP/1.1", 0, headers) }.toByteArray()
            val started = System.currentTimeMillis()
            val result = runCatching {
                BluetoothLink.exchange(candidate.address, request) { input ->
                    val head = input.readHead() ?: error("nessuna risposta")
                    // As DesktopSync reads it: Content-Length bytes, then it closes (the phone waits for that)
                    val body = ByteArray(head.contentLength.toInt())
                    var received = 0L
                    while (received < body.size) {
                        val n = input.read(body, received.toInt(), body.size - received.toInt())
                        if (n < 0) break
                        received += n
                    }
                    Triple(head.status, head.contentLength, received)
                }
            }
            val ms = System.currentTimeMillis() - started
            result.onFailure { println("${candidate.address} / ${device.name}: ${it.javaClass.simpleName} ${it.message}") }
            val (status, expected, received) = result.getOrNull() ?: continue
            println("${candidate.address} / ${device.name}: HTTP $status, Content-Length $expected, ricevuti $received byte in $ms ms")
            if (status == 200) {
                assertEquals("corpo troncato", expected, received)
                return
            }
        }
        error("nessun dispositivo associato ha risposto via Bluetooth")
    }
}
