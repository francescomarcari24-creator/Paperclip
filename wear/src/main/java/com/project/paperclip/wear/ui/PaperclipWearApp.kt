package com.project.paperclip.wear.ui

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.filled.Check
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.dynamicColorScheme
import com.project.paperclip.wear.WearAccent
import com.project.paperclip.wear.WearSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.project.paperclip.wear.DeviceSync
import com.project.paperclip.wear.FeedFilter
import com.project.paperclip.wear.FeedResult
import com.project.paperclip.wear.PhoneClient
import com.project.paperclip.wear.WearItem
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PAGE_FEED = 0
private const val PAGE_ADD = 1
private const val PAGE_SETTINGS = 2
private const val PAGE_COUNT = 3

private const val ROUTE_HOME = "home"
private const val ROUTE_ITEM = "item/{id}"
private const val ROUTE_REMINDER = "reminder/{id}"
private const val ROUTE_RECORD = "record"
private const val ROUTE_SEARCH = "search/{query}"
private const val ROUTE_FILTER = "filter"
private const val SEARCH_LABEL = "Cosa cerchi?"
private const val DICTATION_LABEL = "Detta la nota"
private const val AUDIO_ITEM_DELAY_MS = 1_500L
/** Longer than the phone's sync takes: discovery (12 s) plus the exchanges. */
private const val DEVICE_SYNC_TIMEOUT_MS = 90_000L
private const val NOTE_LABEL = "Testo della nota"
private const val CHECKLIST_LABEL = "Prima voce della lista"

/**
 * Three pages swiped sideways (feed, adding an item, settings); a feed item opens its detail
 * screen, closed with the usual Wear OS swipe to the right.
 */
