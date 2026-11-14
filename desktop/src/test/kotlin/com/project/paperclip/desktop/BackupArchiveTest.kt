package com.project.paperclip.desktop

import com.project.paperclip.backup.BackupCrypto
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.backup.BackupArchive
import com.project.paperclip.desktop.backup.BackupPayload
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class BackupArchiveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val password = "segreto1".toCharArray()

    /** A small archive with every kind of row, a nested folder and a media file. */
    private fun samplePayload(phoneMedia: String) = BackupPayload(
        folders = listOf(
            Folder(id = 1, name = "Lavoro", createdAt = 1000),
            Folder(id = 2, name = "Progetti", createdAt = 2000, parentId = 1)
        ),
        tags = listOf(Tag(id = 1, name = "idee"), Tag(id = 2, name = "urgente")),
        items = listOf(
            ArchiveItem(
                id = 1, title = "Una nota", description = "**grassetto**", itemType = ItemType.NOTE,
                folderId = 2, createdAt = 10, updatedAt = 20, isPinned = true
            ),
            ArchiveItem(
                id = 2, title = "Foto", itemType = ItemType.PHOTO, contentUrl = "$phoneMedia/foto.jpg",
                createdAt = 30, updatedAt = 40, reminderMinutes = 480, reminderDays = 0b0011111
            ),
            ArchiveItem(
                id = 3, title = "Link", itemType = ItemType.LINK, contentUrl = "https://example.com/a",
                createdAt = 50, updatedAt = 60, deletedAt = 70, readAt = 65, isPrivate = true
            ),
            ArchiveItem(
                id = 4, title = "Valigia", itemType = ItemType.CHECKLIST,
                checklistJson = """[{"id":"x","text":"Passaporto","isChecked":true}]""", createdAt = 80, updatedAt = 90
            )
        ),
        crossRefs = listOf(ItemTagCrossRef(1, 1), ItemTagCrossRef(1, 2), ItemTagCrossRef(3, 1)),
        contents = listOf(
            ItemContent(itemId = 2, sourceKey = "$phoneMedia/foto.jpg", text = "testo OCR", indexedAt = 100),
            ItemContent(itemId = 3, sourceKey = "https://example.com/a", articleJson = "{}", indexedAt = 110)
        )
    )

    /** A media folder named like the real ones ("media"), as backups and syncs expect. */
    private fun newMediaDir(): File = File(tmp.newFolder(), "media").apply { mkdirs() }

    private suspend fun DesktopDatabase.insertAll(payload: BackupPayload) =
        BackupArchive.restore(this, payload, newMediaDir()) { block -> inTransaction(block) }

    /** Backup written by one archive, read and restored into an empty one: the same rows come back. */
    @Test(timeout = 60_000)
    fun roundTripsThroughAnEncryptedFile() = runBlocking {
        val source = DesktopDatabase.inMemory()
        val payload = samplePayload(phoneMedia = "/data/user/0/com.project.paperclip/files/media")
        source.insertAll(payload)
        val sourceMedia = newMediaDir().also { File(it, "foto.jpg").writeText("jpeg") }

        val file = ByteArrayOutputStream()
        BackupArchive.write(file, BackupArchive.collect(source), sourceMedia.listFiles()!!.toList(), password)
        assertTrue(BackupArchive.isEncrypted(ByteArrayInputStream(file.toByteArray())))

        val targetMedia = newMediaDir()
        val read = BackupArchive.read(ByteArrayInputStream(file.toByteArray()), password, targetMedia)!!
        assertEquals("jpeg", File(targetMedia, "foto.jpg").readText())

        val target = DesktopDatabase.inMemory()
        BackupArchive.restore(target, read, targetMedia) { block -> target.inTransaction(block) }
        val restored = BackupArchive.collect(target)

        // The media path now points at the local media folder; everything else is unchanged
        val localPhoto = File(targetMedia, "foto.jpg").absoluteFile.invariantSeparatorsPath
        val expected = BackupArchive.collect(source).let { original ->
            original.copy(
                items = original.items.map { if (it.id == 2L) it.copy(contentUrl = localPhoto) else it },
                contents = original.contents!!.map { if (it.itemId == 2L) it.copy(sourceKey = localPhoto) else it }
            )
        }
        assertEquals(expected.folders.sortedBy { it.id }, restored.folders.sortedBy { it.id })
        assertEquals(expected.tags.sortedBy { it.id }, restored.tags.sortedBy { it.id })
        assertEquals(expected.items.sortedBy { it.id }, restored.items.sortedBy { it.id })
        assertEquals(expected.crossRefs.toSet(), restored.crossRefs.toSet())
        assertEquals(expected.contents!!.sortedBy { it.itemId }, restored.contents!!.sortedBy { it.itemId })
    }

    @Test(timeout = 60_000)
    fun plainBackupIsNotEncrypted() = runBlocking {
        val db = DesktopDatabase.inMemory()
        db.insertAll(samplePayload(phoneMedia = "/x/media"))
        val file = ByteArrayOutputStream()
        BackupArchive.write(file, BackupArchive.collect(db), emptyList(), password = null)
        assertFalse(BackupArchive.isEncrypted(ByteArrayInputStream(file.toByteArray())))
        val read = BackupArchive.read(ByteArrayInputStream(file.toByteArray()), null, tmp.newFolder())!!
        assertEquals(4, read.items.size)
    }

    /**
     * Media paths written on Windows (backslashes, drive letter) are recognized when restored,
     * and the restored path always uses "/", which older phone versions recognize as well.
     */
    @Test(timeout = 60_000)
    fun mediaPathsTravelBetweenPhoneAndDesktop() = runBlocking {
        assertEquals("a.jpg", BackupArchive.mediaFileName("/data/user/0/com.project.paperclip/files/media/a.jpg"))
        assertEquals("a.jpg", BackupArchive.mediaFileName("""C:\Users\x\Paperclip\media\a.jpg"""))
        assertEquals("a.jpg", BackupArchive.mediaFileName("C:/Users/x/Paperclip/media/a.jpg"))
        assertEquals(null, BackupArchive.mediaFileName("https://example.com/a.jpg"))

        val desktopItem = ArchiveItem(
            id = 1, title = "Foto dal PC", itemType = ItemType.PHOTO,
            contentUrl = """C:\Users\x\AppData\Local\Paperclip\media\pc.jpg"""
        )
        val db = DesktopDatabase.inMemory()
        val media = newMediaDir()
        val payload = BackupPayload(emptyList(), emptyList(), listOf(desktopItem), emptyList())
        BackupArchive.restore(db, payload, media) { block -> db.inTransaction(block) }
        val restored = db.archiveDao().getAllItems().single().contentUrl!!
        assertEquals(File(media, "pc.jpg").absoluteFile.invariantSeparatorsPath, restored)
        assertFalse(restored.contains('\\'))
        assertTrue(restored.contains("/media/"))
    }

    @Test(expected = BackupCrypto.WrongPasswordException::class)
    fun wrongPasswordIsReported() {
        val file = ByteArrayOutputStream()
        BackupArchive.write(file, samplePayload("/x/media"), emptyList(), password)
        BackupArchive.read(ByteArrayInputStream(file.toByteArray()), "sbagliata".toCharArray(), tmp.newFolder())
    }

    /**
     * A real backup made by the phone, outside the repo: set PAPERCLIP_TEST_BACKUP to its path
     * (and PAPERCLIP_TEST_BACKUP_PASSWORD if it is encrypted). Skipped otherwise. Restores it on
     * the desktop, writes it again and reads that back: no row may be lost or changed.
     */
    @Test(timeout = 300_000)
    fun realPhoneBackupRestoresAndRoundTrips() = runBlocking {
        val path = System.getenv("PAPERCLIP_TEST_BACKUP")
        assumeTrue("PAPERCLIP_TEST_BACKUP not set", !path.isNullOrBlank())
        val backup = File(path!!)
        val phonePassword = System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD")?.toCharArray()
        val encrypted = BackupArchive.isEncrypted(backup.inputStream())

        val media = newMediaDir()
        val payload = BackupArchive.read(backup.inputStream(), phonePassword.takeIf { encrypted }, media)!!
        val db = DesktopDatabase.inMemory()
        BackupArchive.restore(db, payload, media) { block -> db.inTransaction(block) }
        val restored = BackupArchive.collect(db)

        println(
            "Backup ${if (encrypted) "cifrato" else "in chiaro"}: ${payload.items.size} elementi " +
                "(${payload.items.groupingBy { it.itemType }.eachCount()}), ${payload.folders.size} cartelle, " +
                "${payload.tags.size} tag, ${payload.crossRefs.size} associazioni tag, " +
                "${payload.contents?.size ?: 0} contenuti estratti, ${media.listFiles()!!.size} file multimediali"
        )
        assertEquals(payload.folders.sortedBy { it.id }, restored.folders.sortedBy { it.id })
        assertEquals(payload.tags.sortedBy { it.id }, restored.tags.sortedBy { it.id })
        assertEquals(payload.crossRefs.toSet(), restored.crossRefs.toSet())
        assertEquals(payload.items.size, restored.items.size)
        assertEquals(
            payload.items.map { it.copy(contentUrl = null) }.sortedBy { it.id },
            restored.items.map { it.copy(contentUrl = null) }.sortedBy { it.id }
        )
        // Every media item points at a file that came with the backup
        restored.items.filter { it.contentUrl?.startsWith(media.invariantSeparatorsPath) == true }.forEach {
            assertTrue("manca ${it.contentUrl}", File(it.contentUrl!!).isFile)
        }

        // Written again by the desktop (encrypted) and read back: identical
        val again = ByteArrayOutputStream()
        BackupArchive.write(again, restored, media.listFiles()!!.toList(), password)
        val reread = BackupArchive.read(ByteArrayInputStream(again.toByteArray()), password, tmp.newFolder())!!
        assertEquals(restored.items.sortedBy { it.id }, reread.items.sortedBy { it.id })
        assertEquals(restored.contents.orEmpty().sortedBy { it.itemId }, reread.contents.orEmpty().sortedBy { it.itemId })
    }
}
