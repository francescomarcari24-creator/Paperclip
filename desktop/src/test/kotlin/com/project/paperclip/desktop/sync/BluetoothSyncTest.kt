package com.project.paperclip.desktop.sync

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.backup.BackupArchive
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.data.DesktopRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

/**
 * Two devices with no shared network, only Bluetooth: one finds the other among its paired
 * Bluetooth devices, recognizes it by its signature and syncs both ways, media included (the
 * receiver fetches them back over Bluetooth). Bluetooth is simulated over loopback sockets:
 * the Windows radio is covered by [BluetoothLinkTest], the phone's side by the app.
 */
class BluetoothSyncTest {

    /** The radio both devices share: which address answers on which loopback port. */
    private class Air {
        val servers = ConcurrentHashMap<String, Int>()
        var paired: List<BluetoothLink.Device> = emptyList()
    }

    private class FakeBluetooth(private val air: Air, private val address: String) : BluetoothTransport {
        override val isSupported = true

        override fun pairedDevices() = air.paired.filter { it.address != address }

        override fun <T> exchange(address: String, request: ByteArray, readResponse: (InputStream) -> T): T {
            val port = air.servers[address] ?: throw IOException("Nessuna risposta Bluetooth da $address")
            return Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
                // The caller's address, as RFCOMM's accept() reports it
                socket.getOutputStream().apply { write("${this@FakeBluetooth.address}\n".toByteArray()); write(request); flush() }
                readResponse(socket.getInputStream().buffered())
            }
        }

        override fun listen(): BluetoothTransport.Server {
            val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
            air.servers[address] = server.localPort
            return object : BluetoothTransport.Server {
                override fun accept(): Pair<BluetoothTransport.Connection, String> {
                    val socket = server.accept()
                    val input = socket.getInputStream().buffered()
                    val from = generateSequence { input.read().takeIf { it >= 0 && it != '\n'.code } }.map { it.toChar() }.joinToString("")
                    return object : BluetoothTransport.Connection {
                        override val input: InputStream = input
                        override val output: OutputStream = socket.getOutputStream()
                        override fun close() = socket.close()
                    } to from
                }

                override fun close() {
                    air.servers.remove(address)
                    server.close()
                }
            }
        }
    }

    private class Device(name: String, val address: String, air: Air) {
        val dir: File = Files.createTempDirectory("paperclip-bt-$name").toFile()
        val media = File(dir, "media").apply { mkdirs() }
        val db = DesktopDatabase.open(File(dir, "paperclip.db"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val sync = DesktopSync(db, media, dir, scope, FakeBluetooth(air, address), localNetwork = false)
        val repository = DesktopRepository(db, media) { items ->
            sync.deletedItems.record(items.map { DeletedItem.of(it, System.currentTimeMillis()) })
        }
        val lanPeer get() = Peer("Paperclip_${sync.identity.deviceId}", sync.identity.deviceId, sync.identity.deviceName, "127.0.0.1", sync.port)
    }

    private val air = Air()
    private val pc = Device("pc", "C4:CB:76:B1:3D:8E", air)
    private val phone = Device("phone", "04:29:2E:8A:B6:05", air)

    @After
    fun tearDown() {
        listOf(pc, phone).forEach { it.sync.stop(); it.scope.cancel(); it.db.close() }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timeout: $what" }
            Thread.sleep(50)
        }
    }

    @Test
    fun syncsOverBluetoothWhenNotOnTheSameNetwork() = runBlocking {
        pc.sync.start()
        phone.sync.start()
        // Paired once (on a shared network), then apart
        pc.sync.requestPairing(phone.lanPeer)
        waitFor("codes") { pc.sync.pendingPairing.value != null && phone.sync.pendingPairing.value != null }
        pc.sync.confirmPairing()
        phone.sync.confirmPairing()
        waitFor("Bluetooth servers") { air.servers.size == 2 }

        air.paired = listOf(
            BluetoothLink.Device("2C:DA:46:15:BD:D4", "Galaxy Watch7", 0x000704), // a watch: never tried
            BluetoothLink.Device("11:22:33:44:55:66", "Vecchio telefono", 0x5A020C), // out of reach
            BluetoothLink.Device(phone.address, "Galaxy S23", 0x5A020C),
            BluetoothLink.Device(pc.address, "PC", 0x2A010C),
        )

        File(pc.media, "photo_pc.jpg").writeBytes(ByteArray(70_000) { (it * 7).toByte() })
        pc.repository.saveItemWithTags(ArchiveItem(title = "Foto dal PC", itemType = ItemType.PHOTO, contentUrl = BackupArchive.localMediaPath(pc.media, "photo_pc.jpg"), createdAt = 1000, updatedAt = 1000), emptyList())
        File(phone.media, "audio_phone.m4a").writeBytes(ByteArray(40_000) { (it * 3).toByte() })
        phone.repository.saveItemWithTags(ArchiveItem(title = "Registrazione", itemType = ItemType.AUDIO, contentUrl = BackupArchive.localMediaPath(phone.media, "audio_phone.m4a"), createdAt = 2000, updatedAt = 2000), emptyList())
        phone.repository.saveItemWithTags(ArchiveItem(title = "Nota dal telefono", description = "via Bluetooth", itemType = ItemType.NOTE, createdAt = 3000, updatedAt = 3000), emptyList())

        // "Sincronizza ora" with nobody on the network: found over Bluetooth and synced
        val message = pc.sync.syncAll()
        val viaBluetooth = pc.sync.peers.value.single()
        assertTrue(viaBluetooth.viaBluetooth)
        assertEquals(phone.address, viaBluetooth.bluetoothAddress)
        assertEquals(phone.sync.identity.deviceId, viaBluetooth.deviceId)
        assertEquals("Sincronizzato con ${viaBluetooth.name}", message)

        // Both ways, media included: the phone fetched the PC's photo back over Bluetooth
        val titles = setOf("Foto dal PC", "Registrazione", "Nota dal telefono")
        assertEquals(titles, pc.db.archiveDao().getAllItems().map { it.title }.toSet())
        waitFor("phone merged") { runBlocking { phone.db.archiveDao().getAllItems().map { it.title }.toSet() } == titles }
        assertEquals(40_000L, File(pc.media, "audio_phone.m4a").length())
        waitFor("photo on the phone") { File(phone.media, "photo_pc.jpg").length() == 70_000L }
        assertTrue(File(phone.media, "photo_pc.jpg").readBytes().contentEquals(File(pc.media, "photo_pc.jpg").readBytes()))

        // A change on the PC goes out over Bluetooth by itself (3 s debounce)
        val note = pc.db.archiveDao().getAllItems().first { it.title == "Nota dal telefono" }
        pc.repository.update(note.copy(description = "modificata sul PC"))
        waitFor("edit on the phone") {
            runBlocking { phone.db.archiveDao().getAllItems().first { it.title == "Nota dal telefono" }.description } == "modificata sul PC"
        }
    }

    @Test
    fun unpairedCallersGetNothingOverBluetooth() {
        pc.sync.start()
        waitFor("Bluetooth server") { air.servers.containsKey(pc.address) }
        val intruder = FakeBluetooth(air, "66:66:66:66:66:66")
        val request = "GET /sync HTTP/1.1\r\nContent-Length: 0\r\n${Protocol.HEADER_DEVICE}: intruso\r\n\r\n".toByteArray()
        val status = intruder.exchange(pc.address, request) { input -> input.bufferedReader().readLine() }
        assertEquals(Protocol.STATUS_FORBIDDEN, status)
    }
}
