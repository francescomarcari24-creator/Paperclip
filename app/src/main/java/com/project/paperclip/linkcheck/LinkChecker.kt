package com.project.paperclip.linkcheck

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.ui.video.VideoUrlUtil
import com.project.paperclip.util.SocialEmbed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

private val Context.linkCheckStore: DataStore<Preferences> by preferencesDataStore(name = "link_check")

/**
 * Finds saved links that no longer work, once a week (WorkManager, on any network). A page is
 * "non raggiungibile" when the server says it is gone (404, 410), or when its domain no longer
 * exists twice in a row (once could be a network hiccup). Anything else — errors, refusals of
 * automated requests, timeouts — leaves the previous verdict. Social posts and videos are left
 * out: those sites turn automated requests away. The verdict is kept with the URL it was made
 * for, so editing the link clears it.
 */
object LinkChecker {

    /** What is known about one link. [failures]: checks in a row that found it gone. */
    data class Entry(val url: String, val failures: Int, val checkedAt: Long)

    private enum class Verdict { OK, GONE, DOMAIN_GONE, UNKNOWN }

    private const val WORK_PERIODIC = "link_check"
    private const val WORK_NOW = "link_check_now"
    private val KEY_ENTRIES = stringPreferencesKey("entries")
    private val KEY_LAST_RUN = longPreferencesKey("last_run")
    private const val TIMEOUT_MS = 15_000
    private const val MAX_REDIRECTS = 5
    private const val TAG = "LinkChecker"
    private val gson = Gson()
    private val entriesType = object : TypeToken<Map<Long, Entry>>() {}.type

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<LinkCheckWorker>(7, TimeUnit.DAYS)
            .setConstraints(constraints())
            .setInitialDelay(1, TimeUnit.DAYS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** "Controlla ora" from the settings. */
    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<LinkCheckWorker>().setConstraints(constraints()).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP, request)
    }

    private fun constraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    fun isRunningFlow(context: Context): Flow<Boolean> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK_NOW)
            .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } }

    /** Item id → the URL found broken; an item is broken only while its link is still that URL. */
    fun brokenFlow(context: Context): Flow<Map<Long, String>> = context.linkCheckStore.data.map { prefs ->
        readEntries(prefs).filterValues { isBrokenEntry(it) }.mapValues { it.value.url }
    }

    fun lastRunFlow(context: Context): Flow<Long?> = context.linkCheckStore.data.map { it[KEY_LAST_RUN] }

    private fun isBrokenEntry(entry: Entry) = entry.failures >= BROKEN_AFTER

    /** Failures in a row to call a link broken; 404 and 410 count as two at once. */
    private const val BROKEN_AFTER = 2

    private fun readEntries(prefs: Preferences): Map<Long, Entry> =
        prefs[KEY_ENTRIES]?.let { runCatching { gson.fromJson<Map<Long, Entry>>(it, entriesType) }.getOrNull() }.orEmpty()

    internal suspend fun checkAll(context: Context) {
        val repository = ArchiveRepository(PaperclipDatabase.getDatabase(context))
        val links = repository.getLinkItems().filter { item ->
            val url = item.contentUrl
            url != null && url.startsWith("http") && !SocialEmbed.isSocialLink(url) && !VideoUrlUtil.isVideoLink(url)
        }
        val previous = readEntries(context.linkCheckStore.data.first())
        val now = System.currentTimeMillis()
        val updated = mutableMapOf<Long, Entry>()
        for (item in links) {
            val url = item.contentUrl ?: continue
            val before = previous[item.id]?.takeIf { it.url == url }
            val failures = when (check(url)) {
                Verdict.OK -> 0
                Verdict.GONE -> BROKEN_AFTER
                Verdict.DOMAIN_GONE -> (before?.failures ?: 0) + 1
                Verdict.UNKNOWN -> before?.failures ?: 0
            }
            updated[item.id] = Entry(url, failures, now)
        }
        // Links removed since are dropped with the rest
        context.linkCheckStore.edit { prefs ->
            prefs[KEY_ENTRIES] = gson.toJson(updated)
            prefs[KEY_LAST_RUN] = now
        }
    }

    private suspend fun check(url: String): Verdict = withContext(Dispatchers.IO) {
        var current = url
        repeat(MAX_REDIRECTS) {
            val connection = try {
                URL(current).openConnection() as HttpURLConnection
            } catch (_: Exception) {
                return@withContext Verdict.UNKNOWN
            }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                // Some servers answer bots differently: ask as a browser would
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty("Accept", "text/html,*/*")
                val code = connection.responseCode
                when {
                    code in 300..399 -> {
                        val location = connection.getHeaderField("Location") ?: return@withContext Verdict.UNKNOWN
                        current = URL(URL(current), location).toString()
                    }
                    code == 404 || code == 410 -> return@withContext Verdict.GONE
                    code in 200..299 -> return@withContext Verdict.OK
                    else -> return@withContext Verdict.UNKNOWN
                }
            } catch (_: UnknownHostException) {
                return@withContext Verdict.DOMAIN_GONE
            } catch (e: IOException) {
                Log.d(TAG, "Check failed for $current", e)
                return@withContext Verdict.UNKNOWN
            } finally {
                connection.disconnect()
            }
        }
        Verdict.UNKNOWN
    }

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

    /** The Internet Archive's copies of a page, for a link that no longer works. */
    fun waybackUrl(url: String) = "https://web.archive.org/web/*/$url"
}

class LinkCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        LinkChecker.checkAll(applicationContext)
        return Result.success()
    }
}
