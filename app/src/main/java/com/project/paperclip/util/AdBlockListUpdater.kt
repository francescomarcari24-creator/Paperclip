package com.project.paperclip.util

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/**
 * Keeps the upstream ad-block list fresh: when the current one is older than [UPDATE_INTERVAL_MS],
 * downloads StevenBlack/hosts again and saves its domains to [downloadedListFile]. On any failure,
 * or if the download doesn't look like a hosts list, the current list stays in use.
 */
class AdBlockListUpdater(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun updateIfStale() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lastUpdate = prefs.getLong(KEY_LAST_UPDATE, BUNDLED_LIST_DATE_MS)
        val lastAttempt = prefs.getLong(KEY_LAST_ATTEMPT, 0L)
        // Offline or failing: retry at most once a day, not on every launch
        if (now - lastUpdate < UPDATE_INTERVAL_MS || now - lastAttempt < RETRY_INTERVAL_MS) return@withContext
        prefs.edit { putLong(KEY_LAST_ATTEMPT, now) }

        val domains = download() ?: return@withContext
        val file = downloadedListFile(context)
        val temp = File(file.parentFile, "${file.name}.part")
        try {
            temp.bufferedWriter().use { writer -> domains.forEach { writer.write(it); writer.newLine() } }
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Impossibile salvare la lista aggiornata", e)
            temp.delete()
            return@withContext
        }
        prefs.edit { putLong(KEY_LAST_UPDATE, now) }
        AdBlocker.reload()
        Log.i(TAG, "Lista blocco annunci aggiornata: ${domains.size} domini")
    }

    /** Downloads and parses the hosts file; null if the request fails or the result looks wrong. */
    private fun download(): Set<String>? {
        val connection = (URL(SOURCE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val domains = HashSet<String>()
            var bytes = 0L
            connection.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    bytes += line.length + 1
                    if (bytes > MAX_DOWNLOAD_BYTES) return null
                    parseHostsLine(line)?.let(domains::add)
                }
            }
            domains.takeIf { it.size >= MIN_DOMAINS }
        } catch (e: Exception) {
            Log.w(TAG, "Download della lista blocco annunci non riuscito", e)
            null
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TAG = "AdBlocker"
        private const val SOURCE_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
        private const val PREFS_NAME = "adblock"
        private const val KEY_LAST_UPDATE = "last_update"
        private const val KEY_LAST_ATTEMPT = "last_attempt"
        private const val LIST_FILE = "adblock_hosts_downloaded.txt"

        private val UPDATE_INTERVAL_MS = TimeUnit.DAYS.toMillis(90)
        private val RETRY_INTERVAL_MS = TimeUnit.DAYS.toMillis(1)

        /** Date of the list bundled in assets: a fresh install waits three months from here. */
        private val BUNDLED_LIST_DATE_MS =
            LocalDate.of(2026, 10, 16).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        // Sanity limits: the real list has ~75k domains in ~2 MB
        private const val MIN_DOMAINS = 10_000
        private const val MAX_DOWNLOAD_BYTES = 20L * 1024 * 1024

        private val HOST_ENTRY = Regex("""^(?:0\.0\.0\.0|127\.0\.0\.1)\s+(\S+)$""")
        private val VALID_DOMAIN =
            Regex("""^(?=.{1,253}$)([a-z0-9_](?:[a-z0-9_-]{0,61}[a-z0-9])?\.)+[a-z][a-z0-9-]{0,62}$""")
        private val NOT_ADS = setOf("localhost", "localhost.localdomain", "local", "broadcasthost", "0.0.0.0")

        fun downloadedListFile(context: Context): File = File(context.filesDir, LIST_FILE)

        /** "0.0.0.0 ads.example.com" -> "ads.example.com"; null for comments and system entries. */
        internal fun parseHostsLine(line: String): String? {
            val entry = HOST_ENTRY.find(line.substringBefore('#').trim()) ?: return null
            val domain = entry.groupValues[1].lowercase().trimEnd('.')
            return domain.takeIf { it !in NOT_ADS && VALID_DOMAIN.matches(it) }
        }
    }
}
