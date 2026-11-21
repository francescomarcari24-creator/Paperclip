package com.project.paperclip.desktop.sync

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel

/**
 * Finds Paperclip on the phone whose hotspot this PC is connected to. A phone acting as a hotspot
 * doesn't run mDNS on its hotspot interface (Android 17: its NSD sends no query there and doesn't
 * advertise there), so neither side sees the other. Its server is still reachable: it is the
 * network's gateway, listening on a port Android picked from its ephemeral range. Each open port
 * is asked for a path that doesn't exist, and Paperclip's server is recognized by its answer,
 * exactly the phone's framing (a bare 404 with only Content-Length).
 */
object HotspotFinder {
    /** Android's default ip_local_port_range, where ServerSocket(0) picks the port. */
    val PORTS = 32768..60999
    private const val BATCH = 1500
    private const val CONNECT_WAIT_MS = 400L
    private const val PROBE_PATH = "/paperclip-probe"
    private val PAPERCLIP_404 = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()

    /** The default gateway of the interface with address [localIp], from Windows' routing table. */
    fun gatewayOf(localIp: String): String? = runCatching {
        val output = ProcessBuilder("route", "print", "-4", "0.0.0.0").redirectErrorStream(true).start()
            .inputStream.bufferedReader().readText()
        output.lineSequence()
            .map { it.trim().split(Regex("\\s+")) }
            .firstOrNull { it.size >= 5 && it[0] == "0.0.0.0" && it[1] == "0.0.0.0" && it[3] == localIp }
            ?.get(2)
            ?.takeIf { runCatching { InetAddress.getByName(it).isSiteLocalAddress }.getOrDefault(false) }
    }.getOrNull()

    /** Ports of [ip] in [ports] that accept a connection. */
    fun openPorts(ip: String, ports: IntRange = PORTS): List<Int> {
        val open = mutableListOf<Int>()
        ports.chunked(BATCH).forEach { batch ->
            Selector.open().use { selector ->
                val channels = batch.mapNotNull { port ->
                    runCatching {
                        SocketChannel.open().apply {
                            configureBlocking(false)
                            connect(InetSocketAddress(ip, port))
                            register(selector, SelectionKey.OP_CONNECT, port)
                        }
                    }.getOrNull()
                }
                val deadline = System.currentTimeMillis() + CONNECT_WAIT_MS
                while (true) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0) break
                    if (selector.select(left) == 0) continue
                    val keys = selector.selectedKeys().iterator()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        keys.remove()
                        val channel = key.channel() as SocketChannel
                        if (runCatching { channel.finishConnect() }.getOrDefault(false)) open += key.attachment() as Int
                        key.cancel()
                    }
                }
                channels.forEach { runCatching { it.close() } }
            }
        }
        return open.sorted()
    }

    /** Whether Paperclip's server answers on [ip]:[port]. */
    fun isPaperclip(ip: String, port: Int, deviceId: String): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), 1500)
            socket.soTimeout = 2000
            socket.getOutputStream().apply {
                write("GET $PROBE_PATH HTTP/1.1\r\nContent-Length: 0\r\n${Protocol.HEADER_DEVICE}: $deviceId\r\n\r\n".toByteArray())
                flush()
            }
            val answer = ByteArrayOutputStream()
            val buffer = ByteArray(256)
            val input = socket.getInputStream()
            while (answer.size() <= PAPERCLIP_404.size) {
                val read = runCatching { input.read(buffer) }.getOrDefault(-1)
                if (read < 0) break
                answer.write(buffer, 0, read)
            }
            answer.toByteArray().contentEquals(PAPERCLIP_404)
        }
    }.getOrDefault(false)

    /** The port of Paperclip's server on [ip], or null. */
    fun findPaperclip(ip: String, deviceId: String): Int? =
        openPorts(ip).firstOrNull { isPaperclip(ip, it, deviceId) }
}
