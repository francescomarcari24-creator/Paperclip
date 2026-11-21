package com.project.paperclip.desktop.reminder

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.data.DesktopRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId

class DesktopRemindersTest {

    private val zone = ZoneId.systemDefault()
    private fun at(day: Int, hour: Int, minute: Int) = LocalDateTime.of(2026, 11, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun nextTriggerLikeThePhone() {
        // Saturday 21 Nov 2026, 10:00
        val now = at(21, 10, 0)
        assertEquals(at(21, 10, 30), ReminderTimes.nextTrigger(10 * 60 + 30, 0, now))
        assertEquals(at(22, 9, 0), ReminderTimes.nextTrigger(9 * 60, 0, now))
        // Mondays only (bit 0)
        assertEquals(at(23, 9, 0), ReminderTimes.nextTrigger(9 * 60, 1, now))
        assertEquals("Ogni giorno alle 08:05", ReminderTimes.describe(8 * 60 + 5, ReminderTimes.ALL_DAYS, now))
    }

    @Test
    fun dueRemindersAreNotifiedAndOneOffsCleared() = runBlocking {
        val dir = Files.createTempDirectory("paperclip-reminders").toFile()
        val db = DesktopDatabase.open(File(dir, "paperclip.db"))
        val repository = DesktopRepository(db, File(dir, "media"))
        val once = repository.saveItemWithTags(ArchiveItem(title = "Una volta", itemType = ItemType.NOTE, reminderMinutes = 10 * 60 + 15), emptyList())
        val daily = repository.saveItemWithTags(ArchiveItem(title = "Ogni giorno", itemType = ItemType.NOTE, reminderMinutes = 10 * 60 + 20, reminderDays = ReminderTimes.ALL_DAYS), emptyList())
        repository.saveItemWithTags(ArchiveItem(title = "Più tardi", itemType = ItemType.NOTE, reminderMinutes = 18 * 60), emptyList())
        repository.saveItemWithTags(ArchiveItem(title = "Nel cestino", itemType = ItemType.NOTE, reminderMinutes = 10 * 60 + 15, deletedAt = 1), emptyList())

        val notified = mutableListOf<String>()
        val reminders = DesktopReminders(db, repository, CoroutineScope(Dispatchers.Default)) { notified += it.title }
        reminders.check(at(21, 10, 0), at(21, 10, 30))
        assertEquals(listOf("Una volta", "Ogni giorno"), notified.sorted().reversed())
        assertNull(db.archiveDao().getItemWithDetailsById(once)!!.item.reminderMinutes)
        assertEquals(10 * 60 + 20, db.archiveDao().getItemWithDetailsById(daily)!!.item.reminderMinutes)

        // The next half minute: nothing new
        notified.clear()
        reminders.check(at(21, 10, 30), at(21, 10, 31))
        assertEquals(emptyList<String>(), notified)
        db.close()
    }
}
