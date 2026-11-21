package com.project.paperclip.desktop

import com.project.paperclip.desktop.backup.AutoBackup
import com.project.paperclip.desktop.backup.DesktopBackup
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.export.DesktopExporter
import com.project.paperclip.desktop.sharing.DesktopSharePackage
import com.project.paperclip.desktop.sync.DeletedItem
import com.project.paperclip.desktop.sync.DesktopSync
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.desktop.reminder.DesktopReminders
import com.project.paperclip.desktop.content.DesktopIndexer
import com.project.paperclip.desktop.importer.ExternalImporter
import com.project.paperclip.desktop.organize.AutoRules
import com.project.paperclip.desktop.organize.LinkChecker
import com.project.paperclip.desktop.organize.RssFeeds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Everything the app runs, built once like the phone's MainActivity wiring: they live as long as
 * the process (the window may be closed to the notification area while they keep working).
 */
class AppServices {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database = DesktopStorage.database
    val mediaDir = DesktopStorage.mediaDir

    val sync = DesktopSync(database, mediaDir, DesktopStorage.dataDir, scope)

    val repository = DesktopRepository(database, mediaDir) { items ->
        // Remembered so the sync deletes them on the other devices too
        val now = System.currentTimeMillis()
        sync.deletedItems.record(items.map { DeletedItem.of(it, now) })
    }

    val backup = DesktopBackup(database, mediaDir)
    val autoBackup = AutoBackup(backup, scope)
    val sharePackage = DesktopSharePackage(database, mediaDir)
    val exporter = DesktopExporter(database)

    /** What the notification area, notifications and other launches ask of the window. */
    val requests = MutableSharedFlow<UiRequest>(extraBufferCapacity = 32)

    val reminders = DesktopReminders(database, repository, scope) { requests.tryEmit(UiRequest.Reminder(it)) }
    val indexer = DesktopIndexer(database, scope)
    val rules = AutoRules(database, repository, scope)
    val rss = RssFeeds(repository, scope)
    val linkChecker = LinkChecker(repository, scope)
    val importer = ExternalImporter(database, repository, mediaDir)

    /** Starts what works in the background. */
    fun start() {
        runCatching { sync.start() }
        autoBackup.start()
        reminders.start()
        indexer.start()
        rules.start()
        rss.start()
        linkChecker.start()
    }

    fun stop() {
        sync.stop()
    }
}

/** Requests to the window from outside it. */
sealed interface UiRequest {
    data class OpenFiles(val files: List<File>) : UiRequest
    data class OpenItem(val itemId: Long) : UiRequest
    data object NewNote : UiRequest
    /** A reminder came due: notified, and shown in the window when it is open. */
    data class Reminder(val item: ArchiveItem) : UiRequest
}
