package com.project.paperclip.desktop

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.backup.AutoBackup
import com.project.paperclip.desktop.backup.BackupArchive
import com.project.paperclip.desktop.backup.DesktopBackup
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.export.DesktopExporter
import com.project.paperclip.desktop.sharing.DesktopSharePackage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

/** Backups, shared packages and exports written by the PC, in the phone's formats. */
class FileFormatsTest {

    private class Archive(name: String) {
        val dir: File = Files.createTempDirectory("paperclip-$name").toFile()
        val media = File(dir, "media").apply { mkdirs() }
        val db = DesktopDatabase.open(File(dir, "paperclip.db"))
        val repository = DesktopRepository(db, media)
    }

    /** A folder "Lavoro/Idee" with a tagged note and a photo, a link with a highlight, a private note. */
    private fun filled(): Archive = Archive("source").apply {
        runBlocking {
            val work = repository.saveFolder(Folder(name = "Lavoro"))
            val ideas = repository.saveFolder(Folder(name = "Idee", parentId = work))
            val tag = repository.saveTag(Tag(name = "importante"))
            repository.saveItemWithTags(ArchiveItem(title = "Nota", description = "**ciao**", itemType = ItemType.NOTE, folderId = ideas, createdAt = 1000), listOf(tag))
            File(media, "photo_1.jpg").writeBytes(ByteArray(2000) { it.toByte() })
            repository.saveItemWithTags(ArchiveItem(title = "Foto", itemType = ItemType.PHOTO, folderId = work, contentUrl = BackupArchive.localMediaPath(media, "photo_1.jpg"), createdAt = 2000), emptyList())
            val highlight = ArticleHighlight(text = "parola", start = 3, prefix = "una", suffix = " e")
            repository.saveItemWithTags(ArchiveItem(title = "Articolo", itemType = ItemType.LINK, contentUrl = "https://example.com/a", highlightsJson = ArticleHighlight.toJson(listOf(highlight)), createdAt = 3000), emptyList())
            repository.saveItemWithTags(ArchiveItem(title = "Segreto", itemType = ItemType.NOTE, folderId = work, isPrivate = true, createdAt = 4000), emptyList())
        }
    }

    @Test
    fun backupsAreReadBackWithAndWithoutPassword() = runBlocking {
        val source = filled()
        val backup = DesktopBackup(source.db, source.media)
        listOf(null, "segreta123").forEach { password ->
            val file = File(source.dir, "b-${password != null}.paperclip")
            backup.write(file, password?.toCharArray())
            assertEquals(password != null, BackupArchive.isEncrypted(file.inputStream()))
            val target = Archive("restore")
            val payload = BackupArchive.read(file.inputStream(), password?.toCharArray(), target.media)!!
            assertEquals(4, payload.items.size)
            assertEquals(2000L, File(target.media, "photo_1.jpg").length())
            assertEquals(DesktopSharePackage.Kind.BACKUP, DesktopSharePackage(target.db, target.media).inspect(file))
        }
    }

    @Test
    fun automaticBackupsKeepTheNewestThree() = runBlocking {
        val source = filled()
        val folder = Files.createTempDirectory("paperclip-auto").toFile()
        System.setProperty("paperclip.dataDir", Files.createTempDirectory("paperclip-settings").toString())
        val auto = AutoBackup(DesktopBackup(source.db, source.media), CoroutineScope(Dispatchers.Default))
        auto.setFolder(folder)
        repeat(5) {
            auto.runNow()
            Thread.sleep(1100) // names carry the second
        }
        val files = folder.listFiles()!!.map { it.name }.sorted()
        assertEquals(3, files.size)
        assertTrue(files.all { it.startsWith("paperclip_auto_") && it.endsWith(".paperclip") })
        assertEquals(null, auto.state.value.lastError)
    }

    @Test
    fun aSharedFolderIsMergedIntoAnotherArchive() = runBlocking {
        val source = filled()
        val work = source.db.folderDao().getAllFolders().first { it.name == "Lavoro" }
        val packages = DesktopSharePackage(source.db, source.media)
        val file = File(source.dir, "Lavoro.paperclip")
        packages.write(packages.ofFolder(work.id), "Lavoro", file)
        assertEquals(DesktopSharePackage.Kind.SHARE, packages.inspect(file))

        val target = Archive("target")
        val received = DesktopSharePackage(target.db, target.media)
        val summary = received.summary(file)
        assertEquals("Lavoro", summary.title)
        // The private note never leaves with its folder
        assertEquals(2, summary.itemCount)
        val result = received.import(file)
        assertEquals(2, result.added)
        val items = target.db.archiveDao().getAllItems().associateBy { it.title }
        assertEquals(setOf("Nota", "Foto"), items.keys)
        val tree = FolderTree(target.db.folderDao().getAllFolders())
        assertEquals(listOf("Lavoro", "Idee"), tree.pathOf(items.getValue("Nota").folderId!!))
        assertEquals(2000L, File(target.media, "photo_1.jpg").length())
        assertEquals(listOf("importante"), target.db.archiveDao().getItemWithDetailsById(items.getValue("Nota").id)!!.tags.map { it.name })
        // Imported again: nothing new
        assertEquals(0, received.import(file).added)
    }

    @Test
    fun exportsInOtherFormats() = runBlocking {
        val source = filled()
        val exporter = DesktopExporter(source.db)
        val zip = File(source.dir, "md.zip")
        assertEquals(3, exporter.exportMarkdown(zip).exported)
        ZipFile(zip).use { z ->
            val names = z.entries().toList().map { it.name }
            assertTrue(names.toString(), "Paperclip/Lavoro/Idee/Nota.md" in names)
            assertTrue("Paperclip/media/photo_1.jpg" in names)
            assertTrue(names.none { "Segreto" in it })
            val note = z.getInputStream(z.getEntry("Paperclip/Lavoro/Idee/Nota.md")).reader().readText()
            assertTrue(note, "tags: [\"importante\"]" in note && "**ciao**" in note)
        }
        val html = File(source.dir, "b.html")
        assertEquals(1, exporter.exportBookmarks(html).exported)
        assertTrue("https://example.com/a" in html.readText())
        val csv = File(source.dir, "h.csv")
        assertEquals(1, exporter.exportHighlightsCsv(csv).exported)
        assertNotNull(csv.readLines().firstOrNull { it.startsWith("parola,Articolo") })
    }
}
