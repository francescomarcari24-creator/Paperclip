package com.project.paperclip.desktop.organize

import com.google.gson.reflect.TypeToken
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.JsonStore
import com.project.paperclip.desktop.content.DesktopIndexer
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.util.LinkUrls
import com.project.paperclip.util.SocialEmbed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.util.UUID

// region Automatic rules

/** What a rule looks at (phone: `RuleCondition`). */
enum class RuleCondition(val label: String) {
    LINK_CONTAINS("Il link contiene"),
    TEXT_CONTAINS("Titolo o testo contiene"),
    TYPE_IS("Il tipo è")
}

/** What a rule does (phone: `RuleAction`). */
enum class RuleAction(val label: String) {
    MOVE_TO_FOLDER("Sposta nella cartella"),
    ADD_TAG("Aggiungi l'etichetta")
}

/** "When [condition] [value], [action] [targetId]" (phone: `AutoRule`). */
data class AutoRule(
    val id: String = UUID.randomUUID().toString(),
    val condition: RuleCondition?,
    val value: String?,
    val action: RuleAction?,
    val targetId: Long?
) {
    fun matches(item: ArchiveItem): Boolean {
        val needle = value?.trim().orEmpty()
        return when (condition) {
            RuleCondition.LINK_CONTAINS -> item.itemType == ItemType.LINK && needle.isNotEmpty() &&
                item.contentUrl?.contains(needle, ignoreCase = true) == true
            RuleCondition.TEXT_CONTAINS -> needle.isNotEmpty() &&
                (item.title.contains(needle, ignoreCase = true) || item.description?.contains(needle, ignoreCase = true) == true)
            RuleCondition.TYPE_IS -> item.itemType.name == needle
            null -> false
        }
    }
}

/**
 * Automatic rules (phone: `rules/AutoRules.kt`, same behavior): each new item that matches is
 * moved to a folder (only if it has none) or tagged, whoever created it, followed through Room's
 * invalidation tracker. "New" means an id above the last one looked at, so turning them on is not
 * retroactive ("Applica a tutto l'archivio" is). A rule doesn't touch `updatedAt`. Each device
 * has its own rules.
 */
@OptIn(FlowPreview::class)
class AutoRules(private val database: DesktopDatabase, private val repository: DesktopRepository, private val scope: CoroutineScope) {

    data class State(val enabled: Boolean = false, val rules: List<AutoRule> = emptyList(), val lastId: Long? = null)

    private val store = JsonStore("rules.json", object : TypeToken<State>() {}.type) { State() }
    val state: StateFlow<State> get() = store.value
    private val mutex = Mutex()

    fun setEnabled(enabled: Boolean) {
        store.update { it.copy(enabled = enabled) }
    }

    fun save(rules: List<AutoRule>) {
        store.update { it.copy(rules = rules) }
    }

    private fun rules() = store.value.value.rules.filter { it.condition != null && it.action != null && it.targetId != null }

    fun start() {
        scope.launch {
            database.invalidationTracker.createFlow("archive_items")
                // An import writes many rows: look once they are all in
                .debounce(1_000)
                .collect { runCatching { processNew() } }
        }
    }

    internal suspend fun processNew() = mutex.withLock {
        val all = repository.allItems()
        val maxId = all.maxOfOrNull { it.id } ?: 0L
        val current = store.value.value
        val lastId = current.lastId
        // First run, or off: nothing before now counts as new
        if (lastId != null && current.enabled && rules().isNotEmpty()) {
            all.filter { it.id > lastId && it.deletedAt == null }.forEach { apply(it.id, rules()) }
        }
        if (lastId == null || maxId > lastId) store.update { it.copy(lastId = maxId) }
    }

    /** "Applica a tutto l'archivio": returns how many items changed. */
    suspend fun applyToAll(): Int = mutex.withLock {
        val rules = rules()
        repository.allItems().filter { it.deletedAt == null }.count { apply(it.id, rules) }
    }

    private suspend fun apply(itemId: Long, rules: List<AutoRule>): Boolean {
        val details = database.archiveDao().getItemWithDetailsById(itemId) ?: return false
        var item = details.item
        val tagIds = details.tags.map { it.id }.toMutableSet()
        val folders = database.folderDao().getAllFolders().map { it.id }.toSet()
        val tags = database.tagDao().getAllTags().map { it.id }.toSet()
        var changed = false
        for (rule in rules.filter { it.matches(item) }) {
            val target = rule.targetId ?: continue
            when (rule.action) {
                RuleAction.MOVE_TO_FOLDER -> if (item.folderId == null && target in folders) {
                    item = item.copy(folderId = target)
                    changed = true
                }
                RuleAction.ADD_TAG -> if (target in tags && tagIds.add(target)) changed = true
                null -> Unit
            }
        }
        // updatedAt is left alone: a rule is not an edit, and each device applies its own
        if (changed) repository.saveItemWithTags(item, tagIds)
        return changed
    }
}

