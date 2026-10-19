package com.project.paperclip.ui.feeds

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.project.paperclip.feeds.FeedSubscription
import com.project.paperclip.feeds.RssFeeds
import com.project.paperclip.ui.components.AppTopBar
import com.project.paperclip.ui.components.readableWidth
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "Feed RSS": on/off, how often, the followed feeds, a new one by address. */
@Composable
fun RssFeedsScreen(onBackClick: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val enabled by remember { RssFeeds.enabledFlow(context) }.collectAsState(initial = false)
    val interval by remember { RssFeeds.intervalFlow(context) }.collectAsState(initial = 6)
    val feeds by remember { RssFeeds.feedsFlow(context) }.collectAsState(initial = emptyList())
    val lastRun by remember { RssFeeds.lastRunFlow(context) }.collectAsState(initial = null)
    val refreshing by remember { RssFeeds.isRunningFlow(context) }.collectAsState(initial = false)
    var address by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }

    fun add() {
        if (address.isBlank() || adding) return
        adding = true
        scope.launch {
            val message = when (val result = RssFeeds.subscribe(context, address)) {
                is RssFeeds.AddResult.Added -> {
                    address = ""
                    "Aggiunto \"${result.title}\"" + when (result.imported) {
                        0 -> ""
                        1 -> ": 1 articolo tra i Da leggere"
                        else -> ": ${result.imported} articoli tra i Da leggere"
                    }
                }
                RssFeeds.AddResult.AlreadyFollowed -> "Questo feed è già nell'elenco"
                RssFeeds.AddResult.NotAFeed -> "A questo indirizzo non c'è un feed RSS o Atom"
                RssFeeds.AddResult.Unreachable -> "Indirizzo non raggiungibile"
            }
            adding = false
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Feed RSS") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    if (feeds.isNotEmpty()) {
                        if (refreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp).padding(end = 4.dp))
                        } else {
                            TextButton(onClick = { RssFeeds.refreshNow(context) }) { Text("Aggiorna ora") }
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .readableWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.toggleable(enabled, role = Role.Switch) { scope.launch { RssFeeds.setEnabled(context, it) } },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Controlla i feed in automatico", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "I nuovi articoli arrivano nell'archivio come link Da leggere" +
                                        (lastRun?.let { " · ultimo controllo ${DATE_FORMAT.format(Date(it))}" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(checked = enabled, onCheckedChange = null)
                        }
                        if (enabled) {
                            Text("Ogni", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                RssFeeds.INTERVAL_OPTIONS.forEachIndexed { index, hours ->
                                    SegmentedButton(
                                        selected = interval == hours,
                                        onClick = { scope.launch { RssFeeds.setInterval(context, hours) } },
                                        shape = SegmentedButtonDefaults.itemShape(index, RssFeeds.INTERVAL_OPTIONS.size)
                                    ) { Text(if (hours == 24) "giorno" else "$hours ore") }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        placeholder = { Text("Indirizzo del sito o del feed") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add() }),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = ::add, enabled = address.isNotBlank() && !adding) {
                        if (adding) CircularProgressIndicator(modifier = Modifier.size(18.dp)) else Text("Aggiungi")
                    }
                }
            }
            if (feeds.isEmpty()) {
                item {
                    Text(
                        "Nessun feed. Scrivi l'indirizzo di un sito o di una newsletter: se pubblica un feed RSS o Atom, viene trovato da solo.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(feeds, key = { it.id }) { feed ->
                FeedRow(feed, onDelete = { scope.launch { RssFeeds.unsubscribe(context, feed.id) } })
            }
        }
    }
}

@Composable
private fun FeedRow(feed: FeedSubscription, onDelete: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.RssFeed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(feed.title ?: feed.url, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    feed.lastError ?: feed.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (feed.lastError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Smetti di seguire", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private val DATE_FORMAT = SimpleDateFormat("d MMM HH:mm", Locale.ITALIAN)
