package com.project.paperclip.desktop.sync

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.Library
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** How [DesktopSync] reaches devices over Bluetooth: [BluetoothLink] on Windows, a fake in tests. */
interface BluetoothTransport {
    val isSupported: Boolean

    /** Devices paired with this PC, in reach or not. */
    fun pairedDevices(): List<BluetoothLink.Device>

    /** One request (a whole HTTP request) to the Paperclip service at [address], its answer read by [readResponse]. Blocking. */
    fun <T> exchange(address: String, request: ByteArray, readResponse: (InputStream) -> T): T

    /** This PC's own Paperclip service; null if it can't be opened now. */
    fun listen(): Server?

    interface Server : AutoCloseable {
        /** The next connection and the caller's address; throws once closed. Blocking. */
        fun accept(): Pair<Connection, String>
    }

    interface Connection : AutoCloseable {
        val input: InputStream
        val output: OutputStream
    }
}

/**
 * Plain Bluetooth (RFCOMM) to the phone, for when the two are in the same place but not on the
 * same network (campus Wi-Fi that isolates its clients, the phone on mobile data). The phone's
 * `BluetoothLink` listens on [SERVICE_UUID] and serves the same signed requests as its LAN
 * socket, one per connection; this PC does the same, so the phone can fetch the media a sync
 * brings it.
 *
 * Through Winsock's Bluetooth sockets (AF_BTH) via JNA, native on x64 and ARM64. Only devices
 * paired in Windows' Bluetooth settings: the radio link is then encrypted too.
 */
object BluetoothLink : BluetoothTransport {
    /** The Paperclip sync service, the same as the phone's. */
    val SERVICE_UUID: UUID = UUID.fromString("7a1e5c0d-3b8f-4e2a-9c61-5d0f2b8a4e17")
    private const val SERVICE_NAME = "Paperclip sync"

    /** A device paired with this PC: [address] as "AA:BB:CC:DD:EE:FF", the phone's format. */
    data class Device(val address: String, val name: String, val classOfDevice: Int) {
        /** Major class: 1 computer, 2 phone; 4 audio, 5 keyboards and mice, 7 watches can't run Paperclip. */
        val mayRunPaperclip: Boolean get() = (classOfDevice shr 8 and 0x1F) in setOf(0x00, 0x01, 0x02, 0x1F)
    }

    /** Whether Windows' Bluetooth sockets can be used here (Windows, with JNA). */
    override val isSupported: Boolean by lazy {
        System.getProperty("os.name").orEmpty().startsWith("Windows") && runCatching { Ws2.INSTANCE; true }.getOrDefault(false)
    }

    // region Paired devices

    /** The devices paired in Windows, whether in reach or not; empty without Bluetooth. */
    override fun pairedDevices(): List<Device> {
        if (!isSupported) return emptyList()
        val params = SearchParams().apply {
            fReturnAuthenticated = 1
            fReturnRemembered = 1
            fReturnUnknown = 0
            fReturnConnected = 1
            fIssueInquiry = 0
        }
        val info = DeviceInfo()
        val devices = mutableListOf<Device>()
        val find = runCatching { BthApis.INSTANCE.BluetoothFindFirstDevice(params, info) }.getOrNull() ?: return emptyList()
        if (find == Pointer.NULL) return emptyList()
        try {
            do {
                info.read()
                devices += Device(formatAddress(info.address), Native.toString(info.szName), info.ulClassofDevice)
                info.dwSize = info.size()
            } while (BthApis.INSTANCE.BluetoothFindNextDevice(find, info))
        } finally {
            BthApis.INSTANCE.BluetoothFindDeviceClose(find)
        }
        return devices.distinctBy { it.address }
    }

    // endregion

    // region Client

    /**
     * Sends [request] (a whole HTTP request) to the Paperclip service of the device at [address]
     * and reads its answer with [readResponse], on a connection of its own. Blocking.
     */
    override fun <T> exchange(address: String, request: ByteArray, readResponse: (InputStream) -> T): T {
        if (!isSupported) throw IOException("Bluetooth non disponibile")
        val socket = openSocket()
        try {
            val target = sockaddrBth(parseAddress(address), SERVICE_UUID, port = 0)
            if (Ws2.INSTANCE.connect(socket, target, SOCKADDR_BTH_SIZE) != 0) {
                throw IOException("Connessione Bluetooth non riuscita (${Native.getLastError()})")
            }
            setTimeouts(socket)
            val stream = SocketStreams(socket)
            stream.output.write(request)
            stream.output.flush()
            return readResponse(stream.input.buffered())
        } finally {
            Ws2.INSTANCE.closesocket(socket)
        }
    }

    // endregion

    // region Server

