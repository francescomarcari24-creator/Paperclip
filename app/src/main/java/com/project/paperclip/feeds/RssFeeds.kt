package com.project.paperclip.feeds

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.util.LinkUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.util.UUID
import java.util.concurrent.TimeUnit

private val Context.rssStore: DataStore<Preferences> by preferencesDataStore(name = "rss_feeds")

/**
 * A followed feed. [seen]: ids of the entries already met (the newest ones), so each entry
 * becomes an item once. Fields are nullable for Gson, which ignores Kotlin defaults.
 */
data class FeedSubscription(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String?,
    val seen: List<String>? = null,
    val lastError: String? = null
)

/** One entry of a feed, as parsed. */
internal data class FeedEntry(val id: String, val title: String, val link: String, val summary: String?)

internal data class ParsedFeed(val title: String, val entries: List<FeedEntry>)

/**
 * RSS and Atom subscriptions, set in the settings: new articles arrive on their own as links
 * "Da leggere", like in Readwise Reader or Matter. Checked periodically (WorkManager, on any
 * network) while enabled. A new subscription brings in its [INITIAL_ENTRIES] newest articles;
 * after that only what is published later. A link already in the archive is not added twice.
 */
object RssFeeds {

    private val KEY_ENABLED = booleanPreferencesKey("enabled")
    private val KEY_INTERVAL_HOURS = intPreferencesKey("interval_hours")
    private val KEY_FEEDS = stringPreferencesKey("feeds")
    private val KEY_LAST_RUN = longPreferencesKey("last_run")
    private const val WORK_PERIODIC = "rss_feeds"
    private const val WORK_NOW = "rss_feeds_now"
    private const val INITIAL_ENTRIES = 3
    /** Entries remembered per feed: more than any feed lists at once. */
    private const val MAX_SEEN = 300
    private const val TIMEOUT_MS = 20_000
    private const val TAG = "RssFeeds"
    private val COMMON_FEED_PATHS = listOf("/feed", "/rss", "/feed.xml", "/rss.xml", "/atom.xml", "/index.xml", "/feed/rss")
    val INTERVAL_OPTIONS = listOf(2, 6, 12, 24)
    private val gson = Gson()
    private val listType = object : TypeToken<List<FeedSubscription>>() {}.type
    private val mutex = Mutex()

    fun enabledFlow(context: Context): Flow<Boolean> = context.rssStore.data.map { it[KEY_ENABLED] ?: false }
    fun intervalFlow(context: Context): Flow<Int> = context.rssStore.data.map { it[KEY_INTERVAL_HOURS] ?: 6 }
    fun feedsFlow(context: Context): Flow<List<FeedSubscription>> = context.rssStore.data.map { readFeeds(it) }
    fun lastRunFlow(context: Context): Flow<Long?> = context.rssStore.data.map { it[KEY_LAST_RUN] }

