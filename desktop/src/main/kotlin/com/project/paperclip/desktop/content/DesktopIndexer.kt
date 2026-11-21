package com.project.paperclip.desktop.content

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.reader.Article
import com.project.paperclip.desktop.ui.MediaFiles
import com.project.paperclip.util.SocialEmbed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.dankito.readability4j.extended.Readability4JExtended
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.jsoup.Jsoup

/**
 * What the phone's `ContentIndexer` does, on the PC: the offline copy of links (the article,
 * found with Readability like the phone's Readability.js) and the text of PDFs, both searchable,
 * in `ItemContent`. Same rules: a row is built from the item's current URL or file ([sourceKey]),
 * a failure is retried after [RETRY_AFTER_MS], at most [MAX_ATTEMPTS] times. What the phone
 * already extracted arrives with the sync and isn't done again. Photos (OCR) stay with the phone.
 */
@OptIn(FlowPreview::class)
class DesktopIndexer(private val database: DesktopDatabase, private val scope: CoroutineScope) {
    private val dao = database.itemContentDao()
    private val mutex = Mutex()

    /** Indexes now and after every change of the items (Room's invalidation tracker, like the phone). */
    fun start() {
        scope.launch {
            database.invalidationTracker.createFlow("archive_items", emitInitialState = false)
                .onStart { emit(emptySet()) }
                .debounce(CHANGE_DEBOUNCE_MS)
                .collect { runCatching { indexPending() } }
        }
    }

    suspend fun indexPending() = mutex.withLock {
        val seen = mutableSetOf<Long>()
        while (true) {
            val retryBefore = System.currentTimeMillis() - RETRY_AFTER_MS
            val item = dao.nextToIndex(listOf(ItemType.LINK.name, ItemType.PDF.name), MAX_ATTEMPTS, retryBefore) ?: break
            // Guards against an item that keeps coming back because its result can't be written
            if (!seen.add(item.id)) break
            runCatching { index(item) }
        }
    }

    private suspend fun index(item: ArchiveItem) {
        val source = item.contentUrl ?: return
        val previous = dao.get(item.id)?.takeIf { it.sourceKey == source }
        val now = System.currentTimeMillis()
        val done = ItemContent(itemId = item.id, sourceKey = source, indexedAt = now, attemptedAt = now)
        val failed = ItemContent(itemId = item.id, sourceKey = source, attempts = (previous?.attempts ?: 0) + 1, attemptedAt = now)
        val content = when (item.itemType) {
            ItemType.LINK -> when {
                // Players and social posts have no article to save
                isVideoLink(source) || SocialEmbed.isSocialLink(source) -> done
                else -> when (val outcome = extract(source)) {
                    is Outcome.Found -> articleContent(item.id, source, outcome.article)
                    Outcome.NotArticle -> done
                    Outcome.Failed -> failed
                }
            }
            // A local file that can't be read won't get better with retries
            ItemType.PDF -> runCatching { done.copy(text = pdfText(source)) }.getOrElse { failed.copy(attempts = MAX_ATTEMPTS) }
            else -> done
        }
        dao.upsert(content)
    }

    sealed interface Outcome {
        data class Found(val article: Article) : Outcome
        data object NotArticle : Outcome
        data object Failed : Outcome
    }

    /** The article of [url] (phone: `ArticleExtractor`): the page downloaded without scripts, then Readability. */
    suspend fun extract(url: String): Outcome = withContext(Dispatchers.IO) {
        val page = try {
            val response = Jsoup.connect(url)
                .userAgent(USER_AGENT)
                .timeout(DOWNLOAD_TIMEOUT_MS)
                .maxBodySize(MAX_PAGE_BYTES)
                .followRedirects(true)
                .execute()
            if (response.contentType()?.contains("html", ignoreCase = true) != true) return@withContext Outcome.NotArticle
            val document = response.parse()
            document.select("script, iframe, object, embed").remove()
            response.url().toString() to document.outerHtml()
        } catch (e: Exception) {
            return@withContext Outcome.Failed
        }
        val parsed = runCatching { Readability4JExtended(page.first, page.second).parse() }.getOrNull()
        val content = parsed?.content
        val text = parsed?.textContent.orEmpty()
        // As the phone's script: below this much text the page is not an article (home page, app)
        if (content.isNullOrBlank() || text.trim().length < MIN_TEXT_LENGTH) return@withContext Outcome.NotArticle
        Outcome.Found(
            Article(
                title = parsed.title?.takeIf { it.isNotBlank() } ?: "",
                byline = parsed.byline?.takeIf { it.isNotBlank() },
                siteName = null,
                content = content
            )
        )
    }

    companion object {
        const val MAX_ATTEMPTS = 3
        const val RETRY_AFTER_MS = 6 * 60 * 60 * 1000L
        private const val MAX_PDF_PAGES = 300
        private const val MAX_TEXT_CHARS = 100_000
        private const val MAX_ARTICLE_CHARS = 1_000_000
        private const val MIN_TEXT_LENGTH = 300
        private const val CHANGE_DEBOUNCE_MS = 2_000L
        private const val DOWNLOAD_TIMEOUT_MS = 15_000
        private const val MAX_PAGE_BYTES = 5 * 1024 * 1024
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
        private val WHITESPACE = Regex("\\s+")
        private val gson = Gson()

        /** The offline copy as the phone stores it (`ContentIndexer.articleContent`, `ReaderMode.toJson`). */
        fun articleContent(itemId: Long, url: String, article: Article): ItemContent {
            val json = JsonObject().apply {
                addProperty("title", article.title)
                article.byline?.let { addProperty("byline", it) }
                article.siteName?.let { addProperty("siteName", it) }
                addProperty("content", article.content)
            }.let(gson::toJson)
            val now = System.currentTimeMillis()
            return ItemContent(
                itemId = itemId,
                sourceKey = url,
                text = (article.title + "\n" + Jsoup.parse(article.content).text()).forSearch(),
                // A huge page would not fit a database row: keep it searchable, not readable offline
                articleJson = json.takeIf { it.length <= MAX_ARTICLE_CHARS },
                indexedAt = now,
                attemptedAt = now
            )
        }

        private fun String.forSearch(): String? = replace(WHITESPACE, " ").trim().take(MAX_TEXT_CHARS).takeIf { it.isNotEmpty() }

        private fun pdfText(path: String): String? {
            val file = MediaFiles.resolve(path) ?: return null
            return Loader.loadPDF(file).use { document ->
                PDFTextStripper().apply { endPage = minOf(document.numberOfPages, MAX_PDF_PAGES) }.getText(document).forSearch()
            }
        }

        /** The phone's `VideoUrlUtil.isVideoLink`. */
        fun isVideoLink(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val lower = url.lowercase()
            return "youtube.com" in lower || "youtu.be" in lower || "vimeo.com" in lower || SocialEmbed.isVideo(url) ||
                "dailymotion.com" in lower || "twitch.tv" in lower ||
                listOf(".mp4", ".webm", ".mov", ".m3u8", ".mkv").any { lower.substringBefore('?').endsWith(it) }
        }
    }
}
