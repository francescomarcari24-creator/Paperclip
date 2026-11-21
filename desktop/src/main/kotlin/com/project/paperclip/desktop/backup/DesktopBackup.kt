package com.project.paperclip.desktop.backup

import com.project.paperclip.desktop.DesktopSettings
import com.project.paperclip.desktop.Secrets
import com.project.paperclip.desktop.data.DesktopDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backups made on the PC, in the phone's format (`BackupManager`): restored on the phone like
 * its own, and the other way round. With the backup password set (the phone's "Proteggi i
 * backup con una password"), every backup is encrypted with `BackupCrypto`, as on the phone.
 */
class DesktopBackup(private val database: DesktopDatabase, private val mediaDir: File) {

    /** Writes a backup of the whole archive (trash included, like the phone's) into [target]. */
    suspend fun write(target: File, password: CharArray? = BackupPassword.get()) = withContext(Dispatchers.IO) {
        val payload = BackupArchive.collect(database)
        val media = payload.items.flatMap { listOf(it.contentUrl, it.previewImageUrl) }
            .mapNotNull { BackupArchive.mediaFileName(it) }
            .distinct()
            .map { File(mediaDir, it) }
            .filter { it.isFile }
        // Written beside it, then renamed: a half-written backup never takes the real name
        val part = File(target.parentFile, target.name + ".part")
        try {
            BackupArchive.write(part.outputStream(), payload, media, password)
            if (target.exists()) target.delete()
            check(part.renameTo(target)) { "Impossibile scrivere ${target.name}" }
        } finally {
            password?.fill(' ')
            part.delete()
        }
    }

    companion object {
        /** A name like the phone's: "paperclip_backup_20261121_103000.paperclip". */
        fun defaultName(encrypted: Boolean = BackupPassword.isSet()): String =
            "paperclip_backup_" + (if (encrypted) "criptato_" else "") +
                SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + ".paperclip"
    }
}

/**
 * The backup password, as on the phone (`BackupPassword`): set once, used for every backup and
 * tried first when restoring. Kept encrypted with the Windows login (DPAPI), because the
 * automatic backup runs with no one to ask.
 */
object BackupPassword {
    private const val KEY = "backupPassword"

    fun isSet(): Boolean = DesktopSettings.get(KEY) != null

    /** A copy of the password: the caller clears it when done. */
    fun get(): CharArray? = DesktopSettings.get(KEY)?.let { runCatching { Secrets.unprotect(it).toCharArray() }.getOrNull() }

    fun set(password: CharArray?) {
        DesktopSettings.set(KEY, password?.let { Secrets.protect(String(it)) })
    }
}

/**
 * The automatic backup (phone: `AutoBackup`): every [intervalDays] days a backup is written into
 * a folder chosen by the user (another disk, a synced cloud folder), named `paperclip_auto_*`,
 * and only the newest [KEEP_FILES] are kept. It runs while the app is open (also hidden in the
 * notification area) and catches up at start when one is overdue.
 */
class AutoBackup(private val backup: DesktopBackup, private val scope: CoroutineScope) {

    data class State(
        val enabled: Boolean,
        val folder: String?,
        val intervalDays: Int,
        val lastSuccess: Long?,
        val lastError: String?,
        val running: Boolean = false,
    )

    private val _state = MutableStateFlow(load())
    val state: StateFlow<State> = _state.asStateFlow()
    private val mutex = Mutex()

    private fun load() = State(
        enabled = DesktopSettings.get("autoBackup") == "true",
        folder = DesktopSettings.get("autoBackupFolder"),
        intervalDays = DesktopSettings.get("autoBackupDays")?.toIntOrNull() ?: 1,
        lastSuccess = DesktopSettings.get("autoBackupLast")?.toLongOrNull(),
        lastError = DesktopSettings.get("autoBackupError"),
    )

    fun start() {
        scope.launch {
            while (isActive) {
                val s = _state.value
                val due = s.enabled && s.folder != null &&
                    System.currentTimeMillis() - (s.lastSuccess ?: 0L) >= s.intervalDays * DAY_MS
                if (due) runNow()
                delay(CHECK_MS)
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        DesktopSettings.set("autoBackup", enabled.toString())
        _state.value = load()
        if (enabled && _state.value.folder != null) scope.launch { runNow() }
    }

    fun setFolder(folder: File) {
        DesktopSettings.set("autoBackupFolder", folder.absolutePath)
        _state.value = load()
    }

    fun setIntervalDays(days: Int) {
        DesktopSettings.set("autoBackupDays", days.toString())
        _state.value = load()
    }

    /** Writes a backup now into the chosen folder. */
    suspend fun runNow() = mutex.withLock {
        val folder = _state.value.folder?.let(::File) ?: return@withLock
        _state.value = _state.value.copy(running = true)
        val result = runCatching {
            check(folder.isDirectory) { "La cartella ${folder.path} non è più disponibile: sceglila di nuovo" }
            val name = FILE_PREFIX + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + FILE_SUFFIX
            backup.write(File(folder, name))
            removeOldBackups(folder)
        }
        result.onSuccess {
            DesktopSettings.set("autoBackupLast", System.currentTimeMillis().toString())
            DesktopSettings.set("autoBackupError", null)
        }.onFailure { e ->
            DesktopSettings.set("autoBackupError", e.message ?: e.javaClass.simpleName)
        }
        _state.value = load()
    }

    private fun removeOldBackups(folder: File) {
        folder.listFiles { f -> f.isFile && f.name.startsWith(FILE_PREFIX) && f.name.endsWith(FILE_SUFFIX) }
            .orEmpty()
            .sortedByDescending { it.name }
            .drop(KEEP_FILES)
            .forEach { it.delete() }
    }

    companion object {
        const val KEEP_FILES = 3
        private const val FILE_PREFIX = "paperclip_auto_"
        private const val FILE_SUFFIX = ".paperclip"
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val CHECK_MS = 15 * 60 * 1000L
    }
}
