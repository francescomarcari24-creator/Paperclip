package com.project.paperclip.desktop.sync

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.backup.BackupArchive
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.sync.Http.readHead
import com.project.paperclip.desktop.sync.Http.writeHead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.Socket
import java.nio.file.Files

/**
 * Two PCs, each with its own archive, pair and sync over real sockets with the phone's
 * protocol: what a phone does with the PC goes through the same requests.
 */
class DesktopSyncTest {

    private class Device(name: String) {
        val dir: File = Files.createTempDirectory("paperclip-sync-$name").toFile()
        val media = File(dir, "media").apply { mkdirs() }
        val db = DesktopDatabase.open(File(dir, "paperclip.db"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val sync = DesktopSync(db, media, dir, scope)
        val repository = DesktopRepository(db, media) { items ->
            sync.deletedItems.record(items.map { DeletedItem.of(it, System.currentTimeMillis()) })
        }
        val peer get() = Peer("Paperclip_${sync.identity.deviceId}", sync.identity.deviceId, sync.identity.deviceName, "127.0.0.1", sync.port)
    }

    private val a = Device("a")
    private val b = Device("b")

    @After
    fun tearDown() {
        listOf(a, b).forEach { it.sync.stop(); it.scope.cancel(); it.db.close() }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timeout: $what" }
            Thread.sleep(50)
        }
    }

    private fun pair() {
        a.sync.requestPairing(b.peer)
        waitFor("codes") { a.sync.pendingPairing.value != null && b.sync.pendingPairing.value != null }
        assertEquals(a.sync.pendingPairing.value!!.code, b.sync.pendingPairing.value!!.code)
        a.sync.confirmPairing()
        b.sync.confirmPairing()
    }

    @Test
    fun unpairedRequestsAreRefused() {
        a.sync.start()
        Socket("127.0.0.1", a.sync.port).use { socket ->
            socket.getOutputStream().apply { writeHead("GET /sync HTTP/1.1", 0, mapOf(Protocol.HEADER_DEVICE to "intruso")); flush() }
            assertEquals(403, socket.getInputStream().buffered().readHead()!!.status)
        }
    }

    @Test
    fun pairsAndSyncsBothWays() = runBlocking {
        a.sync.start()
        b.sync.start()
        pair()
        assertNotNull(a.sync.trusted.byId(b.sync.identity.deviceId))
        assertNotNull(b.sync.trusted.byId(a.sync.identity.deviceId))

        // A: a note in a nested folder with a tag, and a photo; B: a checklist
        val parent = a.repository.saveFolder(Folder(name = "Lavoro"))
        val child = a.repository.saveFolder(Folder(name = "Idee", parentId = parent))
        val tag = a.repository.saveTag(Tag(name = "importante"))
        a.repository.saveItemWithTags(ArchiveItem(title = "Nota", description = "**ciao**", itemType = ItemType.NOTE, folderId = child, createdAt = 1000, updatedAt = 1000), listOf(tag))
        File(a.media, "photo_1.jpg").writeBytes(ByteArray(5000) { it.toByte() })
        a.repository.saveItemWithTags(ArchiveItem(title = "Foto", itemType = ItemType.PHOTO, contentUrl = BackupArchive.localMediaPath(a.media, "photo_1.jpg"), createdAt = 2000, updatedAt = 2000), emptyList())
        b.repository.saveItemWithTags(ArchiveItem(title = "Spesa", itemType = ItemType.CHECKLIST, checklistJson = "[]", createdAt = 3000, updatedAt = 3000), emptyList())

        assertTrue(a.sync.syncNow(b.peer))
        // B merges the pushed payload after answering
        waitFor("B merged") { runBlocking { b.db.archiveDao().getAllItems().size } == 3 }

        val onA = a.db.archiveDao().getAllItems().associateBy { it.title }
        val onB = b.db.archiveDao().getAllItems().associateBy { it.title }
        assertEquals(setOf("Nota", "Foto", "Spesa"), onA.keys)
        assertEquals(setOf("Nota", "Foto", "Spesa"), onB.keys)

        // Folder path, tag and media file arrived on B
        val noteOnB = b.db.archiveDao().getItemWithDetailsById(onB.getValue("Nota").id)!!
        val treeB = com.project.paperclip.data.model.FolderTree(b.db.folderDao().getAllFolders())
        assertEquals(listOf("Lavoro", "Idee"), treeB.pathOf(noteOnB.item.folderId!!))
        assertEquals(listOf("importante"), noteOnB.tags.map { it.name })
        assertEquals(5000L, File(b.media, "photo_1.jpg").length())
        assertTrue(onB.getValue("Foto").contentUrl!!.startsWith(b.media.absoluteFile.invariantSeparatorsPath))

        // An edit on B wins over the older copy on A
        b.repository.update(onB.getValue("Nota").copy(description = "modificata"))
        assertTrue(b.sync.syncNow(a.peer))
        waitFor("edit on A") { runBlocking { a.db.archiveDao().getAllItems().first { it.title == "Nota" }.description } == "modificata" }

        // Deleted for good on A: deleted on B too, and not sent back
        a.repository.deleteForever(listOf(a.db.archiveDao().getAllItems().first { it.title == "Spesa" }))
        assertTrue(a.sync.syncNow(b.peer))
        waitFor("deletion on B") { runBlocking { b.db.archiveDao().getAllItems().none { it.title == "Spesa" } } }
        assertTrue(b.sync.syncNow(a.peer))
        assertNull(a.db.archiveDao().getAllItems().firstOrNull { it.title == "Spesa" })
    }

