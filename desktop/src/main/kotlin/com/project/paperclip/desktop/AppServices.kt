package com.project.paperclip.desktop

import com.project.paperclip.desktop.backup.AutoBackup
import com.project.paperclip.desktop.backup.DesktopBackup
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.export.DesktopExporter
import com.project.paperclip.desktop.sharing.DesktopSharePackage
import com.project.paperclip.desktop.sync.DeletedItem
import com.project.paperclip.desktop.sync.DesktopSync
import kotlinx.coroutines.CoroutineScope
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

    /** Starts what works in the background. */
    fun start() {
        runCatching { sync.start() }
        autoBackup.start()
    }

    fun stop() {
        sync.stop()
    }
}