// endregion

// region RSS

/** A followed feed (phone: `FeedSubscription`). [seen]: ids of the entries already met. */
data class FeedSubscription(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String?,
    val seen: List<String>? = null,
    val lastError: String? = null
)

data class FeedEntry(val id: String, val title: String, val link: String, val summary: String?)
data class ParsedFeed(val title: String, val entries: List<FeedEntry>)

/**
 * RSS and Atom subscriptions (phone: `feeds/RssFeeds.kt`, same parsing and rules): new articles
 * arrive as links "Da leggere". A new subscription brings its [INITIAL_ENTRIES] newest articles,
 * then only what is published later; a link already saved is not added twice. Checked every
 * [State.intervalHours] while Paperclip runs. Subscriptions are per device, like on the phone:
 * following the same feed on both is harmless (a link isn't saved twice once synced).
 */
class RssFeeds(private val repository: DesktopRepository, private val scope: CoroutineScope) {

    data class State(val enabled: Boolean = false, val intervalHours: Int = 6, val feeds: List<FeedSubscription> = emptyList(), val lastRun: Long? = null)

    private val store = JsonStore("rss_feeds.json", object : TypeToken<State>() {}.type) { State() }
    val state: StateFlow<State> get() = store.value
    private val mutex = Mutex()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    fun setEnabled(enabled: Boolean) = store.update { it.copy(enabled = enabled) }
    fun setInterval(hours: Int) = store.update { it.copy(intervalHours = hours) }

    fun start() {
        scope.launch {
            while (isActive) {
                val s = store.value.value
                if (s.enabled && s.feeds.isNotEmpty() && System.currentTimeMillis() - (s.lastRun ?: 0L) >= s.intervalHours * HOUR_MS) {
                    runCatching { refreshAll() }
                }
                delay(CHECK_MS)
            }
        }
    }

    sealed interface AddResult {
        data class Added(val title: String, val imported: Int) : AddResult
        data object AlreadyFollowed : AddResult
        data object NotAFeed : AddResult
        data object Unreachable : AddResult
    }

    /** Follows the feed at [input]: the feed's address, or a site whose page links to it. */
    suspend fun subscribe(input: String): AddResult = mutex.withLock {
        val address = input.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        val (feedUrl, parsed) = try {
            discover(address) ?: return AddResult.NotAFeed
        } catch (e: Exception) {
            return AddResult.Unreachable
        }
        if (store.value.value.feeds.any { LinkUrls.samePage(it.url, feedUrl) }) return AddResult.AlreadyFollowed
        val imported = saveEntries(parsed.title, parsed.entries.take(INITIAL_ENTRIES))
        val subscription = FeedSubscription(url = feedUrl, title = parsed.title, seen = parsed.entries.map { it.id }.take(MAX_SEEN))
        store.update { it.copy(feeds = it.feeds + subscription) }
        AddResult.Added(parsed.title, imported)
    }

    fun unsubscribe(id: String) {
        store.update { s -> s.copy(feeds = s.feeds.filterNot { it.id == id }) }
    }

    /** Fetches every feed and adds what is new. */
    suspend fun refreshAll() = mutex.withLock {
        _running.value = true
        try {
            val updated = store.value.value.feeds.map { feed ->
                try {
                    val parsed = parseFeed(fetch(feed.url).second) ?: return@map feed.copy(lastError = "Il feed non si legge più")
                    val seen = feed.seen.orEmpty().toSet()
                    // Oldest first, so the feed's order is kept in the archive
                    val fresh = parsed.entries.filter { it.id !in seen }.reversed()
                    saveEntries(feed.title ?: parsed.title, fresh)
                    feed.copy(
                        title = feed.title ?: parsed.title,
                        seen = (parsed.entries.map { it.id } + feed.seen.orEmpty()).distinct().take(MAX_SEEN),
                        lastError = null
                    )
                } catch (e: Exception) {
                    feed.copy(lastError = "Non raggiungibile all'ultimo aggiornamento")
                }
            }
            store.update { s ->
                // Feeds removed meanwhile stay removed
                val current = s.feeds.map { it.id }.toSet()
                s.copy(feeds = updated.filter { it.id in current }, lastRun = System.currentTimeMillis())
            }
        } finally {
            _running.value = false
        }
    }

    private suspend fun saveEntries(feedTitle: String, entries: List<FeedEntry>): Int {
        if (entries.isEmpty()) return 0
        val existing = repository.linkUrls().map { LinkUrls.normalize(it) }.toMutableSet()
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
            .userAgent("Mozilla/5.0 (Windows NT 10.0) Paperclip RSS")
            .maxBodySize(5 * 1024 * 1024)
            .execute()
        response.url().toString() to response.body()
    }

