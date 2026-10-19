package com.project.paperclip.ui.video

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.core.graphics.toColorInt
import com.project.paperclip.ui.reader.ReaderPreferences
import com.project.paperclip.ui.reader.ReaderSettings
import com.project.paperclip.ui.reader.ReaderSettingsSheet
import com.project.paperclip.ui.reader.readerStyle
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import com.project.paperclip.util.AdBlocker
import com.project.paperclip.util.ReaderMode
import com.project.paperclip.util.SocialEmbed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import java.io.File
import java.util.Locale

object VideoUrlUtil {
    fun getYouTubeVideoId(url: String): String? {
        val clean = url.trim()
        if (clean.contains("youtube.com/watch")) {
            return clean.toUri().getQueryParameter("v")
        }
        if (clean.contains("youtu.be/")) {
            val id = clean.substringAfterLast("/").substringBefore("?")
            if (id.isNotEmpty()) return id
        }
        if (clean.contains("youtube.com/shorts/")) {
            val id = clean.substringAfter("youtube.com/shorts/").substringBefore("?").substringBefore("/")
            if (id.isNotEmpty()) return id
        }
        if (clean.contains("youtube.com/embed/")) {
            val id = clean.substringAfter("youtube.com/embed/").substringBefore("?").substringBefore("/")
            if (id.isNotEmpty()) return id
        }
        return null
    }

    fun getTargetVideoUrl(pathOrUrl: String): String {
        val clean = pathOrUrl.trim()
        val ytId = getYouTubeVideoId(clean)
        if (ytId != null) {
            return "https://m.youtube.com/watch?v=$ytId"
        }
        if (clean.contains("vimeo.com/") && !clean.contains("player.vimeo.com")) {
            val videoId = clean.substringAfterLast("/").substringBefore("?")
            if (videoId.all { it.isDigit() } && videoId.isNotEmpty()) {
                return "https://player.vimeo.com/video/$videoId?autoplay=1"
            }
        }
        return clean
    }

    fun isDirectVideoFile(pathOrUrl: String): Boolean {
        if (!pathOrUrl.startsWith("http://") && !pathOrUrl.startsWith("https://")) {
            return true // Local file path
        }
        val lower = pathOrUrl.lowercase()
        return lower.endsWith(".mp4") || lower.endsWith(".m3u8") || lower.endsWith(".webm") ||
               lower.endsWith(".mkv") || lower.endsWith(".mov") || lower.endsWith(".3gp")
    }

