package com.project.paperclip.desktop

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * "Avvia con Windows": Paperclip starts at login, straight into the notification area
 * ([MINIMIZED]), so it syncs, backs up and reminds without a window. A value under the user's
 * Run key, like other apps; nothing needs administrator rights.
 */
object WindowsStartup {
    const val MINIMIZED = "--minimized"
    private const val KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val VALUE = "Paperclip"

    /** The installed launcher; null when not running from the installed app (development). */
    val executable: File? get() = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { it.isFile }

    fun isEnabled(): Boolean = runReg("query", KEY, "/v", VALUE) == 0

    fun setEnabled(enabled: Boolean): Boolean {
        val exe = executable ?: return false
        return if (enabled) runReg("add", KEY, "/v", VALUE, "/t", "REG_SZ", "/d", "\"${exe.absolutePath}\" $MINIMIZED", "/f") == 0
        else runReg("delete", KEY, "/v", VALUE, "/f") == 0
    }

    private fun runReg(vararg args: String): Int = runCatching {
        val process = ProcessBuilder(listOf("reg.exe") + args).redirectErrorStream(true).start()
        process.inputStream.readAllBytes()
        if (process.waitFor(10, TimeUnit.SECONDS)) process.exitValue() else -1
    }.getOrDefault(-1)
}
