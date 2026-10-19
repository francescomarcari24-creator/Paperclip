package com.project.paperclip.ui.reader

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.net.toUri
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.ui.video.READER_ZOOM_MAX
import com.project.paperclip.ui.video.READER_ZOOM_MIN
import com.project.paperclip.ui.video.READER_ZOOM_STEP
import com.project.paperclip.ui.video.toCss
import com.project.paperclip.util.ReaderMode

/**
 * The saved copy of a link's article, readable without a connection. Selected text can be
 * highlighted and annotated; the highlights are saved on the item through [onHighlightsChange].
 * [scrollToHighlight]: a highlight to show as soon as the page is ready.
 */
@Composable
fun OfflineReaderScreen(
    article: ReaderMode.Article,
    url: String?,
    highlights: List<ArticleHighlight>,
    onHighlightsChange: (List<ArticleHighlight>) -> Unit,
    onBackClick: () -> Unit,
    scrollToHighlight: String? = null
) {
    val context = LocalContext.current
    var textZoom by remember { mutableIntStateOf(100) }
    var highlighter by remember { mutableStateOf<ReaderHighlighter?>(null) }
    var editing by remember { mutableStateOf<ArticleHighlight?>(null) }
    var showList by remember { mutableStateOf(false) }
    // Shown at once; the saved list comes back through [highlights] a moment later
    var current by remember { mutableStateOf(highlights) }
    LaunchedEffect(highlights) { current = highlights }

    val baseUrl = url ?: "about:blank"
    val colors = MaterialTheme.colorScheme
    val html = remember(article, colors.surface, colors.onSurface) {
        ReaderMode.buildHtml(
            ReaderMode.scriptFree(article, baseUrl),
            ReaderMode.Colors(
                background = colors.surface.toCss(),
                text = colors.onSurface.toCss(),
                secondaryText = colors.onSurfaceVariant.toCss(),
                link = colors.primary.toCss()
            )
        )
    }

    var missingShown by remember { mutableStateOf(false) }
    LaunchedEffect(highlighter, current) {
        highlighter?.apply(current) { missing ->
            if (missing > 0 && !missingShown) {
                missingShown = true
                Toast.makeText(
                    context,
                    if (missing == 1) "Un'evidenziazione non si trova più nel testo"
                    else "$missing evidenziazioni non si trovano più nel testo",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
    LaunchedEffect(highlighter) {
        val target = scrollToHighlight ?: return@LaunchedEffect
        highlighter?.scrollTo(target)
    }

    fun save(list: List<ArticleHighlight>) {
        current = list
        onHighlightsChange(list)
    }

    fun openExternally(target: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, target.toUri()))
        } catch (_: Exception) {
            Toast.makeText(context, "Impossibile aprire il link", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler(onBack = onBackClick)

    Scaffold(
        topBar = {
            AppTopBar(
                title = {
                    Text(
                        text = article.title.ifBlank { "Copia offline" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.Default.Close, contentDescription = "Chiudi")
                    }
                },
                actions = {
                    IconButton(onClick = { textZoom = (textZoom - READER_ZOOM_STEP).coerceAtLeast(READER_ZOOM_MIN) }) {
                        Icon(Icons.Default.TextDecrease, contentDescription = "Testo più piccolo")
                    }
                    IconButton(onClick = { textZoom = (textZoom + READER_ZOOM_STEP).coerceAtMost(READER_ZOOM_MAX) }) {
                        Icon(Icons.Default.TextIncrease, contentDescription = "Testo più grande")
                    }
                    IconButton(onClick = {
                        if (current.isEmpty()) {
                            Toast.makeText(context, "Seleziona del testo per evidenziarlo", Toast.LENGTH_SHORT).show()
                        } else {
                            showList = true
                        }
                    }) {
                        BadgedBox(badge = { if (current.isNotEmpty()) Badge { Text("${current.size}") } }) {
                            Icon(Icons.Default.BorderColor, contentDescription = "Evidenziazioni")
                        }
                    }
                    if (!url.isNullOrBlank()) {
                        IconButton(onClick = { openExternally(url) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Apri la pagina originale")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        HighlightingReaderView(
            html = html,
            // The page's URL as base: images still load when online, links stay absolute
            baseUrl = baseUrl,
            textZoom = textZoom,
            backgroundColor = colors.surface,
            onLinkClick = ::openExternally,
            onSelect = { passage, withNote ->
                val highlight = ArticleHighlight(
                    text = passage.text,
                    start = passage.start,
                    prefix = passage.prefix,
                    suffix = passage.suffix
                )
                save(current + highlight)
                if (withNote) editing = highlight
            },
            onHighlightClick = { id -> editing = current.firstOrNull { it.id == id } },
            onReady = { highlighter = it },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        )
    }

    editing?.let { highlight ->
        ArticleHighlightDialog(
            highlight = highlight,
            onSave = { updated ->
                save(current.map { if (it.id == updated.id) updated else it })
                editing = null
            },
            onDelete = {
                save(current.filterNot { it.id == highlight.id })
                editing = null
            },
            onDismiss = { editing = null }
        )
    }

    if (showList) {
        ArticleHighlightsSheet(
            highlights = ArticleHighlight.sorted(current),
            onHighlightClick = { highlight ->
                showList = false
                highlighter?.scrollTo(highlight.id)
            },
            onDismiss = { showList = false }
        )
    }
}