    fun isVideoLink(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        return lower.contains("youtube.com") || lower.contains("youtu.be") ||
               lower.contains("vimeo.com") || SocialEmbed.isVideo(url) ||
               lower.contains("dailymotion.com") || lower.contains("twitch.tv") ||
               isDirectVideoFile(url)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InAppVideoViewerScreen(
    videoPath: String,
    title: String?,
    onBackClick: () -> Unit,
    /** Reader mode found an article on the page at this URL: lets the caller keep it offline. */
    onArticleExtracted: ((ReaderMode.Article, String) -> Unit)? = null
) {
    val context = LocalContext.current
    var isLoading by remember { mutableStateOf(true) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    val isDirect = VideoUrlUtil.isDirectVideoFile(videoPath)
    // TikTok and Instagram open in their official embed player: only the post, without the site around it
    val isSocial = !isDirect && SocialEmbed.isSocialLink(videoPath)
    var targetUrl by remember(videoPath) {
        mutableStateOf(if (isSocial) SocialEmbed.embedUrlFor(videoPath) else VideoUrlUtil.getTargetVideoUrl(videoPath))
    }
    if (isSocial && targetUrl == null) {
        // Short or share link: resolving it needs the network. If that fails, the plain page opens
        LaunchedEffect(videoPath) {
            targetUrl = SocialEmbed.embedUrl(videoPath) ?: videoPath
        }
    }
    // Reader mode only makes sense for web pages, not for video players
    val readerAvailable = !isDirect && !isSocial && !VideoUrlUtil.isVideoLink(videoPath)

    var readerArticle by remember { mutableStateOf<ReaderMode.Article?>(null) }
    var isExtracting by remember { mutableStateOf(false) }
    val readerPreferences = remember { ReaderPreferences(context) }
    val readerSettings = readerPreferences.flow.collectAsState(initial = ReaderSettings()).value
    var showReaderSettings by remember { mutableStateOf(false) }
    val readerStyle = readerStyle(readerSettings)
    val readerHtml = readerArticle?.let { article ->
        remember(article, readerStyle) { ReaderMode.buildHtml(article, readerStyle) }
    }
    val scope = rememberCoroutineScope()

    fun toggleReader() {
        if (readerArticle != null) {
            readerArticle = null
            return
        }
        val webView = webViewInstance ?: return
        isExtracting = true
        webView.evaluateJavascript(ReaderMode.extractionScript(context)) { result ->
            isExtracting = false
            val article = ReaderMode.parseResult(result)
            if (article != null) {
                readerArticle = article
                webView.url?.let { onArticleExtracted?.invoke(article, it) }
            } else {
                Toast.makeText(context, "Modalità lettura non disponibile per questa pagina", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler {
        when {
            readerArticle != null -> readerArticle = null
            webViewInstance?.canGoBack() == true -> webViewInstance?.goBack()
            else -> onBackClick()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Black
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            TopAppBar(
                title = {
                    Text(
                        text = title ?: "Lettore Video In-App",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.Default.Close, contentDescription = "Chiudi", tint = Color.White)
                    }
                },
                actions = {
                    if (readerHtml != null) {
                        IconButton(onClick = { showReaderSettings = true }) {
                            Icon(Icons.Default.FormatSize, contentDescription = "Aspetto del testo", tint = Color.White)
                        }
                    }
                    if (readerAvailable) {
                        val readerEnabled = !isLoading && !isExtracting
                        IconButton(onClick = ::toggleReader, enabled = readerEnabled) {
                            Icon(
                                imageVector = if (readerHtml != null) Icons.AutoMirrored.Filled.Article else Icons.AutoMirrored.Outlined.Article,
                                contentDescription = if (readerHtml != null) "Esci dalla modalità lettura" else "Modalità lettura",
                                tint = if (readerEnabled) Color.White else Color.Gray
                            )
                        }
                    }
                    if (!isDirect) {
                        IconButton(onClick = {
                            readerArticle = null
                            webViewInstance?.reload()
                        }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Ricarica", tint = Color.White)
                        }
                        IconButton(onClick = {
                            try {
                                val intent = Intent(Intent.ACTION_VIEW, videoPath.toUri())
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                Toast.makeText(context, "Impossibile aprire il link esterno", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Apri nel Browser", tint = Color.White)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black
                )
            )

            if ((isLoading || isExtracting) && !isDirect) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.DarkGray
                )
            }

            // Video / Web Player Container
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
                    .background(Color.Black)
                    // The player's own buttons (likes, share…) stay above the gesture bar
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                if (isDirect) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val videoUri = if (videoPath.startsWith("http://") || videoPath.startsWith("https://")) {
                                    videoPath.toUri()
                                } else {
                                    Uri.fromFile(File(videoPath))
                                }

                                val mediaController = MediaController(ctx)
                                mediaController.setAnchorView(this)
                                setMediaController(mediaController)

                                setVideoURI(videoUri)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                }
                            }
                        },
                        onRelease = { it.stopPlayback() },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (targetUrl == null) {
                    CircularProgressIndicator(color = Color.White)
                } else {
                    val pageUrl = targetUrl!!
                    // The page stays loaded under the reader, so leaving reader mode is instant
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                @SuppressLint("SetJavaScriptEnabled")
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.mediaPlaybackRequiresUserGesture = false
                                // Web pages never need the device's files, nor plain-http scripts on https pages
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                // Popups opened by scripts are almost always ads
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                settings.setSupportMultipleWindows(false)
                                // Third-party cookies are used almost only for cross-site tracking
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        isLoading = newProgress < 100
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        // In an embed, a tapped link (profile, "watch on…") leaves the
                                        // player for the full site: open it in the official app instead
                                        if (isSocial && request?.isForMainFrame == true && request.hasGesture()) {
                                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                                            return true
                                        }
                                        // Ad redirects (e.g. a tap on a hidden overlay) don't navigate away
                                        return AdBlocker.isAdUrl(ctx, request?.url?.toString())
                                    }

                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest
                                    ): WebResourceResponse? {
                                        // Official embeds carry no ads, and the block lists also catch
                                        // the hosts their players stream from
                                        if (isSocial) return super.shouldInterceptRequest(view, request)
                                        return AdBlocker.intercept(ctx, request) ?: super.shouldInterceptRequest(view, request)
                                    }

                                    override fun onPageCommitVisible(view: WebView?, url: String?) {
                                        super.onPageCommitVisible(view, url)
                                        if (!isSocial) view?.evaluateJavascript(AdBlocker.cosmeticScript, null)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        if (!isSocial) view?.evaluateJavascript(AdBlocker.cosmeticScript, null)
                                        if (url?.contains("youtube.com") == true) {
                                            view?.evaluateJavascript(
                                                """
                                                (function() {
                                                    var video = document.querySelector('video');
                                                    if (video) { video.play(); }
                                                })();
                                                """.trimIndent(),
                                                null
                                            )
                                        }
                                    }
                                }

                                // Embeds have a white page background: black like the player around them
                                if (isSocial) setBackgroundColor(android.graphics.Color.BLACK)
                                loadUrl(pageUrl)
                                webViewInstance = this
                            }
                        },
                        update = { webView ->
                            webViewInstance = webView
                        },
                        // Without this the page keeps running (timers, audio, memory) after closing
                        onRelease = { it.destroyCompletely() },
                        modifier = Modifier.fillMaxSize()
                    )

                    readerHtml?.let { html ->
                        ReaderView(
                            html = html,
                            baseUrl = webViewInstance?.url ?: pageUrl,
                            textZoom = readerSettings.textZoom,
                            backgroundColor = readerStyle.colors.background,
                            onLinkClick = { url ->
                                readerArticle = null
                                webViewInstance?.loadUrl(url)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    if (showReaderSettings) {
        ReaderSettingsSheet(
            settings = readerSettings,
            onChange = { scope.launch { readerPreferences.set(it) } },
            onDismiss = { showReaderSettings = false }
        )
    }
}

/**
 * Script-free WebView showing the article extracted by [ReaderMode]. With no scripts, a new
 * [html] (the reader style changed) is loaded again.
 */
@Composable
fun ReaderView(
    html: String,
    baseUrl: String,
    textZoom: Int,
    /** CSS color of the page, shown before it loads. */
    backgroundColor: String,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnLinkClick by rememberUpdatedState(onLinkClick)
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                tag = html
                setBackgroundColor(backgroundColor.toColorInt())
                // The article is static: no scripts, no access to the device
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        request?.url?.toString()?.let(currentOnLinkClick)
                        return true
                    }

                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? =
                        AdBlocker.intercept(ctx, request) ?: super.shouldInterceptRequest(view, request)
                }
                // The page's URL as base: relative image paths in the article still load
                loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
            }
        },
        update = { webView ->
            webView.settings.textZoom = textZoom
            if (webView.tag != html) {
                webView.tag = html
                webView.setBackgroundColor(backgroundColor.toColorInt())
                webView.loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
            }
        },
        onRelease = { it.destroyCompletely() },
        modifier = modifier
    )
}

private fun WebView.destroyCompletely() {
    stopLoading()
    onPause()
    (parent as? ViewGroup)?.removeView(this)
    removeAllViews()
    destroy()
}

internal fun Color.toCss(): String = String.format(Locale.ROOT, "#%06X", toArgb() and 0xFFFFFF)