@Composable
fun PaperclipWearApp(
    phoneClient: PhoneClient,
    settings: WearSettings,
    /** From the tile: "NOTE" and "CHECKLIST" open the text field, "AUDIO" the recorder. */
    pendingAdd: String? = null,
    onPendingAddHandled: () -> Unit = {},
    /** From a complication: the item whose detail opens. */
    pendingOpenItem: Long? = null,
    onPendingOpenItemHandled: () -> Unit = {}
) {
    var feed by remember { mutableStateOf<FeedResult?>(null) }
    var filter by remember { mutableStateOf<FeedFilter>(FeedFilter.All) }
    // Today's "Riscopri" picks, shown on top of the unfiltered feed
    var resurfaced by remember { mutableStateOf<List<WearItem>>(emptyList()) }
    var lastSyncAt by remember { mutableStateOf<Long?>(null) }
    var isSyncing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun refresh() {
        scope.launch {
            isSyncing = true
            feed = phoneClient.loadFeed(filter).also { if (it is FeedResult.Items) lastSyncAt = System.currentTimeMillis() }
            resurfaced = if (filter == FeedFilter.All) phoneClient.loadResurfaced().orEmpty() else emptyList()
            isSyncing = false
        }
    }
    fun setFilter(newFilter: FeedFilter) {
        if (newFilter == filter) return
        filter = newFilter
        feed = null
        refresh()
    }
    // The phone syncing with its paired devices, asked from the settings page
    var isSyncingDevices by remember { mutableStateOf(false) }
    var devicesMessage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    // Until the phone's outcome arrives; cancelled by it
    val deviceSyncWait = remember { arrayOfNulls<Job>(1) }
    fun syncDevices() {
        deviceSyncWait[0]?.cancel()
        deviceSyncWait[0] = scope.launch {
            isSyncingDevices = true
            when (val start = phoneClient.syncDevices()) {
                // The outcome comes later from the phone (collected below), or not at all
                DeviceSync.Started -> {
                    delay(DEVICE_SYNC_TIMEOUT_MS)
                    isSyncingDevices = false
                    devicesMessage = "Nessuna risposta dal telefono"
                }
                is DeviceSync.Done -> {
                    isSyncingDevices = false
                    devicesMessage = start.message
                    Toast.makeText(context, start.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    // Shown as a toast by WearChangeListenerService; here it ends the progress
    LaunchedEffect(Unit) {
        DeviceSync.results.collect { message ->
            deviceSyncWait[0]?.cancel()
            isSyncingDevices = false
            devicesMessage = message
            // What the other devices brought shows up in the feed
            refresh()
        }
    }
    // Every time the app comes to the foreground (launch, return from the watch face or another
    // app) the feed is fetched again, so it matches the phone
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }

    val darkTheme by settings.darkTheme.collectAsState()
    val accent by settings.accent.collectAsState()
    PaperclipWearTheme(darkTheme = darkTheme, accent = accent) {
        AppScaffold {
            val navController = rememberSwipeDismissableNavController()
            // A tile button: back to the pages first, whatever screen was left open
            LaunchedEffect(pendingAdd) {
                if (pendingAdd == null) return@LaunchedEffect
                navController.popBackStack(ROUTE_HOME, inclusive = false)
                if (pendingAdd == "AUDIO") {
                    navController.navigate(ROUTE_RECORD)
                    onPendingAddHandled()
                }
                // Notes and checklists are opened by the Aggiungi page, which owns the text field
            }
            // A complication: its item's detail, over the feed so back leads to it
            LaunchedEffect(pendingOpenItem) {
                val id = pendingOpenItem ?: return@LaunchedEffect
                navController.popBackStack(ROUTE_HOME, inclusive = false)
                navController.navigate("item/$id")
                onPendingOpenItemHandled()
            }
            SwipeDismissableNavHost(navController = navController, startDestination = ROUTE_HOME) {
                composable(ROUTE_HOME) {
                    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
                    val addFromTile = pendingAdd?.takeIf { it == "NOTE" || it == "CHECKLIST" }
                    // Search by voice; a watch without a recognizer gets the keyboard field instead
                    val typeSearch = rememberTextInput { navController.navigate("search/" + Uri.encode(it)) }
                    val voiceSearch = rememberVoiceInput(
                        onText = { navController.navigate("search/" + Uri.encode(it)) },
                        onUnavailable = typeSearch
                    )
                    LaunchedEffect(addFromTile) {
                        if (addFromTile != null) pagerState.scrollToPage(PAGE_ADD)
                    }
                    HorizontalPagerScaffold(pagerState = pagerState) {
                        HorizontalPager(state = pagerState) { page ->
                            AnimatedPage(pageIndex = page, pagerState = pagerState) {
                                when (page) {
                                    PAGE_FEED -> FeedPage(
                                        feed = feed,
                                        filter = filter,
                                        resurfaced = resurfaced,
                                        onRetry = { feed = null; refresh() },
                                        onOpen = { id -> navController.navigate("item/$id") },
                                        onSearch = { voiceSearch(SEARCH_LABEL) },
                                        onOpenFilter = { navController.navigate(ROUTE_FILTER) },
                                        onDismissResurfaced = {
                                            val ids = resurfaced.map { it.id }
                                            resurfaced = emptyList()
                                            scope.launch { ids.forEach { phoneClient.update(it, "resurfaceDismiss") } }
                                        }
                                    )
                                    PAGE_ADD -> AddPage(
                                        phoneClient,
                                        onAdded = ::refresh,
                                        onRecord = { navController.navigate(ROUTE_RECORD) },
                                        autoAdd = addFromTile,
                                        onAutoAddHandled = onPendingAddHandled
                                    )
                                    PAGE_SETTINGS -> SettingsPage(
                                        feed = feed,
                                        lastSyncAt = lastSyncAt,
                                        isSyncing = isSyncing,
                                        onSync = ::refresh,
                                        isSyncingDevices = isSyncingDevices,
                                        devicesMessage = devicesMessage,
                                        onSyncDevices = ::syncDevices,
                                        darkTheme = darkTheme,
                                        onDarkThemeChange = settings::setDarkTheme,
                                        accent = accent,
                                        onAccentChange = settings::setAccent
                                    )
                                }
                            }
                        }
                    }
                }
                composable(ROUTE_ITEM, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    val id = entry.arguments?.getLong("id") ?: return@composable
                    val tileChecklistId by settings.tileChecklistId.collectAsState()
                    ItemDetailScreen(
                        itemId = id,
                        phoneClient = phoneClient,
                        onOpenReminder = { navController.navigate("reminder/$id") },
                        onChanged = ::refresh,
                        onClosed = { navController.popBackStack() },
                        inTile = tileChecklistId == id,
                        onSetInTile = { shown -> settings.setTileChecklist(if (shown) id else null) }
                    )
                }
                composable(ROUTE_FILTER) {
                    FilterScreen(
                        feed = feed,
                        selected = filter,
                        onSelect = {
                            setFilter(it)
                            navController.popBackStack()
                        }
                    )
                }
                composable(ROUTE_SEARCH, arguments = listOf(navArgument("query") { type = NavType.StringType })) { entry ->
                    val query = entry.arguments?.getString("query") ?: return@composable
                    SearchResultsScreen(
                        query = query,
                        phoneClient = phoneClient,
                        onOpen = { id -> navController.navigate("item/$id") }
                    )
                }
                composable(ROUTE_RECORD) {
                    RecordAudioScreen(
                        phoneClient = phoneClient,
                        onDone = {
                            navController.popBackStack()
                            // The phone creates the item once the whole file has arrived, just
                            // after the transfer ends: a refresh right away would miss it
                            scope.launch {
                                delay(AUDIO_ITEM_DELAY_MS)
                                refresh()
                            }
                        }
                    )
                }
                composable(ROUTE_REMINDER, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    val id = entry.arguments?.getLong("id") ?: return@composable
                    ReminderScreen(
                        itemId = id,
                        phoneClient = phoneClient,
                        onDone = {
                            refresh()
                            navController.popBackStack()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedPage(
    feed: FeedResult?,
    filter: FeedFilter,
    resurfaced: List<WearItem>,
    onRetry: () -> Unit,
    onOpen: (Long) -> Unit,
    onSearch: () -> Unit,
    onOpenFilter: () -> Unit,
    onDismissResurfaced: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        when (feed) {
            null -> CenteredMessage { CircularProgressIndicator() }
            FeedResult.NoPhone -> MessageWithRetry("Nessun telefono con Paperclip collegato", onRetry)
            FeedResult.Locked -> MessageWithRetry("Archivio protetto da PIN: indossa l'orologio sbloccato, vicino al telefono", onRetry)
            is FeedResult.Error -> MessageWithRetry("Impossibile leggere l'archivio", onRetry)
            is FeedResult.Items -> TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
                modifier = Modifier.fillMaxSize()
            ) {
                item { ListHeader { Text("Paperclip") } }
                item {
                    FilledTonalButton(
                        onClick = onSearch,
                        icon = { Icon(Icons.Default.Search, contentDescription = null) },
                        label = { Text("Cerca") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    // Filled while a filter is on, so a shorter feed doesn't look like missing items
                    val icon: @Composable BoxScope.() -> Unit = { Icon(FilterIcon, contentDescription = null) }
                    val label: @Composable RowScope.() -> Unit = { Text(filter.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    val secondary: @Composable RowScope.() -> Unit = { Text("Filtro") }
                    if (filter == FeedFilter.All) {
                        FilledTonalButton(onClick = onOpenFilter, icon = icon, label = label, secondaryLabel = secondary, modifier = Modifier.fillMaxWidth())
                    } else {
                        Button(onClick = onOpenFilter, icon = icon, label = label, secondaryLabel = secondary, modifier = Modifier.fillMaxWidth())
                    }
                }
                if (resurfaced.isNotEmpty()) {
                    item { ListHeader { Text("Riscopri") } }
                    items(resurfaced, key = { "resurface-${it.id}" }) { item -> FeedCard(item, onOpen) }
                    item {
                        FilledTonalButton(
                            onClick = onDismissResurfaced,
                            icon = { Icon(Icons.Default.Check, contentDescription = null) },
                            label = { Text("Visti") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item { ListHeader { Text("Feed") } }
                }
                if (feed.items.isEmpty()) {
                    item { Text("Nessun elemento", textAlign = TextAlign.Center) }
                }
                items(feed.items, key = { it.id }) { item -> FeedCard(item, onOpen) }
            }
        }
    }
}

@Composable
private fun FeedCard(item: WearItem, onOpen: (Long) -> Unit) {
    TitleCard(
        onClick = { onOpen(item.id) },
        title = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        subtitle = {
            Text(
                listOfNotNull(typeLabel(item.type), "Da leggere".takeIf { item.unread }, "Fissato".takeIf { item.pinned })
                    .joinToString(" · ")
            )
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        item.snippet?.let { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * The phone feed's filters: pinned, to read, a folder (with its subfolders) or a tag. The
 * folders and tags are those the last feed listed.
 */
@Composable
private fun FilterScreen(feed: FeedResult?, selected: FeedFilter, onSelect: (FeedFilter) -> Unit) {
    val folders = (feed as? FeedResult.Items)?.folders.orEmpty()
    val tags = (feed as? FeedResult.Items)?.tags.orEmpty()
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text("Filtra il feed") } }
            listOf(FeedFilter.All, FeedFilter.Pinned, FeedFilter.Unread).forEach { option ->
                item { FilterOption(option.label, option == selected, depth = 0) { onSelect(option) } }
            }
            if (folders.isNotEmpty()) {
                item { ListHeader { Text("Cartelle") } }
                items(folders, key = { "folder-${it.id}" }) { folder ->
                    val option = FeedFilter.InFolder(folder.id, folder.name)
                    FilterOption(folder.name, option == selected, folder.depth) { onSelect(option) }
                }
            }
            if (tags.isNotEmpty()) {
                item { ListHeader { Text("Etichette") } }
                items(tags, key = { "tag-${it.id}" }) { tag ->
                    val option = FeedFilter.WithTag(tag.id, tag.name)
                    FilterOption(tag.name, option == selected, depth = 0) { onSelect(option) }
                }
            }
        }
    }
}

@Composable
private fun FilterOption(label: String, selected: Boolean, depth: Int, onClick: () -> Unit) {
    // Subfolders indented under their parent, as in the phone's pickers
    val modifier = Modifier.fillMaxWidth().padding(start = (depth * 12).coerceAtMost(36).dp)
    val text: @Composable RowScope.() -> Unit = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    if (selected) {
        Button(onClick = onClick, label = text, icon = { Icon(Icons.Default.Check, contentDescription = null) }, modifier = modifier)
    } else {
        FilledTonalButton(onClick = onClick, label = text, modifier = modifier)
    }
}

@Composable
private fun AddPage(
    phoneClient: PhoneClient,
    onAdded: () -> Unit,
    onRecord: () -> Unit,
    /** "NOTE" or "CHECKLIST" from the tile: opens that text field right away. */
    autoAdd: String? = null,
    onAutoAddHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSaving by remember { mutableStateOf(false) }

    fun save(type: String, text: String) {
        isSaving = true
        scope.launch {
            // The first line is the title, as the phone app does for scanned text
            val title = if (type == "CHECKLIST") "Checklist" else text.lineSequence().first().take(60)
            val ok = phoneClient.addItem(type, title, text)
            isSaving = false
            Toast.makeText(context, if (ok) "Salvato sul telefono" else "Telefono non raggiungibile", Toast.LENGTH_SHORT).show()
            if (ok) onAdded()
        }
    }
    val newNote = rememberTextInput { save("NOTE", it) }
    val newChecklist = rememberTextInput { save("CHECKLIST", it) }
    // Dictation straight into a note's text; a watch without a recognizer gets the keyboard field
    val dictateNote = rememberVoiceInput(onText = { save("NOTE", it) }, onUnavailable = newNote)
    LaunchedEffect(autoAdd) {
        when (autoAdd) {
            "NOTE" -> newNote(NOTE_LABEL)
            "CHECKLIST" -> newChecklist(CHECKLIST_LABEL)
            else -> return@LaunchedEffect
        }
        onAutoAddHandled()
    }

    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        if (isSaving) {
            CenteredMessage { CircularProgressIndicator() }
        } else {
            TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
                item { ListHeader { Text("Aggiungi") } }
                item {
                    Button(
                        onClick = { newNote(NOTE_LABEL) },
                        icon = { Icon(Icons.Default.Create, contentDescription = null) },
                        label = { Text("Nota") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = { newChecklist(CHECKLIST_LABEL) },
                        icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                        label = { Text("Checklist") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = { dictateNote(DICTATION_LABEL) },
                        icon = { Icon(MicIcon, contentDescription = null) },
                        label = { Text("Detta nota") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = onRecord,
                        icon = { Icon(MicIcon, contentDescription = null) },
                        label = { Text("Registra audio") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    // Photos need a camera; video, PDF, links and drawings stay on the phone
                    Text(
                        "Foto e altri tipi si aggiungono dal telefono",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        // Last item, near the narrow bottom of a round screen
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(
    feed: FeedResult?,
    lastSyncAt: Long?,
    isSyncing: Boolean,
    onSync: () -> Unit,
    isSyncingDevices: Boolean,
    devicesMessage: String?,
    onSyncDevices: () -> Unit,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    accent: WearAccent,
    onAccentChange: (WearAccent) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text("Impostazioni") } }
            item {
                Text(
                    text = when (feed) {
                        null -> "Collegamento in corso..."
                        is FeedResult.Items -> "Collegato a ${feed.phoneName}\n${feed.items.size} elementi"
                        FeedResult.Locked -> "Collegato · archivio protetto da PIN"
                        FeedResult.NoPhone -> "Nessun telefono collegato"
                        is FeedResult.Error -> "Errore: ${feed.message}"
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                // Manual sync: fetches the phone's items again, e.g. after changes made there
                Button(
                    onClick = onSync,
                    enabled = !isSyncing,
                    icon = {
                        if (isSyncing) CircularProgressIndicator(Modifier.size(24.dp))
                        else Icon(Icons.Default.Refresh, contentDescription = null)
                    },
                    label = { Text(if (isSyncing) "Sincronizzazione..." else "Sincronizza dal telefono") },
                    secondaryLabel = lastSyncAt?.let { time -> { Text("Ultima: " + TIME_FORMAT.format(Date(time))) } },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                // The phone syncs with its paired devices (tablet, other phones), as its sync button
                FilledTonalButton(
                    onClick = onSyncDevices,
                    enabled = !isSyncingDevices,
                    icon = {
                        if (isSyncingDevices) CircularProgressIndicator(Modifier.size(24.dp))
                        else Icon(SyncDevicesIcon, contentDescription = null)
                    },
                    label = { Text(if (isSyncingDevices) "Sincronizzazione..." else "Sincronizza i dispositivi") },
                    secondaryLabel = { Text(devicesMessage ?: "Il telefono con gli altri tuoi dispositivi", maxLines = 3) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item { ListHeader { Text("Tema") } }
            item {
                SwitchButton(
                    checked = darkTheme,
                    onCheckedChange = onDarkThemeChange,
                    label = { Text("Tema scuro") },
                    secondaryLabel = { Text(if (darkTheme) "Consuma meno batteria" else "Tema chiaro attivo") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item { ListHeader { Text("Colore") } }
            // Rows of four circles: the first is "Automatico" (the watch's system colors)
            WearAccent.entries.chunked(ACCENT_COLUMNS).forEach { row ->
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        row.forEach { option ->
                            AccentSwatch(
                                accent = option,
                                selected = option == accent,
                                onClick = { onAccentChange(option) }
                            )
                        }
                    }
                }
            }
            item {
                Text(
                    "Colore: ${accent.label}",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Text(
                    "Video, PDF e disegni restano sul telefono. Il PIN si imposta nell'app del telefono",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    // Narrower than the screen: it sits where the round display is already tapering
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                )
            }
            // Extra scroll room, so the last note can be brought up to the wide middle of the
            // screen instead of stopping against the curved bottom edge and the page dots
            item { Spacer(Modifier.height(48.dp)) }
        }
    }
}

@Composable
private fun AccentSwatch(accent: WearAccent, selected: Boolean, onClick: () -> Unit) {
    // "Automatico" previews the watch's system color, not the color currently chosen
    val context = LocalContext.current
    val color = accent.seed?.let(::Color)
        ?: remember { dynamicColorScheme(context)?.primary } ?: Color(0xFFA8C7FA)
    val mark = if (color.luminance() > 0.5f) Color.Black else Color.White
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(color)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
            .clickable(onClick = onClick)
            .semantics { contentDescription = accent.label },
        contentAlignment = Alignment.Center
    ) {
        when {
            selected -> Icon(Icons.Default.Check, contentDescription = null, tint = mark, modifier = Modifier.size(18.dp))
            accent == WearAccent.SYSTEM -> Text("A", color = mark, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private const val ACCENT_COLUMNS = 4
private val TIME_FORMAT = SimpleDateFormat("HH:mm", Locale.ITALIAN)

@Composable
private fun MessageWithRetry(message: String, onRetry: () -> Unit) {
    CenteredMessage {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(message, textAlign = TextAlign.Center)
            FilledTonalButton(onClick = onRetry, label = { Text("Riprova") }, icon = { Icon(Icons.Default.Refresh, null) })
        }
    }
}

@Composable
fun CenteredMessage(content: @Composable () -> Unit) {
    // Side padding keeps text off the curved edge of round screens
    Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) { content() }
}

fun typeLabel(type: String) = when (type) {
    "LINK" -> "Link"
    "PHOTO" -> "Immagine"
    "AUDIO" -> "Audio"
    "NOTE" -> "Nota"
    "CHECKLIST" -> "Checklist"
    else -> type
}

/** Material "filter_list" icon (not in the core icon set). */
val FilterIcon: ImageVector by lazy {
    ImageVector.Builder("FilterList", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(10f, 18f); horizontalLineToRelative(4f); verticalLineToRelative(-2f); horizontalLineToRelative(-4f); close()
            moveTo(3f, 6f); verticalLineToRelative(2f); horizontalLineToRelative(18f); verticalLineTo(6f); close()
            moveTo(6f, 13f); horizontalLineToRelative(12f); verticalLineToRelative(-2f); horizontalLineTo(6f); close()
        }
    }.build()
}

/** Material "devices" icon (not in the core icon set): the phone with the user's other devices. */
val SyncDevicesIcon: ImageVector by lazy {
    ImageVector.Builder("Devices", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(4f, 6f); horizontalLineToRelative(18f); verticalLineTo(4f); horizontalLineTo(4f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f); verticalLineToRelative(11f); horizontalLineTo(0f)
            verticalLineToRelative(3f); horizontalLineToRelative(14f); verticalLineToRelative(-3f); horizontalLineTo(4f); close()
            moveTo(23f, 8f); horizontalLineToRelative(-6f); curveToRelative(-0.55f, 0f, -1f, 0.45f, -1f, 1f)
            verticalLineToRelative(10f); curveToRelative(0f, 0.55f, 0.45f, 1f, 1f, 1f); horizontalLineToRelative(6f)
            curveToRelative(0.55f, 0f, 1f, -0.45f, 1f, -1f); verticalLineTo(9f); curveToRelative(0f, -0.55f, -0.45f, -1f, -1f, -1f); close()
            moveTo(22f, 17f); horizontalLineToRelative(-4f); verticalLineToRelative(-7f); horizontalLineToRelative(4f); close()
        }
    }.build()
}

/** Material "archive" icon (not in the core icon set). */
val ArchiveIcon: ImageVector by lazy {
    ImageVector.Builder("Archive", 24.dp, 24.dp, 24f, 24f).apply {
        // No default fill on hand-built paths: without it the icon is invisible
        path(fill = SolidColor(Color.Black)) {
            moveTo(20.54f, 5.23f); lineToRelative(-1.39f, -1.68f)
            curveTo(18.88f, 3.21f, 18.47f, 3f, 18f, 3f); horizontalLineTo(6f)
            curveToRelative(-0.47f, 0f, -0.88f, 0.21f, -1.16f, 0.55f); lineTo(3.46f, 5.23f)
            curveTo(3.17f, 5.57f, 3f, 6.02f, 3f, 6.5f); verticalLineTo(19f)
            curveToRelative(0f, 1.1f, 0.89f, 2f, 2f, 2f); horizontalLineToRelative(14f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f); verticalLineTo(6.5f)
            curveToRelative(0f, -0.48f, -0.17f, -0.93f, -0.46f, -1.27f); close()
            moveTo(12f, 17.5f); lineTo(6.5f, 12f); horizontalLineTo(10f); verticalLineToRelative(-2f)
            horizontalLineToRelative(4f); verticalLineToRelative(2f); horizontalLineToRelative(3.5f); lineTo(12f, 17.5f); close()
            moveTo(5.12f, 5f); lineToRelative(0.81f, -1f); horizontalLineToRelative(12f); lineToRelative(0.94f, 1f); horizontalLineTo(5.12f); close()
        }
    }.build()
}
