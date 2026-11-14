package com.project.paperclip.desktop

import com.project.paperclip.data.model.FolderTree
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The desktop's own import path, from the file to the feed the window shows, on a real phone
 * backup (PAPERCLIP_TEST_BACKUP, plus PAPERCLIP_TEST_BACKUP_PASSWORD if encrypted). The archive
 * goes to a temporary folder, never to the user's %LOCALAPPDATA%\Paperclip.
 */
class DesktopImportTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun useTemporaryArchive() {
            System.setProperty("paperclip.dataDir", Files.createTempDirectory("paperclip-test").toString())
        }
    }

    @Test(timeout = 300_000)
    fun importsAPhoneBackupIntoTheFeed() = runBlocking {
        val path = System.getenv("PAPERCLIP_TEST_BACKUP")
        assumeTrue("PAPERCLIP_TEST_BACKUP not set", !path.isNullOrBlank())
        val backup = File(path!!)
        val password = System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD")?.takeIf { it.isNotEmpty() }

        if (BackupImport.isEncrypted(backup)) {
            assertEquals(BackupImport.Result.PasswordNeeded, BackupImport.import(backup, null))
            assertEquals(BackupImport.Result.WrongPassword, BackupImport.import(backup, "sbagliata".toCharArray()))
        }
        val result = BackupImport.import(backup, password?.toCharArray())
        assertTrue("$result", result is BackupImport.Result.Success)

        val database = DesktopStorage.database
        val all = database.archiveDao().getAllItems()
        assertEquals((result as BackupImport.Result.Success).items, all.size)

        // The feed query the window runs: no archived or trashed items, pinned ones first
        val feed = database.archiveDao().getFilteredItemsFlow(null, emptyList(), 0, null, emptyList(), 0).first()
        assertEquals(all.count { !it.isArchived && it.deletedAt == null }, feed.size)
        assertEquals(feed.sortedByDescending { it.item.isPinned }.map { it.item.id }, feed.map { it.item.id })

        // Media point at the desktop's media folder, written with "/" and present on disk
        val mediaPrefix = DesktopStorage.mediaDir.absoluteFile.invariantSeparatorsPath + "/"
        val media = all.mapNotNull { it.contentUrl }.filter { it.startsWith(mediaPrefix) }
        media.forEach { assertTrue("manca $it", File(it).isFile) }
        assertTrue(all.none { it.contentUrl.orEmpty().contains('\\') })

        val folders = database.folderDao().getAllFolders()
        assertEquals(folders.size, FolderTree(folders).entries.size)
        println("Feed desktop: ${feed.size} elementi su ${all.size}, ${media.size} file multimediali, ${folders.size} cartelle")

        // Importing the same backup again replaces rows instead of duplicating them
        BackupImport.import(backup, password?.toCharArray())
        assertEquals(all.size, database.archiveDao().getAllItems().size)
        assertFalse(database.archiveDao().getAllItems().isEmpty())
    }
}
