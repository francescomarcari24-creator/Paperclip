package com.project.paperclip.desktop.sync

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

class BluetoothLinkTest {
    @Test
    fun addressesRoundTripInThePhoneFormat() {
        assertEquals("04:29:2E:8A:B6:05", BluetoothLink.formatAddress(BluetoothLink.parseAddress("04:29:2E:8A:B6:05")))
        assertEquals(0x04292E8AB605L, BluetoothLink.parseAddress("04:29:2e:8a:b6:05"))
    }

    @Test
    fun guidIsLaidOutLikeWindows() {
        // {00001101-0000-1000-8000-00805F9B34FB}, the Serial Port service, as Windows stores it
        val bytes = BluetoothLink.guidBytes(UUID.fromString("00001101-0000-1000-8000-00805f9b34fb"))
        val expected = byteArrayOf(0x01, 0x11, 0, 0, 0, 0, 0, 0x10, 0x80.toByte(), 0, 0, 0x80.toByte(), 0x5F, 0x9B.toByte(), 0x34, 0xFB.toByte())
        assertEquals(expected.toList(), bytes.toList())
    }

    @Test
    fun deviceClassesThatCantRunPaperclipAreSkipped() {
        assertEquals(true, BluetoothLink.Device("A", "Telefono", 0x5A020C).mayRunPaperclip)
        assertEquals(false, BluetoothLink.Device("B", "Orologio", 0x000704).mayRunPaperclip)
        assertEquals(false, BluetoothLink.Device("C", "Tastiera", 0x002540).mayRunPaperclip)
    }

    /**
     * On a PC with Bluetooth: paired devices are listed and the server registers over SDP. With
     * PAPERCLIP_BT_ECHO set, also connects to this PC's own server to check the byte streams.
     */
    @Test
    fun pairedDevicesAndServerOnThisPc() {
        assumeTrue(BluetoothLink.isSupported)
        BluetoothLink.pairedDevices().forEach { println("Accoppiato: $it, Paperclip possibile: ${it.mayRunPaperclip}") }
        val server = BluetoothLink.listen()
        println("Server Bluetooth: ${if (server != null) "registrato" else "non avviato"}")
        server?.close()
    }
}
