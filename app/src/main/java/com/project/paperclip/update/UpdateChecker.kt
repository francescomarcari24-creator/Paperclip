package com.project.paperclip.update

import android.content.Context
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub Releases for a newer version of the app. Only on request ("Verifica
 * aggiornamenti" in Settings): one anonymous call to the public API, nothing is downloaded or
 * installed. The user gets the release page and installs the APK from there.
 */
object UpdateChecker {

    const val REPO = "francescomarcari24-creator/Paperclip"
    const val PROJECT_URL = "https://github.com/$REPO"
    const val RELEASES_URL = "$PROJECT_URL/releases"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO/releases/latest"

    /** A release on GitHub: its version (tag without "v"), page and release notes. */
    data class Release(val version: String, val pageUrl: String, val notes: String)

    sealed interface Result {
        data class UpdateAvailable(val release: Release) : Result
        data object UpToDate : Result
        data class Failed(val message: String) : Result
    }

    fun installedVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    private const val PREFS = "updates"
    private const val KEY_LAST_AUTO_CHECK_DAY = "last_auto_check_day"

    /**
     * The automatic check, on the first start of the day (past the lock screen): the update when
     * there is one, else null. The day counts as checked only once GitHub has answered, so a start
     * without a connection leaves it to the next one.
     */
    suspend fun dailyCheck(context: Context): Release? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = java.time.LocalDate.now().toString()
        if (prefs.getString(KEY_LAST_AUTO_CHECK_DAY, null) == today) return null
        val result = check(context)
        if (result !is Result.Failed) prefs.edit().putString(KEY_LAST_AUTO_CHECK_DAY, today).apply()
        return (result as? Result.UpdateAvailable)?.release
    }

    /**
     * What a release says is new, for the dialog: the first section of its notes (up to the next
     * Markdown heading), without that section's own heading.
     */
    fun highlights(notes: String): String {
        val lines = notes.lines().dropWhile { it.isBlank() }
        val body = if (lines.firstOrNull()?.trimStart()?.startsWith("#") == true) lines.drop(1) else lines
        return body.takeWhile { !it.trimStart().startsWith("#") }.joinToString("\n").trim()
    }

    suspend fun check(context: Context): Result = withContext(Dispatchers.IO) {
        val installed = installedVersion(context)
        try {
            val connection = URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "Paperclip-Android")
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val release = parseRelease(connection.inputStream.bufferedReader().use { it.readText() })
                            ?: return@withContext Result.Failed("Risposta di GitHub non valida")
                        if (isNewer(release.version, installed)) Result.UpdateAvailable(release) else Result.UpToDate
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

    private fun numbers(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+')
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
}