    private suspend fun discover(address: String): Pair<String, ParsedFeed>? {
        val (finalUrl, body) = fetch(address)
        parseFeed(body)?.let { return finalUrl to it }
        val page = Jsoup.parse(body, finalUrl)
        val advertised = page.select("link[rel=alternate][type*=rss], link[rel=alternate][type*=atom]")
            .map { it.absUrl("href") }.filter { it.isNotBlank() }
        // Sites that don't point to their feed often have it at one of the usual addresses
        val root = URL(finalUrl).let { "${it.protocol}://${it.host}" }
        for (candidate in (advertised + COMMON_FEED_PATHS.map { root + it }).distinct()) {
            val (feedUrl, feedBody) = runCatching { fetch(candidate) }.getOrNull() ?: continue
            parseFeed(feedBody)?.let { return feedUrl to it }
        }
        return null
    }

    companion object {
        private const val INITIAL_ENTRIES = 3
        private const val MAX_SEEN = 300
        private const val TIMEOUT_MS = 20_000
        private const val HOUR_MS = 60 * 60 * 1000L
        private const val CHECK_MS = 10 * 60 * 1000L
        private val COMMON_FEED_PATHS = listOf("/feed", "/rss", "/feed.xml", "/rss.xml", "/atom.xml", "/index.xml", "/feed/rss")
        val INTERVAL_OPTIONS = listOf(2, 6, 12, 24)

        /** RSS 2.0, RSS 1.0 (RDF) or Atom; null when [xml] is none of them (phone: `RssFeeds.parseFeed`). */
        fun parseFeed(xml: String): ParsedFeed? {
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

        private fun summaryOf(raw: String?): String? =
            raw?.let { Jsoup.parse(it).text().trim() }?.takeIf { it.isNotEmpty() }
                ?.let { if (it.length > 280) it.take(277).trimEnd() + "…" else it }
    }
}

// endregion

// region Broken links

/**
 * Saved links that no longer work (phone: `linkcheck/LinkChecker.kt`, same verdicts): checked
 * once a week while Paperclip runs. "Non raggiungibile" after a 404/410, or after its domain
 * fails to resolve twice in a row; other errors keep the previous verdict; social posts and
 * videos are skipped. The verdict is kept with its URL, so editing the link clears it.
 */
class LinkChecker(private val repository: DesktopRepository, private val scope: CoroutineScope) {

    data class Entry(val url: String, val failures: Int, val checkedAt: Long)
    data class State(val entries: Map<Long, Entry> = emptyMap(), val lastRun: Long? = null)

    private enum class Verdict { OK, GONE, DOMAIN_GONE, UNKNOWN }

    private val store = JsonStore("link_check.json", object : TypeToken<State>() {}.type) { State() }
    val state: StateFlow<State> get() = store.value
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    private val mutex = Mutex()

    /** Item id to the URL found broken; broken only while the item's link is still that URL. */
    fun broken(state: State): Map<Long, String> = state.entries.filterValues { it.failures >= BROKEN_AFTER }.mapValues { it.value.url }

    fun start() {
        scope.launch {
            // A day after first use, then weekly, like the phone's periodic work
            if (store.value.value.lastRun == null) store.update { it.copy(lastRun = System.currentTimeMillis() - WEEK_MS + DAY_MS) }
            while (isActive) {
                if (System.currentTimeMillis() - (store.value.value.lastRun ?: 0L) >= WEEK_MS) runCatching { checkAll() }
                delay(HOUR_MS)
            }
        }
    }

    suspend fun checkAll() = mutex.withLock {
        _running.value = true
        try {
            val links = repository.linkItems().filter { item ->
                val url = item.contentUrl
                url != null && url.startsWith("http") && !SocialEmbed.isSocialLink(url) && !DesktopIndexer.isVideoLink(url)
            }
            val previous = store.value.value.entries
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
            store.update { State(updated, now) }
        } finally {
            _running.value = false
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
            } catch (_: IOException) {
                return@withContext Verdict.UNKNOWN
            } finally {
                connection.disconnect()
            }
        }
        Verdict.UNKNOWN
    }

    companion object {
        /** Failures in a row to call a link broken; 404 and 410 count as two at once. */
        const val BROKEN_AFTER = 2
        private const val TIMEOUT_MS = 15_000
        private const val MAX_REDIRECTS = 5
        private const val HOUR_MS = 60 * 60 * 1000L
        private const val DAY_MS = 24 * HOUR_MS
        private const val WEEK_MS = 7 * DAY_MS
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

        /** The Internet Archive's copies of a page, for a link that no longer works. */
        fun waybackUrl(url: String) = "https://web.archive.org/web/*/$url"
    }
}

// endregion
