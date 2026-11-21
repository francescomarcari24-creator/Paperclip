package com.project.paperclip.desktop.content

import com.google.gson.JsonParser
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.BackupImport
import com.project.paperclip.desktop.DesktopStorage
import com.project.paperclip.desktop.reader.Article
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopIndexerTest {

    @Test
    fun articleIsStoredLikeThePhone() {
        val content = DesktopIndexer.articleContent(7, "https://example.com/a", Article("Titolo", null, null, "<p>Uno <b>due</b></p>"))
        val json = JsonParser.parseString(content.articleJson).asJsonObject
        // ReaderMode.toJson: null fields are left out, not written as null
        assertEquals(setOf("title", "content"), json.keySet())
        // Whitespace collapsed for the search, as on the phone (forSearch)
        assertEquals("Titolo Uno due", content.text)
        assertEquals("https://example.com/a", content.sourceKey)
        assertNotNull(content.indexedAt)
        assertEquals("Titolo", Article.fromJson(content.articleJson)!!.title)
    }

    @Test
    fun videosAndSocialPostsAreNotArticles() {
        assertTrue(DesktopIndexer.isVideoLink("https://www.youtube.com/watch?v=x"))
        assertTrue(DesktopIndexer.isVideoLink("https://example.com/clip.mp4?x=1"))
        assertFalse(DesktopIndexer.isVideoLink("https://www.libero.it/tecnologia/articolo"))
    }

    /** With PAPERCLIP_NETWORK=1 and a backup: the links the phone made an offline copy of are found here too. */
    @Test(timeout = 300_000)
    fun extractsTheLinksThePhoneExtracted() = runBlocking {
        val path = System.getenv("PAPERCLIP_TEST_BACKUP")
        assumeTrue("PAPERCLIP_NETWORK / PAPERCLIP_TEST_BACKUP not set", System.getenv("PAPERCLIP_NETWORK") == "1" && !path.isNullOrBlank())
        System.setProperty("paperclip.dataDir", Files.createTempDirectory("paperclip-index").toString())
        BackupImport.import(File(path!!), System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD")?.takeIf { it.isNotEmpty() }?.toCharArray())
        val db = DesktopStorage.database
        val indexer = DesktopIndexer(db, this)
        var checked = 0
        db.archiveDao().getAllItems().filter { it.itemType == ItemType.LINK }.forEach { item ->
            val phone = Article.fromJson(db.itemContentDao().get(item.id)?.articleJson) ?: return@forEach
            val outcome = indexer.extract(item.contentUrl!!)
            println("${item.title}: $outcome".take(200))
            assertTrue("${item.contentUrl}: $outcome", outcome is DesktopIndexer.Outcome.Found)
            val pc = (outcome as DesktopIndexer.Outcome.Found).article
            // Same article: most of the phone's words are in the PC's copy
            val phoneWords = org.jsoup.Jsoup.parse(phone.content).text().split(' ').filter { it.length > 5 }.toSet()
            val pcText = org.jsoup.Jsoup.parse(pc.content).text()
            val found = phoneWords.count { it in pcText }
            println("  ${found}/${phoneWords.size} parole del telefono")
            assertTrue(found >= phoneWords.size * 0.8)
            checked++
        }
        println("Link controllati: $checked")
    }
}