    /** A phone found by scanning the hotspot has no id: pairing learns it, and sync works. */
    @Test
    fun pairsAndSyncsWithADeviceFoundWithoutItsId() = runBlocking {
        a.sync.start()
        b.sync.start()
        val scanned = b.peer.copy(serviceName = "hotspot:127.0.0.1", deviceId = "", name = "Telefono dell'hotspot", viaScan = true)
        a.sync.requestPairing(scanned)
        waitFor("codes") { a.sync.pendingPairing.value != null && b.sync.pendingPairing.value != null }
        assertEquals(b.sync.identity.deviceId, a.sync.pendingPairing.value!!.deviceId)
        a.sync.confirmPairing()
        b.sync.confirmPairing()
        assertNotNull(a.sync.trusted.byId(b.sync.identity.deviceId))
        b.repository.saveItemWithTags(ArchiveItem(title = "Dal telefono", itemType = ItemType.NOTE, createdAt = 5000, updatedAt = 5000), emptyList())
        assertTrue(a.sync.syncNow(scanned.copy(deviceId = b.sync.identity.deviceId)))
        assertTrue(a.db.archiveDao().getAllItems().any { it.title == "Dal telefono" })
    }

    /** A pairing saved with an empty id (version 1.0.1) still syncs, and gets its id back. */
    @Test
    fun repairsAPairingSavedWithoutId() = runBlocking {
        a.sync.start()
        b.sync.start()
        pair()
        val saved = a.sync.trusted.byId(b.sync.identity.deviceId)!!
        a.sync.trusted.remove(saved.deviceId)
        a.sync.trusted.add(saved.copy(deviceId = ""))
        b.repository.saveItemWithTags(ArchiveItem(title = "Riparato", itemType = ItemType.NOTE, createdAt = 6000, updatedAt = 6000), emptyList())
        val scanned = b.peer.copy(serviceName = "hotspot:127.0.0.1", deviceId = b.sync.identity.deviceId, viaScan = true)
        assertTrue(a.sync.syncNow(scanned))
        assertNotNull(a.sync.trusted.byId(b.sync.identity.deviceId))
        assertNull(a.sync.trusted.byId(""))
        assertTrue(a.db.archiveDao().getAllItems().any { it.title == "Riparato" })
    }

    @Test
    fun pairingCodeMatchesThePhonesFormula() {
        // Same derivation on both sides, as the phone's TrustedDevices.Pairing
        val requester = Pairing()
        val responder = Pairing()
        val r1 = requester.derive(responder.publicKey, requester.publicKey, responder.publicKey)
        val r2 = responder.derive(requester.publicKey, requester.publicKey, responder.publicKey)
        assertEquals(r1, r2)
        assertEquals(6, r1.code.length)
        assertEquals(64, r1.secret.length)
    }
}
