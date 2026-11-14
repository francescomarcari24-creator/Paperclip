package com.project.paperclip.desktop

import com.project.paperclip.desktop.data.DesktopDatabase
import java.io.File

/**
 * Where the desktop keeps the archive: %LOCALAPPDATA%\Paperclip, with the database and the
 * media folder side by side, like the phone's private storage. The system property
 * `paperclip.dataDir` points it elsewhere (tests, a second archive while developing).
 */
object DesktopStorage {

    val dataDir: File by lazy {
        System.getProperty("paperclip.dataDir")?.let { return@lazy File(it).apply { mkdirs() } }
        val base = System.getenv("LOCALAPPDATA")?.let(::File) ?: File(System.getProperty("user.home"), ".paperclip")
        File(base, "Paperclip").apply { mkdirs() }
    }

    /** Media files, named "media" like on the phone: backups and syncs recognize paths by it. */
    val mediaDir: File by lazy { File(dataDir, "media").apply { mkdirs() } }

    val database: DesktopDatabase by lazy { DesktopDatabase.open(File(dataDir, "paperclip.db")) }
}
