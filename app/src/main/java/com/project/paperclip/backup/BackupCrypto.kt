package com.project.paperclip.backup

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected backup files. The key comes from the password (PBKDF2), and the backup is
 * written in chunks, each sealed with AES-GCM: a backup with all the media can be hundreds of
 * MB, and a chunk is the most that is ever held in memory. Each chunk's nonce carries its
 * position and the last one is marked, so chunks can't be reordered, dropped or cut off.
 *
 * Layout: MAGIC, version, iterations (int), salt, nonce prefix, then chunks as
 * (length: int, ciphertext with tag).
 */
object BackupCrypto {

    /** Thrown on the first chunk: the password doesn't open this backup. */
    class WrongPasswordException : IOException("Password errata")

    /** Whether [header] (the first bytes of a file) starts like an encrypted backup. */
    fun isEncrypted(header: ByteArray): Boolean =
        header.size >= MAGIC.size && MAGIC.indices.all { header[it] == MAGIC[it] }

    /** Wraps [out]: what is written is encrypted; closing writes the last chunk and closes [out]. */
    fun encrypt(out: OutputStream, password: CharArray): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val noncePrefix = ByteArray(NONCE_PREFIX_SIZE).also(random::nextBytes)
        out.write(MAGIC)
        out.write(VERSION)
        out.write(ByteBuffer.allocate(4).putInt(ITERATIONS).array())
        out.write(salt)
        out.write(noncePrefix)
        return EncryptingStream(out, deriveKey(password, salt, ITERATIONS), noncePrefix)
    }

    /**
     * Wraps [input], positioned at the start of an encrypted backup. Reading throws
     * [WrongPasswordException] when [password] is not the right one.
     */
    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val data = DataInputStream(input)
        val magic = ByteArray(MAGIC.size).also(data::readFully)
        if (!isEncrypted(magic)) throw IOException("Non è un backup cifrato")
        val version = data.readUnsignedByte()
        if (version != VERSION) throw IOException("Versione del backup cifrato non supportata")
        val iterations = data.readInt()
        if (iterations !in 1..MAX_ITERATIONS) throw IOException("Backup cifrato danneggiato")
        val salt = ByteArray(SALT_SIZE).also(data::readFully)
        val noncePrefix = ByteArray(NONCE_PREFIX_SIZE).also(data::readFully)
        return DecryptingStream(data, deriveKey(password, salt, iterations), noncePrefix)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun cipher(mode: Int, key: SecretKey, noncePrefix: ByteArray, index: Int, last: Boolean): Cipher {
        val nonce = ByteBuffer.allocate(NONCE_PREFIX_SIZE + 4).put(noncePrefix).putInt(index).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(byteArrayOf(if (last) 1 else 0))
        }
    }

    private class EncryptingStream(
        private val out: OutputStream,
        private val key: SecretKey,
        private val noncePrefix: ByteArray
    ) : OutputStream() {
        private val buffer = ByteArray(CHUNK_SIZE)
        private var filled = 0
        private var index = 0
        private var closed = false

        override fun write(b: Int) {
            if (filled == buffer.size) writeChunk(last = false)
            buffer[filled++] = b.toByte()
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var offset = off
            var remaining = len
            while (remaining > 0) {
                if (filled == buffer.size) writeChunk(last = false)
                val count = minOf(remaining, buffer.size - filled)
                System.arraycopy(b, offset, buffer, filled, count)
                filled += count
                offset += count
                remaining -= count
            }
        }

        private fun writeChunk(last: Boolean) {
            val sealed = cipher(Cipher.ENCRYPT_MODE, key, noncePrefix, index++, last).doFinal(buffer, 0, filled)
            out.write(ByteBuffer.allocate(4).putInt(sealed.size).array())
            out.write(sealed)
            filled = 0
        }

        override fun flush() = out.flush()

        override fun close() {
            if (closed) return
            closed = true
            // Always a last chunk, even empty: without it a cut-off file would look complete
            out.use { writeChunk(last = true) }
        }
    }

    private class DecryptingStream(
        private val input: DataInputStream,
        private val key: SecretKey,
        private val noncePrefix: ByteArray
    ) : InputStream() {
        private var chunk = ByteArray(0)
        private var position = 0
        private var index = 0
        private var finished = false

        /** Reads the next chunk; false at the end of the backup. */
        private fun nextChunk(): Boolean {
            if (finished) return false
            val length = try {
                input.readInt()
            } catch (_: EOFException) {
                throw IOException("Backup cifrato incompleto")
            }
            if (length !in TAG_BITS / 8..CHUNK_SIZE + TAG_BITS / 8) throw IOException("Backup cifrato danneggiato")
            val sealed = ByteArray(length).also(input::readFully)
            // The last chunk can't be told from the others before opening it: try it as a middle one first
            chunk = open(sealed, last = false) ?: open(sealed, last = true)?.also { finished = true }
                ?: if (index == 0) throw WrongPasswordException() else throw IOException("Backup cifrato danneggiato")
            index++
            position = 0
            return true
        }

        private fun open(sealed: ByteArray, last: Boolean): ByteArray? = try {
            cipher(Cipher.DECRYPT_MODE, key, noncePrefix, index, last).doFinal(sealed)
        } catch (_: AEADBadTagException) {
            null
        }

        override fun read(): Int {
            while (position == chunk.size) if (!nextChunk()) return -1
            return chunk[position++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position == chunk.size) if (!nextChunk()) return -1
            val count = minOf(len, chunk.size - position)
            System.arraycopy(chunk, position, b, off, count)
            position += count
            return count
        }

        override fun close() = input.close()
    }

    private val MAGIC = "PCLIPENC".toByteArray(Charsets.US_ASCII)
    /** Bytes to read from a file to tell whether it is encrypted. */
    val HEADER_SIZE = MAGIC.size
    private const val VERSION = 1
    private const val ITERATIONS = 200_000
    private const val MAX_ITERATIONS = 10_000_000
    private const val SALT_SIZE = 16
    private const val NONCE_PREFIX_SIZE = 8
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val CHUNK_SIZE = 64 * 1024
}
