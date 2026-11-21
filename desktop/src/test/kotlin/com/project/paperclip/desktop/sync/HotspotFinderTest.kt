package com.project.paperclip.desktop.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class HotspotFinderTest {

    /** A server answering like the phone's, and another HTTP server that must not be taken for it. */
    @Test
    fun recognizesPaperclipAmongOpenPorts() {
        fun server(answer: String) = ServerSocket(0).also { s ->
            thread(isDaemon = true) {
                while (!s.isClosed) runCatching {
                    s.accept().use { c ->
                        c.getInputStream().read(ByteArray(1024))
                        c.getOutputStream().write(answer.toByteArray())
                    }
                }
            }
        }
        val paperclip = server("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n")
        val other = server("HTTP/1.1 404 Not Found\r\nServer: other\r\nContent-Length: 9\r\n\r\nNot found")
        val ports = listOf(paperclip.localPort, other.localPort).sorted()
        val open = HotspotFinder.openPorts("127.0.0.1", ports.first()..ports.last())
        assertTrue(open.containsAll(ports))
        assertTrue(HotspotFinder.isPaperclip("127.0.0.1", paperclip.localPort, "test"))
        assertFalse(HotspotFinder.isPaperclip("127.0.0.1", other.localPort, "test"))
        paperclip.close()
        other.close()
    }

    /** On a real phone hotspot (PAPERCLIP_HOTSPOT=1, Paperclip's sync screen open on the phone). */
    @Test(timeout = 120_000)
    fun findsThePhoneOfTheHotspot() {
        assumeTrue("PAPERCLIP_HOTSPOT not set", System.getenv("PAPERCLIP_HOTSPOT") == "1")
        val local = DesktopSync.lanAddress()?.hostAddress
        assertNotNull(local)
        val gateway = HotspotFinder.gatewayOf(local!!)
        assertNotNull("no gateway for $local", gateway)
        val started = System.currentTimeMillis()
        val port = HotspotFinder.findPaperclip(gateway!!, "test")
        println("Paperclip on $gateway:$port, found in ${System.currentTimeMillis() - started} ms")
        assertNotNull(port)
        System.getenv("PAPERCLIP_HOTSPOT_PORT")?.toIntOrNull()?.let { assertEquals(it, port) }
    }
}
