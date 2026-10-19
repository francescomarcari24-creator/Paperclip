package com.project.paperclip.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProviders
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Box
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import coil.decode.VideoFrameDecoder
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.project.paperclip.R
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.security.WidgetUnlock
import com.project.paperclip.ui.lock.WidgetUnlockActivity
import com.project.paperclip.ui.MainActivity
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.PdfPageDecoder
import com.project.paperclip.util.RichText
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Home screen list: the pinned items, then the newest of the others. Shows nothing of the
 * archive while the PIN lock is on.
 */
class PinnedWidget : GlanceAppWidget() {

    // A running Glance session doesn't run this again on update(): it only recomposes. So the
    // content follows a flow of the state, reloaded on every change, instead of values read once
    // (the widget stayed "bloccato" after unlocking while the session from the tap was alive)
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = loadState(context)
        val updates = merge(
            SecurityPreferences(context).isLockEnabledFlow.map { },
            UiPreferences(context).accentColorFlow.map { },
            WidgetUnlock.changes(context),
            PaperclipDatabase.getDatabase(context).invalidationTracker.createFlow("archive_items").map { }
        )
            // Each source reports its current value on start, and a sync writes in bursts
            .debounce(200)
            .mapLatest { loadState(context) }
        provideContent {
            val state by updates.collectAsState(initial)
            PaperclipGlanceTheme(state.colors) {
                PinnedContent(context, state.locked, canRelock = state.canRelock, sections = state.sections)
            }
        }
    }
}

private class WidgetState(
    val colors: ColorProviders?,
    val locked: Boolean,
    /** Unlocked from the home screen while the PIN lock is on: the lock button shows. */
    val canRelock: Boolean,
    val sections: WidgetSections
)

private suspend fun loadState(context: Context): WidgetState {
    val lockEnabled = SecurityPreferences(context).isLockEnabledFlow.first()
    val locked = lockEnabled && !WidgetUnlock.isUnlocked(context)
    return WidgetState(
        colors = PaperclipWidgets.colors(context),
        locked = locked,
        canRelock = lockEnabled && !locked,
        sections = if (locked) WidgetSections(emptyList(), emptyList()) else loadSections(context)
    )
}

class PinnedWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PinnedWidget()
}

/** The lock button of a widget unlocked from the home screen: locks the archive in the app too. */
class RelockWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetUnlock.lockAll(context)
    }
}

private class PinnedRow(
    val id: Long,
    val title: String,
    val type: ItemType,
    val subtitle: String?,
    val thumbnail: Bitmap?,
    /** Drawings and PDF pages are drawn on white, as in the feed. */
    val whiteBackdrop: Boolean
)

private class WidgetSections(val pinned: List<PinnedRow>, val recent: List<PinnedRow>)

// Bitmaps travel to the launcher inside the widget's views, whose total size is capped. Pinned
// items take at most MAX_PINNED, so the recent ones always get MAX_ROWS - MAX_PINNED or more
private const val MAX_ROWS = 25
private const val MAX_PINNED = 15
private const val THUMBNAIL_PX = 128

private suspend fun loadSections(context: Context): WidgetSections {
    val repository = ArchiveRepository(PaperclipDatabase.getDatabase(context))
    val pinned = repository.getPinnedItems().take(MAX_PINNED)
    val recent = repository.getRecentUnpinnedItems(MAX_ROWS - pinned.size)
    return coroutineScope {
        val pinnedRows = async { loadRows(context, pinned) }
        val recentRows = async { loadRows(context, recent) }
        WidgetSections(pinnedRows.await(), recentRows.await())
    }
}

