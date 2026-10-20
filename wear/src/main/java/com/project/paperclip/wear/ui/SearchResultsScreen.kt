package com.project.paperclip.wear.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import com.project.paperclip.wear.FeedResult
import com.project.paperclip.wear.PhoneClient

/** What the phone's search finds for a dictated or typed [query]; a result opens its detail. */
@Composable
fun SearchResultsScreen(query: String, phoneClient: PhoneClient, onOpen: (Long) -> Unit) {
    var result by remember(query) { mutableStateOf<FeedResult?>(null) }
    LaunchedEffect(query) { result = phoneClient.search(query) }

    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        when (val current = result) {
            null -> CenteredMessage { CircularProgressIndicator() }
            FeedResult.NoPhone -> CenteredMessage { Text("Nessun telefono con Paperclip collegato", textAlign = TextAlign.Center) }
            FeedResult.Locked -> CenteredMessage { Text("Archivio protetto da PIN: indossa l'orologio sbloccato, vicino al telefono", textAlign = TextAlign.Center) }
            is FeedResult.Error -> CenteredMessage { Text("Ricerca non riuscita", textAlign = TextAlign.Center) }
            is FeedResult.Items -> TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
                modifier = Modifier.fillMaxSize()
            ) {
                item { ListHeader { Text("\u201C$query\u201D", maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) } }
                if (current.items.isEmpty()) {
                    item { Text("Nessun risultato", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
                }
                items(current.items, key = { it.id }) { item ->
                    TitleCard(
                        onClick = { onOpen(item.id) },
                        title = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        subtitle = { Text(typeLabel(item.type) + if (item.pinned) " \u00B7 Fissato" else "") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item.snippet?.let { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}
