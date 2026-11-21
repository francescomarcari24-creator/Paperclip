package com.project.paperclip.desktop.sync

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/*
 * The phone's P2P sync protocol (app/.../util/P2PSyncManager.kt, sharing/TrustedDevices.kt,
 * SharedFolders.sign, DeletedItems), byte for byte: the PC is one more of the user's devices.
 * Those files need an Android Context, so the parts that travel over the wire are repeated here.
 * Any change to the protocol on the phone must be made here too.
 */

/** Database snapshot exchanged by peers (phone: `SyncPayload`). Media are fetched with GET /media/<name>. */
data class SyncPayload(
    val deviceId: String,
    val port: Int,
    val folders: List<Folder>,
    val tags: List<Tag>,
    val items: List<ArchiveItem>,
    val crossRefs: List<ItemTagCrossRef>,
    val contents: List<ItemContent>? = null,
    val deletedItems: List<DeletedItem>? = null
)

/** A pairing request or its answer (POST /pair/request). */
data class PairingMessage(val deviceId: String, val name: String, val publicKey: String)

/** An item deleted for good, passed on so the other devices delete it too (phone: `DeletedItem`). */
data class DeletedItem(
    val title: String,
    val createdAt: Long,
    val itemType: ItemType,
    val deletedAt: Long,
    val folderId: Long? = null
) {
    val identity: ItemIdentity get() = ItemIdentity(title, createdAt, itemType)

    companion object {
        fun of(item: ArchiveItem, deletedAt: Long) = DeletedItem(item.title, item.createdAt, item.itemType, deletedAt, item.folderId)
    }
}

/** What identifies an item across archives, where ids are local (phone: `sharing/ArchiveMerger.kt`). */
data class ItemIdentity(val title: String, val createdAt: Long, val itemType: ItemType) {
    val key: String get() = "$title|$createdAt"
    val instant: String get() = "$createdAt|${itemType.name}"
}

val ArchiveItem.identity: ItemIdentity get() = ItemIdentity(title, createdAt, itemType)

/**
 * Finds among [local] the same item as one of [remote]: by title and creation time or, when the
 * title was changed, by creation time and type if that points to a single item on both sides.
 */
class ItemMatcher<T>(local: List<T>, remote: List<ItemIdentity>, identityOf: (T) -> ItemIdentity) {
    private val byKey = local.associateBy { identityOf(it).key }
    private val unclaimedByInstant: Map<String, List<T>>
    private val remoteCountByInstant = remote.groupingBy { it.instant }.eachCount()

    init {
        val remoteKeys = remote.map { it.key }.toSet()
        unclaimedByInstant = local.filter { identityOf(it).key !in remoteKeys }.groupBy { identityOf(it).instant }
    }

    fun match(remote: ItemIdentity): T? {
        byKey[remote.key]?.let { return it }
        if (remoteCountByInstant[remote.instant] != 1) return null
        return unclaimedByInstant[remote.instant]?.singleOrNull()
    }
}

object Protocol {
    const val SERVICE_TYPE = "_paperclip-sync._tcp.local."
    const val SERVICE_PREFIX = "Paperclip_"
    const val ATTRIBUTE_NAME = "name"
    const val MAX_NAME_LENGTH = 60
    const val TIMEOUT_MS = 60_000
    const val CONNECT_TIMEOUT_MS = 5_000
    const val STATUS_OK = "HTTP/1.1 200 OK"
    const val STATUS_NOT_FOUND = "HTTP/1.1 404 Not Found"
    const val STATUS_FORBIDDEN = "HTTP/1.1 403 Forbidden"
    const val HEADER_DEVICE = "x-paperclip-device"
    const val HEADER_PORT = "x-paperclip-port"
    const val HEADER_TIME = "x-paperclip-time"
    const val HEADER_SIGNATURE = "x-paperclip-signature"
    /** Allowed clock difference between devices, and replay window of a signed request. */
    const val SIGNATURE_MAX_AGE_MS = 10 * 60 * 1000L