    /** A listening RFCOMM socket, advertised over SDP with [SERVICE_UUID] until [close]. */
    class Server internal constructor(private val socket: Long, private val registration: QuerySet) : BluetoothTransport.Server {
        @Volatile private var closed = false

        /**
         * Waits for the next connection: its streams and the caller's address. Throws once
         * [close]d. Blocking.
         */
        override fun accept(): Pair<BluetoothTransport.Connection, String> {
            val from = Memory(SOCKADDR_BTH_SIZE.toLong()).apply { clear() }
            val length = IntByReference(SOCKADDR_BTH_SIZE)
            val client = Ws2.INSTANCE.accept(socket, from, length)
            if (client == INVALID_SOCKET || closed) {
                if (client != INVALID_SOCKET) Ws2.INSTANCE.closesocket(client)
                throw IOException("Server Bluetooth chiuso")
            }
            setTimeouts(client)
            return SocketStreams(client) to formatAddress(from.getLong(2))
        }

        override fun close() {
            if (closed) return
            closed = true
            runCatching { Ws2.INSTANCE.WSASetServiceW(registration, RNRSERVICE_DELETE, 0) }
            Ws2.INSTANCE.closesocket(socket)
        }
    }

    /** Opens the server on a free RFCOMM channel and registers it over SDP; null without Bluetooth. */
    override fun listen(): Server? {
        if (!isSupported) return null
        val socket = runCatching { openSocket() }.getOrNull() ?: return null
        try {
            val local = sockaddrBth(0L, null, port = BT_PORT_ANY)
            if (Ws2.INSTANCE.bind(socket, local, SOCKADDR_BTH_SIZE) != 0) throw IOException("bind ${Native.getLastError()}")
            if (Ws2.INSTANCE.listen(socket, 4) != 0) throw IOException("listen ${Native.getLastError()}")
            // The channel the system chose: it goes in the SDP record
            val bound = Memory(SOCKADDR_BTH_SIZE.toLong()).apply { clear() }
            if (Ws2.INSTANCE.getsockname(socket, bound, IntByReference(SOCKADDR_BTH_SIZE)) != 0) {
                throw IOException("getsockname ${Native.getLastError()}")
            }
            val registration = QuerySet.forService(bound)
            if (Ws2.INSTANCE.WSASetServiceW(registration, RNRSERVICE_REGISTER, 0) != 0) {
                throw IOException("WSASetService ${Native.getLastError()}")
            }
            return Server(socket, registration)
        } catch (e: Exception) {
            Ws2.INSTANCE.closesocket(socket)
            System.err.println("Paperclip: server Bluetooth non avviato: ${e.message}")
            return null
        }
    }

    // endregion

    // region Sockets

    /** Input and output of a Winsock socket; closing either closes the socket. */
    class SocketStreams internal constructor(private val socket: Long) : BluetoothTransport.Connection {
        override val input: InputStream = object : InputStream() {
            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) <= 0) -1 else one[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                val buffer = Memory(len.toLong())
                val n = Ws2.INSTANCE.recv(socket, buffer, len, 0)
                if (n < 0) throw IOException("Ricezione Bluetooth interrotta (${Native.getLastError()})")
                if (n == 0) return -1
                buffer.read(0, b, off, n)
                return n
            }