private suspend fun loadRows(context: Context, items: List<ArchiveItem>): List<PinnedRow> {
    val converters = Converters()
    return coroutineScope {
        items.map { item ->
            async {
                PinnedRow(
                    id = item.id,
                    title = item.title.ifBlank { "Senza titolo" },
                    type = item.itemType,
                    subtitle = subtitleOf(item, converters),
                    // A missing file or a slow link preview leaves the row without a thumbnail
                    thumbnail = withTimeoutOrNull(5_000) { runCatching { loadThumbnail(context, item) }.getOrNull() },
                    whiteBackdrop = item.itemType == ItemType.DRAWING || item.itemType == ItemType.PDF
                )
            }
        }.awaitAll()
    }
}

private fun subtitleOf(item: ArchiveItem, converters: Converters): String? = when (item.itemType) {
    ItemType.CHECKLIST -> converters.toChecklistItems(item.checklistJson)
        .takeIf { it.isNotEmpty() }
        ?.let { list -> "${list.count { it.isChecked }}/${list.size}" }
    ItemType.LINK -> item.contentUrl?.let { runCatching { Uri.parse(it).host?.removePrefix("www.") }.getOrNull() }
    else -> item.description?.let(RichText::strip)?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
}

private suspend fun loadThumbnail(context: Context, item: ArchiveItem): Bitmap? {
    val builder = ImageRequest.Builder(context).size(THUMBNAIL_PX).allowHardware(false)
    fun mediaFile() = item.contentUrl?.let { FileStorageManager.resolveMediaFile(context, it) }
    val request = when (item.itemType) {
        ItemType.PHOTO, ItemType.DRAWING -> mediaFile()?.let { builder.data(it) }
        ItemType.VIDEO -> mediaFile()?.let { builder.data(it).decoderFactory(VideoFrameDecoder.Factory()) }
        ItemType.PDF -> mediaFile()?.let { builder.data(it).decoderFactory(PdfPageDecoder.Factory()) }
        ItemType.LINK -> item.previewImageUrl?.takeIf { it.isNotBlank() }?.let { builder.data(it) }
        else -> null
    } ?: return null
    val result = context.imageLoader.execute(request.build()) as? SuccessResult ?: return null
    return result.drawable.toBitmap()
}

internal fun widgetTypeIcon(type: ItemType): Int = when (type) {
    ItemType.NOTE -> R.drawable.ic_widget_note
    ItemType.CHECKLIST -> R.drawable.ic_widget_checklist
    ItemType.PHOTO -> R.drawable.ic_widget_photo
    ItemType.VIDEO -> R.drawable.ic_widget_video
    ItemType.AUDIO -> R.drawable.ic_widget_mic
    ItemType.LINK -> R.drawable.ic_widget_link
    ItemType.DRAWING -> R.drawable.ic_widget_brush
    ItemType.PDF -> R.drawable.ic_widget_pdf
}

