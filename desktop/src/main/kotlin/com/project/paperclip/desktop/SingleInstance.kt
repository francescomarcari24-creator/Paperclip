package com.project.paperclip.desktop

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * One Paperclip per user. A second launch (a `.paperclip` file opened in Explorer, the Start menu
 * while it runs in the notification area) hands its arguments to the running one over a local
 * socket and exits: two would run two sync servers on the same archive.
 */
object SingleInstance {
    private const val HELLO = "PAPERCLIP-OPEN"
    private val portFile get() = File(DesktopStorage.dataDir, "instance.port")

    /** What later launches asked: files to open, or empty to just show the window. */
    private val requests = Channel<List<File>>(Channel.UNLIMITED)
    val opened: Flow<List<File>> = requests.receiveAsFlow()

    /**
     * True when this is the only instance (it then listens for the next ones); false when
     * another one runs and got [args].
     */
    fun claim(args: Array<String>): Boolean {
        if (forward(args)) return false
        listen()
        return true
    }

    private fun forward(args: Array<String>): Boolean = runCatching {
        val port = portFile.readText().trim().toInt()
        Socket().use { socket ->
            socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1000)
            socket.soTimeout = 3000
            socket.getOutputStream().bufferedWriter(Charsets.UTF_8).apply {
                write(HELLO + "\n")
                args.forEach { write(File(it).absolutePath + "\n") }
                write("\n")
                flush()
            }
            socket.getInputStream().bufferedReader().readLine() == "OK"
        }
    }.getOrDefault(false)

    private fun listen() {
        val server = runCatching { ServerSocket(0, 10, InetAddress.getLoopbackAddress()) }.getOrNull() ?: return
        runCatching { portFile.writeText(server.localPort.toString()) }
        thread(isDaemon = true, name = "paperclip-instance") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                runCatching {
                    client.use { socket ->
                        socket.soTimeout = 3000
                        val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                        if (reader.readLine() != HELLO) return@use
                        val files = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }.map(::File).toList()
                        requests.trySend(files)
                        socket.getOutputStream().write("OK\n".toByteArray())
                    }
                }
            }
        }
    }

    /** The files of the first launch, handled like the later ones. */
    fun openAtStart(args: Array<String>) {
        val files = args.map(::File).filter { it.isFile }
        if (files.isNotEmpty()) requests.trySend(files)
    }
}
