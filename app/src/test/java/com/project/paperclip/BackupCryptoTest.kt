package com.project.paperclip

import com.project.paperclip.backup.BackupCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

class BackupCryptoTest {

    private fun encrypt(data: ByteArray, password: String): ByteArray {
        val out = ByteArrayOutputStream()
        BackupCrypto.encrypt(out, password.toCharArray()).use { it.write(data) }
        return out.toByteArray()
    }

    private fun decrypt(data: ByteArray, password: String): ByteArray =
        BackupCrypto.decrypt(ByteArrayInputStream(data), password.toCharArray()).use { it.readBytes() }

    @Test
    fun roundTripsEmptySmallAndMultiChunkData() {
        for (size in listOf(0, 1, 65_536, 200_000)) {
            val data = Random(size).nextBytes(size)
            val sealed = encrypt(data, "segreto1")
            assertTrue(BackupCrypto.isEncrypted(sealed))
            assertArrayEquals(data, decrypt(sealed, "segreto1"))
        }
    }

    @Test
    fun plainZipIsNotEncrypted() {
        assertFalse(BackupCrypto.isEncrypted(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0, 0, 0, 0)))
    }

    @Test
    fun wrongPasswordIsReported() {
        val sealed = encrypt(ByteArray(1000) { it.toByte() }, "segreto1")
        try {
            decrypt(sealed, "segreto2")
            fail("Expected WrongPasswordException")
        } catch (_: BackupCrypto.WrongPasswordException) {
        }
    }

    @Test
    fun truncatedBackupIsRejected() {
        val sealed = encrypt(Random(1).nextBytes(150_000), "segreto1")
        // Cut right after the first full chunk: what is left looks valid but the last chunk is missing
        val firstChunkEnd = 8 + 1 + 4 + 16 + 8 + 4 + 65_536 + 16
        try {
            decrypt(sealed.copyOf(firstChunkEnd), "segreto1")
            fail("Expected IOException")
        } catch (e: IOException) {
            assertFalse(e is BackupCrypto.WrongPasswordException)
        }
    }
}