    /** HMAC-SHA256 of [message] with the hex [secret], as hex (phone: `SharedFolders.sign`). */
    fun sign(secret: String, message: String): String {
        val key = secret.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
        return mac.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    /** Headers proving a request comes from [deviceId], holder of [secret]. */
    fun signedHeaders(secret: String, deviceId: String, method: String, path: String, now: Long = System.currentTimeMillis()): Map<String, String> {
        val time = now.toString()
        return mapOf(HEADER_TIME to time, HEADER_SIGNATURE to sign(secret, "$method $path $time $deviceId"))
    }

    /** Whether the request was signed recently by [senderId] with [secret]. */
    fun HttpHead.isSignedBy(secret: String, senderId: String, method: String, path: String): Boolean {
        val time = headers[HEADER_TIME]?.toLongOrNull() ?: return false
        if (abs(System.currentTimeMillis() - time) > SIGNATURE_MAX_AGE_MS) return false
        val expected = sign(secret, "$method $path $time $senderId")
        val given = headers[HEADER_SIGNATURE] ?: return false
        return MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())
    }
}

/** One side of a pairing: its key pair until the shared key is derived (phone: `TrustedDevices.Pairing`). */
class Pairing {
    private val keyPair: KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    /** Public key to send to the other device (X.509, Base64). */
    val publicKey: String = Base64.getEncoder().encodeToString(keyPair.public.encoded)

    data class Result(val secret: String, val code: String)

    /** The key shared with the owner of [peerPublicKey], and the 6-digit code both screens show. */
    fun derive(peerPublicKey: String, requesterKey: String, responderKey: String): Result {
        val peer = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(peerPublicKey)))
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(keyPair.private)
            doPhase(peer, true)
            generateSecret()
        }
        val transcript = (requesterKey + "|" + responderKey).toByteArray(Charsets.UTF_8)
        val secret = MessageDigest.getInstance("SHA-256").run {
            update("paperclip-pair-key".toByteArray(Charsets.UTF_8))
            update(shared)
            digest(transcript)
        }
        shared.fill(0)
        val codeHash = MessageDigest.getInstance("SHA-256").digest(transcript)
        val code = (ByteBuffer.wrap(codeHash).int.toLong() and 0xFFFFFFFFL) % 1_000_000
        return Result(secret.joinToString("") { "%02x".format(it) }, "%06d".format(code))
    }
}

/** A request or response head; [headers] by lowercase name. */
class HttpHead(val firstLine: String, val contentLength: Long, val headers: Map<String, String>) {
    val status: Int? get() = firstLine.split(" ").getOrNull(1)?.toIntOrNull()
    val isOk: Boolean get() = status == 200
}

/** The phone's minimal HTTP framing: one request per connection, Content-Length always set. */
object Http {
    fun OutputStream.writeHead(firstLine: String, contentLength: Long, headers: Map<String, String> = emptyMap()) {
        val extra = headers.entries.joinToString("") { (name, value) -> "$name: $value\r\n" }
        write("$firstLine\r\nContent-Length: $contentLength\r\n$extra\r\n".toByteArray(Charsets.UTF_8))
    }

    fun InputStream.readHead(): HttpHead? {
        val firstLine = readLine() ?: return null
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine()
            if (line.isNullOrEmpty()) break
            val name = line.substringBefore(':', "").trim().lowercase()
            if (name.isNotEmpty()) headers[name] = line.substringAfter(':').trim()
        }
        return HttpHead(firstLine, headers["content-length"]?.toLongOrNull() ?: 0L, headers)
    }

    /** One CRLF-terminated line, byte by byte, so the body that follows stays unread. */
    private fun InputStream.readLine(): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val c = read()
            if (c == -1) return if (bytes.size() == 0) null else bytes.toString(Charsets.UTF_8.name())
            if (c == '\n'.code) return bytes.toString(Charsets.UTF_8.name())
            if (c != '\r'.code) bytes.write(c)
        }
    }

    fun InputStream.readBody(length: Long): String {
        val bytes = ByteArray(length.toInt())
        DataInputStream(this).readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    fun InputStream.copyExactly(out: OutputStream, length: Long) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var remaining = length
        while (remaining > 0) {
            val read = read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read == -1) throw IOException("Trasferimento interrotto")
            out.write(buffer, 0, read)
            remaining -= read
        }
    }
}
