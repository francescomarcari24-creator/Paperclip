package com.project.paperclip.ui.reader

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.net.toUri
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.ui.video.READER_ZOOM_MAX
import com.project.paperclip.ui.video.READER_ZOOM_MIN
import com.project.paperclip.ui.video.READER_ZOOM_STEP
import com.project.paperclip.ui.video.ReaderView
import com.project.paperclip.ui.video.toCss
import com.project.paperclip.util.ReaderMode

/** The saved copy of a link's article, readable without a connection. */
@Composable
fun OfflineReaderScreen(
    article: ReaderMode.Article,
    url: String?,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    var textZoom by remember { mutableIntStateOf(100) }
    val colors = MaterialTheme.colorScheme
    val html = ReaderMode.buildHtml(
        article,
        ReaderMode.Colors(
            background = colors.surface.toCss(),
            text = colors.onSurface.toCss(),
            secondaryText = colors.onSurfaceVariant.toCss(),
            link = colors.primary.toCss()
        )
    )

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
                    if (!url.isNullOrBlank()) {
                        IconButton(onClick = { openExternally(url) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Apri la pagina originale")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        ReaderView(
            html = html,
            // The page's URL as base: images still load when online, links stay absolute
            baseUrl = url ?: "about:blank",
            textZoom = textZoom,
            backgroundColor = colors.surface,
            onLinkClick = ::openExternally,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        )
    }
}