            override fun close() = this@SocketStreams.close()
        }

        override val output: OutputStream = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

            override fun write(b: ByteArray, off: Int, len: Int) {
                var sent = 0
                while (sent < len) {
                    val chunk = minOf(len - sent, SEND_CHUNK)
                    val buffer = Memory(chunk.toLong())
                    buffer.write(0, b, off + sent, chunk)
                    val n = Ws2.INSTANCE.send(socket, buffer, chunk, 0)
                    if (n <= 0) throw IOException("Invio Bluetooth interrotto (${Native.getLastError()})")
                    sent += n
                }
            }

            override fun close() = this@SocketStreams.close()
        }.buffered(SEND_CHUNK)

        @Volatile private var closed = false

        override fun close() {
            if (closed) return
            closed = true
            Ws2.INSTANCE.closesocket(socket)
        }
    }

    private fun openSocket(): Long {
        startWinsock
        val socket = Ws2.INSTANCE.socket(AF_BTH, SOCK_STREAM, BTHPROTO_RFCOMM)
        if (socket == INVALID_SOCKET) throw IOException("Bluetooth non disponibile (${Native.getLastError()})")
        return socket
    }

    private fun setTimeouts(socket: Long) {
        val timeout = IntByReference(Protocol.TIMEOUT_MS)
        Ws2.INSTANCE.setsockopt(socket, SOL_SOCKET, SO_RCVTIMEO, timeout.pointer, 4)
        Ws2.INSTANCE.setsockopt(socket, SOL_SOCKET, SO_SNDTIMEO, timeout.pointer, 4)
    }

    /** The JVM normally started Winsock already; a second start only counts once more. */
    private val startWinsock: Unit by lazy {
        Ws2.INSTANCE.WSAStartup(0x0202, Memory(512))
        Unit
    }

    /**
     * SOCKADDR_BTH, packed (ws2bth.h uses pshpack1): family (2), address (8), service class
     * GUID (16), port (4) = 30 bytes.
     */
    private fun sockaddrBth(address: Long, service: UUID?, port: Int): Memory = Memory(SOCKADDR_BTH_SIZE.toLong()).apply {
        clear()
        setShort(0, AF_BTH.toShort())
        setLong(2, address)
        if (service != null) write(10, guidBytes(service), 0, 16)
        setInt(26, port)
    }

    /** A GUID in memory: Data1, Data2, Data3 little-endian, Data4 as is. */
    internal fun guidBytes(uuid: UUID): ByteArray {
        val msb = uuid.mostSignificantBits
        val lsb = uuid.leastSignificantBits
        val out = ByteArray(16)
        val data1 = (msb ushr 32).toInt()
        val data2 = (msb ushr 16).toInt() and 0xFFFF
        val data3 = msb.toInt() and 0xFFFF
        for (i in 0 until 4) out[i] = (data1 ushr (8 * i)).toByte()
        for (i in 0 until 2) out[4 + i] = (data2 ushr (8 * i)).toByte()
        for (i in 0 until 2) out[6 + i] = (data3 ushr (8 * i)).toByte()
        for (i in 0 until 8) out[8 + i] = (lsb ushr (8 * (7 - i))).toByte()
        return out
    }

    internal fun parseAddress(address: String): Long = address.replace(":", "").toLong(16)

    internal fun formatAddress(address: Long): String =
        (5 downTo 0).joinToString(":") { "%02X".format((address ushr (8 * it)) and 0xFF) }

    // endregion

    // region Windows API

    private const val AF_BTH = 32
    private const val SOCK_STREAM = 1
    private const val BTHPROTO_RFCOMM = 3
    private const val BT_PORT_ANY = -1
    private const val SOCKADDR_BTH_SIZE = 30
    private const val INVALID_SOCKET = -1L
    private const val SOL_SOCKET = 0xFFFF
    private const val SO_SNDTIMEO = 0x1005
    private const val SO_RCVTIMEO = 0x1006
    private const val NS_BTH = 16
    private const val RNRSERVICE_REGISTER = 0
    private const val RNRSERVICE_DELETE = 2
    /** Writes go out in pieces of this size: RFCOMM frames are small anyway. */
    private const val SEND_CHUNK = 16 * 1024

    @Suppress("FunctionName")
    internal interface Ws2 : Library {
        fun WSAStartup(version: Int, data: Pointer): Int
        fun WSAGetLastError(): Int
        // SOCKET is a pointer-sized integer: a long on 64-bit Windows, the only one Paperclip ships for
        fun socket(af: Int, type: Int, protocol: Int): Long
        fun connect(s: Long, name: Pointer, namelen: Int): Int
        fun bind(s: Long, name: Pointer, namelen: Int): Int
        fun listen(s: Long, backlog: Int): Int
        fun accept(s: Long, addr: Pointer, addrlen: IntByReference): Long
        fun getsockname(s: Long, name: Pointer, namelen: IntByReference): Int
        fun send(s: Long, buf: Pointer, len: Int, flags: Int): Int
        fun recv(s: Long, buf: Pointer, len: Int, flags: Int): Int
        fun setsockopt(s: Long, level: Int, optname: Int, optval: Pointer, optlen: Int): Int
        fun closesocket(s: Long): Int
        fun WSASetServiceW(regInfo: QuerySet, operation: Int, flags: Int): Int

        companion object {
            val INSTANCE: Ws2 = Native.load("Ws2_32", Ws2::class.java)
        }
    }

    @Suppress("FunctionName")
    internal interface BthApis : Library {
        fun BluetoothFindFirstDevice(params: SearchParams, info: DeviceInfo): Pointer?
        fun BluetoothFindNextDevice(find: Pointer, info: DeviceInfo): Boolean
        fun BluetoothFindDeviceClose(find: Pointer): Boolean

        companion object {
            val INSTANCE: BthApis = Native.load("BluetoothApis", BthApis::class.java)
        }
    }

    /** BLUETOOTH_DEVICE_SEARCH_PARAMS. */
    @Structure.FieldOrder("dwSize", "fReturnAuthenticated", "fReturnRemembered", "fReturnUnknown", "fReturnConnected", "fIssueInquiry", "cTimeoutMultiplier", "hRadio")
    internal class SearchParams : Structure() {
        @JvmField var dwSize: Int = 0
        @JvmField var fReturnAuthenticated: Int = 0
        @JvmField var fReturnRemembered: Int = 0
        @JvmField var fReturnUnknown: Int = 0
        @JvmField var fReturnConnected: Int = 0
        @JvmField var fIssueInquiry: Int = 0
        @JvmField var cTimeoutMultiplier: Byte = 0
        @JvmField var hRadio: Pointer? = null

        init {
            dwSize = size()
        }
    }

    /** BLUETOOTH_DEVICE_INFO (the two SYSTEMTIMEs as 8 WORDs each). */
    @Structure.FieldOrder("dwSize", "address", "ulClassofDevice", "fConnected", "fRemembered", "fAuthenticated", "stLastSeen", "stLastUsed", "szName")
    internal class DeviceInfo : Structure() {
        @JvmField var dwSize: Int = 0
        @JvmField var address: Long = 0
        @JvmField var ulClassofDevice: Int = 0
        @JvmField var fConnected: Int = 0
        @JvmField var fRemembered: Int = 0
        @JvmField var fAuthenticated: Int = 0
        @JvmField var stLastSeen = ShortArray(8)
        @JvmField var stLastUsed = ShortArray(8)
        @JvmField var szName = CharArray(248)

        init {
            dwSize = size()
        }
    }

    /** CSADDR_INFO: the local and remote SOCKET_ADDRESS, socket type and protocol. */
    @Structure.FieldOrder("localAddr", "localLength", "localPadding", "remoteAddr", "remoteLength", "remotePadding", "iSocketType", "iProtocol")
    internal open class CsAddrInfo : Structure() {
        class ByReference : CsAddrInfo(), Structure.ByReference

        @JvmField var localAddr: Pointer? = null
        @JvmField var localLength: Int = 0
        // Each SOCKET_ADDRESS is padded to 16 bytes: without these iSocketType lands on offset 28
        @JvmField var localPadding: Int = 0
        @JvmField var remoteAddr: Pointer? = null
        @JvmField var remoteLength: Int = 0
        @JvmField var remotePadding: Int = 0
        @JvmField var iSocketType: Int = 0
        @JvmField var iProtocol: Int = 0
    }

    /** WSAQUERYSETW, as filled to register a Bluetooth service. */
    @Structure.FieldOrder(
        "dwSize", "lpszServiceInstanceName", "lpServiceClassId", "lpVersion", "lpszComment", "dwNameSpace",
        "lpNSProviderId", "lpszContext", "dwNumberOfProtocols", "lpafpProtocols", "lpszQueryString",
        "dwNumberOfCsAddrs", "lpcsaBuffer", "dwOutputFlags", "lpBlob"
    )
    internal class QuerySet : Structure() {
        @JvmField var dwSize: Int = 0
        @JvmField var lpszServiceInstanceName: WString? = null
        @JvmField var lpServiceClassId: Pointer? = null
        @JvmField var lpVersion: Pointer? = null
        @JvmField var lpszComment: WString? = null
        @JvmField var dwNameSpace: Int = 0
        @JvmField var lpNSProviderId: Pointer? = null
        @JvmField var lpszContext: WString? = null
        @JvmField var dwNumberOfProtocols: Int = 0
        @JvmField var lpafpProtocols: Pointer? = null
        @JvmField var lpszQueryString: WString? = null
        @JvmField var dwNumberOfCsAddrs: Int = 0
        @JvmField var lpcsaBuffer: CsAddrInfo.ByReference? = null
        @JvmField var dwOutputFlags: Int = 0
        @JvmField var lpBlob: Pointer? = null

        /** Memory the registration points to, kept reachable as long as the registration. */
        private val keep = mutableListOf<Any>()

        companion object {
            fun forService(bound: Memory): QuerySet {
                val guid = Memory(16).apply { write(0, guidBytes(SERVICE_UUID), 0, 16) }
                val addr = CsAddrInfo.ByReference().apply {
                    localAddr = bound
                    localLength = SOCKADDR_BTH_SIZE
                    // As in Microsoft's sample (bthcxn)
                    remoteAddr = bound
                    remoteLength = SOCKADDR_BTH_SIZE
                    iSocketType = SOCK_STREAM
                    iProtocol = BTHPROTO_RFCOMM
                    write()
                }
                return QuerySet().apply {
                    lpszServiceInstanceName = WString(SERVICE_NAME)
                    lpServiceClassId = guid
                    lpszComment = WString("Sincronizzazione di Paperclip")
                    dwNameSpace = NS_BTH
                    dwNumberOfCsAddrs = 1
                    lpcsaBuffer = addr
                    keep.addAll(listOf(guid, addr, bound))
                    dwSize = size()
                    write()
                }
            }
        }
    }

    // endregion
}
