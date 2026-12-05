package com.project.paperclip.desktop.update

import com.google.gson.JsonParser
import com.project.paperclip.desktop.DesktopSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.time.LocalDate

/**
 * Checks GitHub Releases for a newer version, as the phone's `update/UpdateChecker` does: one
 * anonymous call to the public API, on request ("Verifica aggiornamenti") and on the first start
 * of the day. Nothing is downloaded or installed: the user gets the release page, with the MSI.
 */
object Updates {

    const val REPO = "francescomarcari24-creator/Paperclip"
    const val PROJECT_URL = "https://github.com/$REPO"
    const val RELEASES_URL = "$PROJECT_URL/releases"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val KEY_LAST_AUTO_CHECK_DAY = "updates.lastAutoCheckDay"

    /**
     * The installed version: `appVersion` in build.gradle.kts, passed as a system property; in
     * the installed app jpackage also sets its own. "0" only in tests.
     */
    val installedVersion: String = System.getProperty("paperclip.version")
        ?: System.getProperty("jpackage.app-version")
        ?: "0"

    data class Release(val version: String, val pageUrl: String, val notes: String)

    sealed interface Result {
        data class UpdateAvailable(val release: Release) : Result
        data object UpToDate : Result
        data class Failed(val message: String) : Result
    }

    suspend fun check(): Result = withContext(Dispatchers.IO) {
        try {
            val connection = URI(LATEST_RELEASE_API).toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "Paperclip-Windows")
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val release = parseRelease(connection.inputStream.bufferedReader().use { it.readText() })
                            ?: return@withContext Result.Failed("Risposta di GitHub non valida")
                        if (isNewer(release.version, installedVersion)) Result.UpdateAvailable(release) else Result.UpToDate
                    }
                    // No release published yet
                    HttpURLConnection.HTTP_NOT_FOUND -> Result.UpToDate
                    403, 429 -> Result.Failed("GitHub ha limitato le richieste, riprova più tardi")
                    else -> Result.Failed("GitHub non risponde (errore ${connection.responseCode})")
                }
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            Result.Failed("Impossibile contattare GitHub: controlla la connessione")
        }
    }

    /**
     * The automatic check, on the first start of the day: the update when there is one, else
     * null. The day counts as checked only once GitHub has answered, so a start without a
     * connection leaves it to the next one.
     */
    suspend fun dailyCheck(today: LocalDate = LocalDate.now()): Release? {
        if (DesktopSettings.get(KEY_LAST_AUTO_CHECK_DAY) == today.toString()) return null
        val result = check()
        if (result !is Result.Failed) DesktopSettings.set(KEY_LAST_AUTO_CHECK_DAY, today.toString())
        return (result as? Result.UpdateAvailable)?.release
    }

    /** The fields of a GitHub "latest release" answer that matter here, null when they are missing. */
    fun parseRelease(json: String): Release? = runCatching {
        val obj = JsonParser.parseString(json).asJsonObject
        val tag = obj.get("tag_name")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
        val page = obj.get("html_url")?.takeIf { it.isJsonPrimitive }?.asString ?: RELEASES_URL
        val notes = obj.get("body")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        Release(version = tag.trim().removePrefix("v").removePrefix("V"), pageUrl = page, notes = notes.trim())
    }.getOrNull()

    /**
     * Whether [candidate] is a later version than [current], comparing dot-separated numbers
     * ("1.10" > "1.9", "1.1" == "1.1.0"). A suffix such as "-beta" is ignored.
     */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** What a release says is new: the first section of its notes, without its own heading. */
    fun highlights(notes: String): String {
        val lines = notes.lines().dropWhile { it.isBlank() }
        val body = if (lines.firstOrNull()?.trimStart()?.startsWith("#") == true) lines.drop(1) else lines
        return body.takeWhile { !it.trimStart().startsWith("#") }
            .joinToString("\n") { line ->
                val trimmed = line.trimStart()
                if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) "• " + trimmed.drop(2) else line
            }
            .replace("**", "").replace("`", "")
            .trim()
    }

    private fun numbers(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+')
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
}