@Composable
private fun PinnedContent(context: Context, locked: Boolean, canRelock: Boolean, sections: WidgetSections) {
    val colors = GlanceTheme.colors
    Column(modifier = GlanceModifier.fillMaxSize().widgetContainer().padding(12.dp)) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = GlanceModifier.defaultWeight()
                    .clickable(actionStartActivity(PaperclipWidgets.openAppIntent(context))),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_notification),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(colors.primary),
                    modifier = GlanceModifier.size(18.dp)
                )
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = "Paperclip",
                    style = TextStyle(color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
            }
            if (canRelock) {
                // Unlocked from the home screen: lock again right away instead of waiting
                Box(
                    modifier = GlanceModifier
                        .size(32.dp)
                        .cornerRadius(16.dp)
                        .clickable(actionRunCallback<RelockWidgetAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_lock),
                        contentDescription = "Blocca Paperclip",
                        colorFilter = ColorFilter.tint(colors.onSurfaceVariant),
                        modifier = GlanceModifier.size(18.dp)
                    )
                }
                Spacer(GlanceModifier.width(4.dp))
            }
            Box(
                modifier = GlanceModifier
                    .size(32.dp)
                    .cornerRadius(16.dp)
                    .background(colors.primaryContainer)
                    .clickable(actionStartActivity(PaperclipWidgets.addItemIntent(context, MainActivity.WIDGET_ADD_ANY))),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_add),
                    contentDescription = "Aggiungi",
                    colorFilter = ColorFilter.tint(colors.onPrimaryContainer),
                    modifier = GlanceModifier.size(20.dp)
                )
            }
        }

        when {
            locked -> CenteredMessage(
                icon = R.drawable.ic_widget_lock,
                title = "Paperclip è bloccato",
                body = "Tocca per sbloccare con PIN o impronta",
                // Unlocks over the home screen, without opening the app
                onClick = actionStartActivity(
                    Intent(context, WidgetUnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            )
            sections.pinned.isEmpty() && sections.recent.isEmpty() -> CenteredMessage(
                icon = R.drawable.ic_notification,
                title = "Archivio vuoto",
                body = "Tocca + per aggiungere il primo elemento",
                onClick = actionStartActivity(PaperclipWidgets.openAppIntent(context))
            )
            else -> LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                // An empty section is left out, header included
                if (sections.pinned.isNotEmpty()) {
                    item(itemId = HEADER_PINNED_ID) { SectionHeader(R.drawable.ic_widget_pin, "Fissati") }
                    items(sections.pinned, itemId = { it.id }) { row -> PinnedRowView(context, row) }
                }
                if (sections.recent.isNotEmpty()) {
                    item(itemId = HEADER_RECENT_ID) { SectionHeader(null, "Recenti") }
                    items(sections.recent, itemId = { it.id }) { row -> PinnedRowView(context, row) }
                }
            }
        }
    }
}

@Composable
private fun PinnedRowView(context: Context, row: PinnedRow) {
    val colors = GlanceTheme.colors
    Column {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(12.dp)
                .background(colors.surfaceVariant)
                .clickable(actionStartActivity(PaperclipWidgets.openItemIntent(context, row.id)))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                provider = ImageProvider(widgetTypeIcon(row.type)),
                contentDescription = null,
                colorFilter = ColorFilter.tint(colors.primary),
                modifier = GlanceModifier.size(20.dp)
            )
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = row.title,
                    style = TextStyle(color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1
                )
                if (row.subtitle != null) {
                    Text(
                        text = row.subtitle,
                        style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp),
                        maxLines = 1
                    )
                }
            }
            if (row.thumbnail != null) {
                Spacer(GlanceModifier.width(8.dp))
                Image(
                    provider = ImageProvider(row.thumbnail),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = GlanceModifier
                        .size(40.dp)
                        .cornerRadius(8.dp)
                        .then(if (row.whiteBackdrop) GlanceModifier.background(Color.White) else GlanceModifier)
                )
            }
        }
        Spacer(GlanceModifier.height(6.dp))
    }
}

// Item ids are positive: negative ids can't collide with them
private const val HEADER_PINNED_ID = -1L
private const val HEADER_RECENT_ID = -2L

@Composable
private fun SectionHeader(icon: Int?, title: String) {
    val colors = GlanceTheme.colors
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, top = 2.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Image(
                provider = ImageProvider(icon),
                contentDescription = null,
                colorFilter = ColorFilter.tint(colors.primary),
                modifier = GlanceModifier.size(14.dp)
            )
            Spacer(GlanceModifier.width(4.dp))
        }
        Text(
            text = title,
            style = TextStyle(color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        )
    }
}

/** Locked or empty widget: a message in the middle, the whole area tappable. */
@Composable
private fun CenteredMessage(icon: Int, title: String, body: String, onClick: Action) {
    val colors = GlanceTheme.colors
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.onSurfaceVariant),
            modifier = GlanceModifier.size(28.dp)
        )
        Spacer(GlanceModifier.height(8.dp))
        Text(
            text = title,
            style = TextStyle(color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        )
        Text(
            text = body,
            style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp, textAlign = TextAlign.Center)
        )
    }
}
