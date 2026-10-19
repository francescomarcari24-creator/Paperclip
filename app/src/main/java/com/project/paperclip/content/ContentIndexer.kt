package com.project.paperclip.content

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.ui.video.VideoUrlUtil
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.ReaderMode
import com.project.paperclip.util.SocialEmbed
import com.project.paperclip.util.TextScanner
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Extracts what can be searched or read offline from items, in the background, into
 * [ItemContent]: the article of a link (offline copy), the text of a PDF, the text in a photo
 * (OCR, on the device). Links need the network, so they run in their own work.
 */
object ContentIndexer {

    /**
     * Indexes new and changed items as they are saved. Like the widgets, it watches the one Room
     * instance, so every writer (app, share sheet, watch, P2P sync, backup restore) is covered.
     */
    @OptIn(FlowPreview::class)
    fun observeChanges(context: Context, scope: CoroutineScope) {
        val appContext = context.applicationContext
        scope.launch {
            PaperclipDatabase.getDatabase(appContext).invalidationTracker
                .createFlow("archive_items", emitInitialState = true)
                .debounce(2000)
                .collect { schedule(appContext) }
        }
    }

    fun schedule(context: Context) {
        val workManager = WorkManager.getInstance(context)
        // KEEP: a running pass picks up items saved meanwhile, it loops until none is left
        workManager.enqueueUniqueWork(
            WORK_LOCAL,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ContentIndexWorker>().setInputData(workDataOf(KEY_LINKS to false)).build()
        )
        workManager.enqueueUniqueWork(
            WORK_LINKS,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ContentIndexWorker>()
                .setInputData(workDataOf(KEY_LINKS to true))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
        )
    }

    /**
     * Saves an article extracted by the in-app browser's reader mode: pages built by scripts
     * have none in their HTML, so the background extraction finds nothing there.
     */
    suspend fun saveArticle(context: Context, item: ArchiveItem, article: ReaderMode.Article) {
        val url = item.contentUrl ?: return
        PaperclipDatabase.getDatabase(context).itemContentDao().upsert(articleContent(item.id, url, article))
    }

    internal fun articleContent(itemId: Long, url: String, article: ReaderMode.Article): ItemContent {
        val json = ReaderMode.toJson(article)
        return ItemContent(
            itemId = itemId,
            sourceKey = url,
            text = ReaderMode.plainText(article).forSearch(),
            // A huge page would not fit a database row: keep it searchable, not readable offline
            articleJson = json.takeIf { it.length <= MAX_ARTICLE_CHARS },
            indexedAt = System.currentTimeMillis(),
            attemptedAt = System.currentTimeMillis()
        )
    }

    internal fun String.forSearch(): String? =
        replace(WHITESPACE, " ").trim().take(MAX_TEXT_CHARS).takeIf { it.isNotEmpty() }

    private val WHITESPACE = Regex("\\s+")

    internal const val KEY_LINKS = "links"
    private const val WORK_LOCAL = "content_index_local"
    private const val WORK_LINKS = "content_index_links"
    private const val MAX_TEXT_CHARS = 100_000
    private const val MAX_ARTICLE_CHARS = 1_000_000
}

class ContentIndexWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val dao = PaperclipDatabase.getDatabase(context).itemContentDao()

    override suspend fun doWork(): Result {
        val links = inputData.getBoolean(ContentIndexer.KEY_LINKS, false)
        val types = if (links) listOf(ItemType.LINK.name) else listOf(ItemType.PDF.name, ItemType.PHOTO.name)
        // Guards against an item that keeps coming back because its result can't be written
        val seen = mutableSetOf<Long>()
        while (!isStopped) {
            val retryBefore = System.currentTimeMillis() - RETRY_AFTER_MS
            val item = dao.nextToIndex(types, MAX_ATTEMPTS, retryBefore) ?: break
            if (!seen.add(item.id)) break
            runCatching { index(item) }.onFailure { Log.w("ContentIndexer", "Item ${item.id} not indexed", it) }
        }
        return Result.success()
    }

    private suspend fun index(item: ArchiveItem) {
        val source = item.contentUrl ?: return
        val previous = dao.get(item.id)?.takeIf { it.sourceKey == source }
        val now = System.currentTimeMillis()
        val done = ItemContent(itemId = item.id, sourceKey = source, indexedAt = now, attemptedAt = now)
        val failed = ItemContent(
            itemId = item.id,
            sourceKey = source,
            attempts = (previous?.attempts ?: 0) + 1,
            attemptedAt = now
        )
        val content = when (item.itemType) {
            ItemType.LINK -> indexLink(item.id, source, done, failed)
            // A local file that can't be read won't get better with retries
            ItemType.PDF -> runCatching { done.copy(text = pdfText(source)) }
                .getOrElse { failed.copy(attempts = MAX_ATTEMPTS) }
            ItemType.PHOTO -> runCatching { done.copy(text = photoText(source)) }
                .getOrElse { failed.copy(attempts = MAX_ATTEMPTS) }
            else -> done
        }
        dao.upsert(content)
    }

    private suspend fun indexLink(itemId: Long, url: String, done: ItemContent, failed: ItemContent): ItemContent {
        // Players and social posts have no article to save
        if (VideoUrlUtil.isVideoLink(url) || SocialEmbed.isSocialLink(url)) return done
        return when (val outcome = ArticleExtractor.extract(applicationContext, url)) {
            is ArticleExtractor.Outcome.Found -> ContentIndexer.articleContent(itemId, url, outcome.article)
            ArticleExtractor.Outcome.NotArticle -> done
            ArticleExtractor.Outcome.Failed -> failed
        }
    }

    /** The PDF's text layer; a scan has none, so its pages are read with OCR instead. */
    private suspend fun pdfText(path: String): String? {
        val file = FileStorageManager.resolveMediaFile(applicationContext, path) ?: return null
        val text = withContext(Dispatchers.IO) {
            PDFBoxResourceLoader.init(applicationContext)
            PDDocument.load(file).use { document ->
                val stripper = PDFTextStripper().apply { endPage = minOf(document.numberOfPages, MAX_PDF_PAGES) }
                with(ContentIndexer) { stripper.getText(document).forSearch() }
            }
        }
        return text ?: scannedPdfText(file)
    }

    /** OCR of the first [MAX_OCR_PAGES] pages, rendered on white like paper. */
    private suspend fun scannedPdfText(file: java.io.File): String? {
        val pages = mutableListOf<String>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                for (index in 0 until minOf(renderer.pageCount, MAX_OCR_PAGES)) {
                    val bitmap = renderer.openPage(index).use { page ->
                        val scale = OCR_PAGE_WIDTH.toFloat() / page.width
                        Bitmap.createBitmap(OCR_PAGE_WIDTH, (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(Color.WHITE)
                            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                    try {
                        pages += TextScanner.recognize(bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
        return with(ContentIndexer) { pages.joinToString("\n").forSearch() }
    }

    private suspend fun photoText(path: String): String? {
        val file = FileStorageManager.resolveMediaFile(applicationContext, path) ?: return null
        val bitmap = TextScanner.loadBitmap(applicationContext, Uri.fromFile(file)) ?: return null
        return try {
            with(ContentIndexer) { TextScanner.recognize(bitmap).forSearch() }
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val RETRY_AFTER_MS = 6 * 60 * 60 * 1000L
        const val MAX_PDF_PAGES = 300
        const val MAX_OCR_PAGES = 20
        /** Pixels across a page for OCR: an A4 page at about 190 dpi. */
        const val OCR_PAGE_WIDTH = 1600
    }
}
