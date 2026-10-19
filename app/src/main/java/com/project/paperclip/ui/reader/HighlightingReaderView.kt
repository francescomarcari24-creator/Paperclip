package com.project.paperclip.ui.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.readaloud.ReadAloudText
import com.project.paperclip.util.AdBlocker
import com.project.paperclip.util.ReaderMode
import org.json.JSONObject
import org.json.JSONTokener

/** Controls the reader page from Compose; set once the page and its script are ready. */
class ReaderHighlighter internal constructor(private val webView: WebView) {
    fun apply(highlights: List<ArticleHighlight>, onMissing: (Int) -> Unit = {}) {
        webView.evaluateJavascript("pc.apply(${ArticleHighlight.toScriptJson(highlights)})") { result ->
            result?.toIntOrNull()?.let(onMissing)
        }
    }

    fun scrollTo(id: String) {
        webView.evaluateJavascript("pc.scrollTo(${JSONObject.quote(id)})", null)
    }

    /**
     * Marks the block being read aloud and keeps it in view: [index] in `ReadAloud.blocks` order,
     * -1 to clear the mark.
     */
    fun markSpoken(index: Int) {
        webView.evaluateJavascript(
            """
            (function(i){
                var sel=${JSONObject.quote(ReadAloudText.BLOCK_SELECTOR)};
                var old=document.querySelectorAll('.pc-speaking');
                for(var j=0;j<old.length;j++)old[j].classList.remove('pc-speaking');
                if(i<0)return;
                var all=document.getElementById('pc-article').querySelectorAll(sel);
                var blocks=[].filter.call(all,function(e){return !e.querySelector(sel)&&e.textContent.trim().length>0;});
                var el=blocks[i];
                if(el){el.classList.add('pc-speaking');el.scrollIntoView({block:'center',behavior:'smooth'});}
            })($index);
            """.trimIndent(),
            null
        )
    }
}

/** A selection to highlight, from the page's script: see `pc.selection` in highlights.js. */
data class SelectedPassage(val text: String, val start: Int, val prefix: String, val suffix: String)

/**
 * The offline article with highlights. JavaScript is on for the highlights script only: the
 * article must come through `ReaderMode.scriptFree`. Selecting text adds "Evidenzia" and "Nota"
 * to the selection menu; a tap on a highlight calls [onHighlightClick].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HighlightingReaderView(
    html: String,
    baseUrl: String,
    textZoom: Int,
    /** Applied in place when it changes: the page is built once from [html]. */
    style: ReaderMode.Style,
    onLinkClick: (String) -> Unit,
    onSelect: (SelectedPassage, withNote: Boolean) -> Unit,
    onHighlightClick: (String) -> Unit,
    onReady: (ReaderHighlighter) -> Unit,
    modifier: Modifier = Modifier,
    /** Fraction of the page to scroll to once loaded (where the reading stopped). */
    initialProgress: Float? = null,
    /** How far down the page the reader is, from 0 to 1, as it scrolls. */
    onProgress: (Float) -> Unit = {}
) {
    val currentOnLinkClick by rememberUpdatedState(onLinkClick)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnHighlightClick by rememberUpdatedState(onHighlightClick)
    val currentOnReady by rememberUpdatedState(onReady)
    val currentOnProgress by rememberUpdatedState(onProgress)
    AndroidView(
        factory = { ctx ->
            SelectionMenuWebView(ctx) { webView, withNote, done ->
                webView.evaluateJavascript("pc.selection()") { result ->
                    parseSelection(result)?.let { currentOnSelect(it, withNote) }
                    webView.evaluateJavascript("pc.clearSelection()", null)
                    done()
                }
            }.apply {
                tag = style
                setBackgroundColor(style.colors.background.toColorInt())
                setOnScrollChangeListener { view, _, scrollY, _, _ ->
                    val webView = view as WebView
                    // The page has initial-scale=1: a CSS pixel is a dp
                    val scrollable = webView.contentHeight * resources.displayMetrics.density - webView.height
                    if (scrollable > 0) currentOnProgress((scrollY / scrollable).coerceIn(0f, 1f))
                }
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                val script = highlightsScript(ctx)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString() ?: return true
                        if (url.startsWith(HIGHLIGHT_SCHEME)) {
                            currentOnHighlightClick(url.removePrefix(HIGHLIGHT_SCHEME))
                        } else {
                            currentOnLinkClick(url)
                        }
                        return true
                    }

                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? =
                        AdBlocker.intercept(ctx, request) ?: super.shouldInterceptRequest(view, request)

                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript(script) { currentOnReady(ReaderHighlighter(view)) }
                        initialProgress?.takeIf { it > 0f }?.let { fraction ->
                            view.evaluateJavascript(
                                "window.scrollTo(0, $fraction * (document.documentElement.scrollHeight - window.innerHeight))",
                                null
                            )
                        }
                    }
                }
                loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
            }
        },
        update = { webView ->
            webView.settings.textZoom = textZoom
            if (webView.tag != style) {
                webView.tag = style
                webView.setBackgroundColor(style.colors.background.toColorInt())
                webView.evaluateJavascript(ReaderMode.styleScript(style), null)
            }
        },
        onRelease = {
            it.stopLoading()
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        },
        modifier = modifier
    )
}

