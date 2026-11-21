package com.project.paperclip.desktop.data

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The archive through [JdbcSQLiteDriver]: what Room does with it on the desktop. */
class JdbcSQLiteDriverTest {

    private fun note(title: String) = ArchiveItem(title = title, description = "**testo**", itemType = ItemType.NOTE)

    private fun file() = File(Files.createTempDirectory("paperclip-test").toFile(), "paperclip.db")

    @Test
    fun insertsReadsAndUpdates() = runBlocking {
        val db = DesktopDatabase.open(file())
        val dao = db.archiveDao()
        val first = dao.insertItem(note("Uno"))
        val second = dao.insertItem(note("Due").copy(description = null))
        assertEquals(first + 1, second)

        val loaded = dao.getItemWithDetailsById(first)!!.item
        assertEquals("**testo**", loaded.description)
        assertNull(dao.getItemWithDetailsById(second)!!.item.description)

        assertEquals(1, dao.updateItem(loaded.copy(title = "Uno bis", isPinned = true)))
        val updated = dao.getItemWithDetailsById(first)!!.item
        assertEquals("Uno bis", updated.title)
        assertEquals(true, updated.isPinned)
        db.close()
    }

    @Test
    fun committedTransactionKeepsRows() = runBlocking {
        val db = DesktopDatabase.open(file())
        db.inTransaction {
            db.archiveDao().insertItem(note("Uno"))
            db.archiveDao().insertItem(note("Due"))
        }
        assertEquals(2, db.archiveDao().getAllItems().size)
        db.close()
    }

    @Test
    fun failedTransactionRollsBack() = runBlocking {
        val db = DesktopDatabase.open(file())
        db.archiveDao().insertItem(note("Prima"))
        runCatching {
            db.inTransaction {
                db.archiveDao().insertItem(note("Annullata"))
                error("boom")
            }
        }
        assertEquals(listOf("Prima"), db.archiveDao().getAllItems().map { it.title })
        // The connection works again after the rollback
        db.archiveDao().insertItem(note("Dopo"))
        assertEquals(2, db.archiveDao().getAllItems().size)
        db.close()
    }

    @Test
    fun flowsFollowWrites() = runBlocking {
        val db = DesktopDatabase.open(file())
        db.archiveDao().insertItem(note("Uno"))
        assertEquals(1, db.archiveDao().getActiveItemsFlow().first().size)
        db.close()
    }

    @Test
    fun reopensAnExistingFile() = runBlocking {
        val file = file()
        DesktopDatabase.open(file).apply { archiveDao().insertItem(note("Uno")); close() }
        val again = DesktopDatabase.open(file)
        assertEquals(listOf("Uno"), again.archiveDao().getAllItems().map { it.title })
        again.close()
    }

    @Test
    fun worksInMemory() = runBlocking {
        val db = DesktopDatabase.inMemory()
        db.archiveDao().insertItem(note("Uno"))
        assertEquals(1, db.archiveDao().getAllItems().size)
        db.close()
    }
}