    fun isRunningFlow(context: Context): Flow<Boolean> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK_NOW)
            .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } }

    private fun readFeeds(prefs: Preferences): List<FeedSubscription> =
        prefs[KEY_FEEDS]?.let { runCatching { gson.fromJson<List<FeedSubscription>>(it, listType) }.getOrNull() }.orEmpty()

    suspend fun setEnabled(context: Context, enabled: Boolean) {
        context.rssStore.edit { it[KEY_ENABLED] = enabled }
        reschedule(context)
    }

    suspend fun setInterval(context: Context, hours: Int) {
        context.rssStore.edit { it[KEY_INTERVAL_HOURS] = hours }
        reschedule(context)
    }

    /** Keeps the periodic work in line with the settings; also called at startup. */
    suspend fun reschedule(context: Context) {
        val prefs = context.rssStore.data.first()
        val workManager = WorkManager.getInstance(context)
        if (prefs[KEY_ENABLED] != true) {
            workManager.cancelUniqueWork(WORK_PERIODIC)
            return
        }
        val hours = prefs[KEY_INTERVAL_HOURS] ?: 6
        val request = PeriodicWorkRequestBuilder<RssWorker>(hours.toLong(), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(hours.toLong(), TimeUnit.HOURS)
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun refreshNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<RssWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP, request)
    }

    sealed interface AddResult {
        data class Added(val title: String, val imported: Int) : AddResult
        data object AlreadyFollowed : AddResult
        data object NotAFeed : AddResult
        data object Unreachable : AddResult
    }

    /**
     * Follows the feed at [input]: the feed's own address, or a site whose page links to its
     * feed. Its newest [INITIAL_ENTRIES] articles are added right away.
     */
    suspend fun subscribe(context: Context, input: String): AddResult = mutex.withLock {
        val address = input.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        val (feedUrl, parsed) = try {
            discover(address) ?: return AddResult.NotAFeed
        } catch (e: Exception) {
            Log.w(TAG, "Subscribe failed for $address", e)
            return AddResult.Unreachable
        }
        val feeds = readFeeds(context.rssStore.data.first())
        if (feeds.any { LinkUrls.samePage(it.url, feedUrl) }) return AddResult.AlreadyFollowed
        val newest = parsed.entries.take(INITIAL_ENTRIES)
        val imported = saveEntries(context, parsed.title, newest)
        val subscription = FeedSubscription(
            url = feedUrl,
            title = parsed.title,
            seen = parsed.entries.map { it.id }.take(MAX_SEEN)
        )
        context.rssStore.edit { it[KEY_FEEDS] = gson.toJson(feeds + subscription) }
        AddResult.Added(parsed.title, imported)
    }

    suspend fun unsubscribe(context: Context, id: String) = mutex.withLock {
        context.rssStore.edit { prefs -> prefs[KEY_FEEDS] = gson.toJson(readFeeds(prefs).filterNot { it.id == id }) }
    }

    /** Fetches every feed and adds what is new. */
    internal suspend fun refreshAll(context: Context) = mutex.withLock {
        val feeds = readFeeds(context.rssStore.data.first())
        val updated = feeds.map { feed ->
            try {
                val parsed = parseFeed(fetch(feed.url).second) ?: return@map feed.copy(lastError = "Il feed non si legge più")
                val seen = feed.seen.orEmpty().toSet()
                // Oldest first, so the feed's order is kept in the archive
                val fresh = parsed.entries.filter { it.id !in seen }.reversed()
                saveEntries(context, feed.title ?: parsed.title, fresh)
                feed.copy(
                    title = feed.title ?: parsed.title,
                    seen = (parsed.entries.map { it.id } + feed.seen.orEmpty()).distinct().take(MAX_SEEN),
                    lastError = null
                )
            } catch (e: Exception) {
                Log.w(TAG, "Refresh failed for ${feed.url}", e)
                feed.copy(lastError = "Non raggiungibile all'ultimo aggiornamento")
            }
        }
        context.rssStore.edit { prefs ->
            // Feeds removed meanwhile stay removed
            val current = readFeeds(prefs).map { it.id }.toSet()
            prefs[KEY_FEEDS] = gson.toJson(updated.filter { it.id in current })
            prefs[KEY_LAST_RUN] = System.currentTimeMillis()
        }
    }

    /** Adds entries as unread links, skipping links already saved; returns how many were added. */
    private suspend fun saveEntries(context: Context, feedTitle: String, entries: List<FeedEntry>): Int {
        if (entries.isEmpty()) return 0
        val repository = ArchiveRepository(PaperclipDatabase.getDatabase(context))
        val existing = repository.getLinkUrls().map { LinkUrls.normalize(it) }.toMutableSet()
        var added = 0
        val now = System.currentTimeMillis()
        for (entry in entries) {
            if (!existing.add(LinkUrls.normalize(entry.link))) continue
            repository.saveItemWithTags(
                ArchiveItem(
                    title = entry.title.ifBlank { entry.link },
                    description = listOfNotNull("Dal feed: $feedTitle", entry.summary).joinToString("\n\n"),
                    itemType = ItemType.LINK,
                    contentUrl = entry.link,
                    createdAt = now,
                    updatedAt = now
                ),
                emptyList()
            )
            added++
        }
        return added
    }

    private suspend fun fetch(url: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val response = Jsoup.connect(url)
            .ignoreContentType(true)
            .timeout(TIMEOUT_MS)
            .userAgent("Mozilla/5.0 (Linux; Android 15) Paperclip RSS")
            .maxBodySize(5 * 1024 * 1024)
            .execute()
        response.url().toString() to response.body()
    }

    /** The feed at [address], or the one a site's page points to. */
    private suspend fun discover(address: String): Pair<String, ParsedFeed>? {
        val (finalUrl, body) = fetch(address)
        parseFeed(body)?.let { return finalUrl to it }
        val page = Jsoup.parse(body, finalUrl)
        val advertised = page.select("link[rel=alternate][type*=rss], link[rel=alternate][type*=atom]")
            .map { it.absUrl("href") }.filter { it.isNotBlank() }
        // Sites that don't point to their feed often have it at one of the usual addresses
        val root = java.net.URL(finalUrl).let { "${it.protocol}://${it.host}" }
        val candidates = (advertised + COMMON_FEED_PATHS.map { root + it }).distinct()
        for (candidate in candidates) {
            val (feedUrl, feedBody) = runCatching { fetch(candidate) }.getOrNull() ?: continue
            parseFeed(feedBody)?.let { return feedUrl to it }
        }
        return null
    }

    /** RSS 2.0, RSS 1.0 (RDF) or Atom; null when [xml] is none of them. */
    internal fun parseFeed(xml: String): ParsedFeed? {
        val head = xml.trimStart().take(1000).lowercase()
        if ("<rss" !in head && "<feed" !in head && "<rdf" !in head) return null
        val doc: Document = Jsoup.parse(xml, "", Parser.xmlParser())
        val atom = doc.selectFirst("feed") != null && doc.selectFirst("rss, channel") == null
        return if (atom) {
            val title = doc.selectFirst("feed > title")?.text().orEmpty()
            val entries = doc.select("entry").mapNotNull { entry ->
                val link = entry.select("link").firstOrNull { it.attr("rel").isEmpty() || it.attr("rel") == "alternate" }
                    ?.attr("href")?.trim()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
                FeedEntry(
                    id = entry.selectFirst("id")?.text()?.takeIf { it.isNotBlank() } ?: link,
                    title = entry.selectFirst("title")?.text().orEmpty().trim(),
                    link = link,
                    summary = summaryOf(entry.selectFirst("summary")?.text() ?: entry.selectFirst("content")?.text())
                )
            }
            ParsedFeed(title.ifBlank { "Feed" }, entries)
        } else {
            val title = doc.selectFirst("channel > title")?.text().orEmpty()
            val entries = doc.select("item").mapNotNull { item ->
                val link = (item.selectFirst("link")?.text()?.trim()?.takeIf { it.startsWith("http") }
                    ?: item.selectFirst("guid")?.text()?.trim()?.takeIf { it.startsWith("http") })
                    ?: return@mapNotNull null
                FeedEntry(
                    id = item.selectFirst("guid")?.text()?.takeIf { it.isNotBlank() } ?: link,
                    title = item.selectFirst("title")?.text().orEmpty().trim(),
                    link = link,
                    summary = summaryOf(item.selectFirst("description")?.text())
                )
            }
            ParsedFeed(title.ifBlank { "Feed" }, entries)
        }
    }

    /** The summary as plain text, short enough for a card. */
    private fun summaryOf(raw: String?): String? =
        raw?.let { Jsoup.parse(it).text().trim() }?.takeIf { it.isNotEmpty() }
            ?.let { if (it.length > 280) it.take(277).trimEnd() + "…" else it }

}

class RssWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        RssFeeds.refreshAll(applicationContext)
        return Result.success()
    }
}