/**
 * Adds the highlight entries to the text selection menu. [onPick] gets the view, whether a
 * note was asked for, and the callback that closes the menu: the selection must still be
 * there when the script reads it, so the menu closes only after.
 */
@SuppressLint("ViewConstructor")
private class SelectionMenuWebView(
    context: Context,
    private val onPick: (WebView, Boolean, () -> Unit) -> Unit
) : WebView(context) {

    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? =
        super.startActionMode(wrap(callback), type)

    override fun startActionMode(callback: ActionMode.Callback): ActionMode? =
        super.startActionMode(wrap(callback))

    private fun wrap(callback: ActionMode.Callback) = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            val created = callback.onCreateActionMode(mode, menu)
            menu.add(Menu.NONE, MENU_HIGHLIGHT, 0, "Evidenzia")
            menu.add(Menu.NONE, MENU_NOTE, 1, "Nota")
            return created
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = callback.onPrepareActionMode(mode, menu)

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean = when (item.itemId) {
            MENU_HIGHLIGHT, MENU_NOTE -> {
                onPick(this@SelectionMenuWebView, item.itemId == MENU_NOTE) { mode.finish() }
                true
            }
            else -> callback.onActionItemClicked(mode, item)
        }

        override fun onDestroyActionMode(mode: ActionMode) = callback.onDestroyActionMode(mode)

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            if (callback is ActionMode.Callback2) callback.onGetContentRect(mode, view, outRect)
            else super.onGetContentRect(mode, view, outRect)
        }
    }

    private companion object {
        const val MENU_HIGHLIGHT = 0x7a01
        const val MENU_NOTE = 0x7a02
    }
}

private fun parseSelection(result: String?): SelectedPassage? = runCatching {
    // evaluateJavascript returns the JSON string encoded once more as JSON
    val json = JSONTokener(result ?: return null).nextValue() as? String ?: return null
    val obj = JSONObject(json)
    SelectedPassage(obj.getString("text"), obj.getInt("start"), obj.optString("prefix"), obj.optString("suffix"))
}.getOrNull()

@Volatile
private var cachedScript: String? = null

private fun highlightsScript(context: Context): String =
    cachedScript ?: context.assets.open("reader/highlights.js").bufferedReader().use { it.readText() }
        .replace("%CONTEXT%", ArticleHighlight.CONTEXT_LENGTH.toString())
        .also { cachedScript = it }

private const val HIGHLIGHT_SCHEME = "paperclip-highlight:"
