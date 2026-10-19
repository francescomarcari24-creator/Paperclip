package com.project.paperclip.content

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import com.project.paperclip.util.ReaderMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup
import kotlin.coroutines.resume

/**
 * Saves the article of a link for offline reading, in the background: the page's HTML is
 * downloaded, stripped of its scripts, and Readability (the same as the in-app reader mode)
 * runs on it in an offscreen WebView that can't load anything from the network.
 *
 * Pages built by scripts (some apps and social sites) have no article in their HTML: for those
 * the reader mode of the in-app browser saves the copy instead, see `ItemDetailScreen`.
 */
object ArticleExtractor {

    sealed interface Outcome {
        data class Found(val article: ReaderMode.Article) : Outcome
        /** The page loaded but isn't an article (home page, video, file): nothing to save. */
        data object NotArticle : Outcome
        /** Network or page error: worth another try later. */
        data object Failed : Outcome
    }

    private class Page(val url: String, val html: String)

    suspend fun extract(context: Context, url: String): Outcome {
        val page = try {
            download(url) ?: return Outcome.NotArticle
        } catch (e: Exception) {
            Log.w(TAG, "Download failed: $url", e)
            return Outcome.Failed
        }
        val article = withContext(Dispatchers.Main) {
            withTimeoutOrNull(READABILITY_TIMEOUT_MS) { runReadability(context.applicationContext, page) }
        }
        if (article == null) {
            Log.i(TAG, "No article found: $url")
            return Outcome.NotArticle
        }
        return Outcome.Found(article)
    }

    /** The page's HTML without scripts, or null when the URL isn't a web page. */
    private suspend fun download(url: String): Page? = withContext(Dispatchers.IO) {
        val response = Jsoup.connect(url)
            .userAgent(USER_AGENT)
            .timeout(DOWNLOAD_TIMEOUT_MS)
            .maxBodySize(MAX_PAGE_BYTES)
            .followRedirects(true)
            .execute()
        if (response.contentType()?.contains("html", ignoreCase = true) != true) return@withContext null
        val document = response.parse()
        // Readability only needs the markup; the page's own scripts must not run
        document.select("script, iframe, object, embed").remove()
        Page(response.url().toString(), document.outerHtml())
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runReadability(context: Context, page: Page): ReaderMode.Article? =
        suspendCancellableCoroutine { cont ->
            val webView = WebView(context)
            var destroyed = false
            fun destroy() {
                if (!destroyed) webView.destroy()
                destroyed = true
            }
            // Cancelled by the timeout, which runs on the main thread like the WebView
            cont.invokeOnCancellation { destroy() }
            webView.settings.apply {
                // Only for Readability: the page's scripts were removed above
                javaScriptEnabled = true
                // Nothing leaves the device: images, styles and fonts aren't needed to find the text
                blockNetworkLoads = true
                allowFileAccess = false
                allowContentAccess = false
            }
            webView.webViewClient = object : WebViewClient() {
                private var done = false

                override fun onPageFinished(view: WebView, url: String?) {
                    if (done || destroyed) return
                    done = true
                    view.evaluateJavascript(ReaderMode.extractionScript(context)) { result ->
                        destroy()
                        if (cont.isActive) cont.resume(ReaderMode.parseResult(result))
                    }
                }
            }
            // The page's URL as base: relative links and images in the article keep working
            webView.loadDataWithBaseURL(page.url, page.html, "text/html", "utf-8", null)
        }

    private const val TAG = "ArticleExtractor"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36"
    private const val DOWNLOAD_TIMEOUT_MS = 15_000
    private const val READABILITY_TIMEOUT_MS = 20_000L
    private const val MAX_PAGE_BYTES = 5 * 1024 * 1024
}
