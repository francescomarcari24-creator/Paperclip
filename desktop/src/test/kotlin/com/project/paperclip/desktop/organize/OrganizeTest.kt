package com.project.paperclip.desktop.organize

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.importer.ExternalImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread

class OrganizeTest {
    private lateinit var dir: File
    private lateinit var db: DesktopDatabase
    private lateinit var repository: DesktopRepository
    private val scope = CoroutineScope(Dispatchers.Default)

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("paperclip-organize").toFile()
        // Rules and checks keep their state next to the archive
        System.setProperty("paperclip.dataDir", dir.absolutePath)
        db = DesktopDatabase.open(File(dir, "paperclip.db"))
        repository = DesktopRepository(db, File(dir, "media").apply { mkdirs() })
    }

    @Test
    fun rulesApplyToNewItemsOnly() = runBlocking {
        val videos = repository.saveFolder(Folder(name = "Video"))
        val manual = repository.saveFolder(Folder(name = "Scelta a mano"))
        val recipe = repository.saveTag(Tag(name = "ricette"))
        val old = repository.saveItemWithTags(ArchiveItem(title = "Vecchio", itemType = ItemType.LINK, contentUrl = "https://youtube.com/watch?v=1"), emptyList())
        val rules = AutoRules(db, repository, scope)
        rules.save(listOf(
            AutoRule(condition = RuleCondition.LINK_CONTAINS, value = "youtube.com", action = RuleAction.MOVE_TO_FOLDER, targetId = videos),
            AutoRule(condition = RuleCondition.TEXT_CONTAINS, value = "torta", action = RuleAction.ADD_TAG, targetId = recipe),
        ))
        rules.setEnabled(true)
        rules.processNew() // first run: remembers where "new" starts

        val video = repository.saveItemWithTags(ArchiveItem(title = "Nuovo video", itemType = ItemType.LINK, contentUrl = "https://www.youtube.com/watch?v=2"), emptyList())
        val chosen = repository.saveItemWithTags(ArchiveItem(title = "Video in cartella", itemType = ItemType.LINK, contentUrl = "https://youtube.com/x", folderId = manual), emptyList())
        val cake = repository.saveItemWithTags(ArchiveItem(title = "Torta di mele", itemType = ItemType.NOTE, updatedAt = 1234), emptyList())
        rules.processNew()

        assertEquals(videos, db.archiveDao().getItemWithDetailsById(video)!!.item.folderId)
        assertEquals(manual, db.archiveDao().getItemWithDetailsById(chosen)!!.item.folderId)
        val cakeDetails = db.archiveDao().getItemWithDetailsById(cake)!!
        assertEquals(listOf("ricette"), cakeDetails.tags.map { it.name })
        assertEquals(1234L, cakeDetails.item.updatedAt)
        assertNull(db.archiveDao().getItemWithDetailsById(old)!!.item.folderId)
        // "Applica a tutto l'archivio" reaches the old one too
        assertEquals(1, rules.applyToAll())
        assertEquals(videos, db.archiveDao().getItemWithDetailsById(old)!!.item.folderId)
    }

    @Test
    fun parsesRssAndAtom() {
        val rss = RssFeeds.parseFeed("""<?xml version="1.0"?><rss version="2.0"><channel><title>Blog</title>
            <item><title>Uno</title><link>https://example.com/1</link><guid>a1</guid><description>&lt;p&gt;Ciao&lt;/p&gt;</description></item>
            </channel></rss>""")!!
        assertEquals("Blog", rss.title)
        assertEquals(listOf("https://example.com/1"), rss.entries.map { it.link })
        assertEquals("Ciao", rss.entries.single().summary)
        val atom = RssFeeds.parseFeed("""<feed xmlns="http://www.w3.org/2005/Atom"><title>Atom</title>
            <entry><id>x</id><title>Due</title><link rel="alternate" href="https://example.com/2"/></entry></feed>""")!!
        assertEquals(listOf("Due"), atom.entries.map { it.title })
        assertNull(RssFeeds.parseFeed("<html><body>no</body></html>"))
    }

    @Test
    fun importsBookmarksPocketAndKeep() = runBlocking {
        val importer = ExternalImporter(db, repository, File(dir, "media"))
        val bookmarks = File(dir, "bookmarks.html").apply {
            writeText("""<!DOCTYPE NETSCAPE-Bookmark-file-1><DL><p>
                <DT><H3>Lavoro</H3><DL><p><DT><A HREF="https://example.com/a" ADD_DATE="1700000000">A</A></DL><p>
                <DT><A HREF="https://example.com/b">B</A></DL><p>""")
        }
        assertEquals(2, importer.import(bookmarks).imported)
        val a = repository.allItems().first { it.title == "A" }
        assertEquals(listOf("Segnalibri", "Lavoro"), FolderTree(db.folderDao().getAllFolders()).pathOf(a.folderId!!))
        // Again: already there
        assertEquals(2, importer.import(bookmarks).skipped)

        val pocket = File(dir, "pocket.csv").apply { writeText("title,url,time_added,tags,status\nC,https://example.com/c,1700000000,x|y,archive\n") }
        assertEquals(1, importer.import(pocket).imported)
        val c = repository.allItems().first { it.title == "C" }
        assertNotNull(c.readAt)

        val keep = File(dir, "nota.json").apply {
            writeText("""{"title":"Spesa","createdTimestampUsec":1700000000000000,"listContent":[{"text":"latte","isChecked":true}],"labels":[{"name":"casa"}]}""")
        }
        assertEquals("Google Keep", importer.import(keep).source)
        val list = repository.allItems().first { it.title == "Spesa" }
        assertEquals(ItemType.CHECKLIST, list.itemType)
        assertTrue(list.checklistJson!!.contains("latte"))
    }

    @Test
    fun brokenLinksAreFoundAndOthersKept() = runBlocking {
        // A tiny server: /gone answers 404, anything else 200
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val request = socket.getInputStream().bufferedReader().readLine().orEmpty()
                    val status = if ("/gone" in request) "404 Not Found" else "200 OK"
                    socket.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
            }
        }
        val base = "http://127.0.0.1:${server.localPort}"
        val gone = repository.saveItemWithTags(ArchiveItem(title = "Sparito", itemType = ItemType.LINK, contentUrl = "$base/gone"), emptyList())
        val ok = repository.saveItemWithTags(ArchiveItem(title = "Vivo", itemType = ItemType.LINK, contentUrl = "$base/ok"), emptyList())
        val checker = LinkChecker(repository, scope)
        checker.checkAll()
        val broken = checker.broken(checker.state.value)
        assertEquals("$base/gone", broken[gone])
        assertNull(broken[ok])
        server.close()
    }
}
