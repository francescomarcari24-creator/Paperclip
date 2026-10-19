package com.project.paperclip.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProviders
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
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
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import com.project.paperclip.R
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.security.WidgetUnlock
import com.project.paperclip.ui.lock.WidgetUnlockActivity
import com.project.paperclip.util.RichText
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

/**
 * "Paperclip · Elenco": one checklist, whose entries are ticked right on the home screen, or
 * the items of one folder (subfolders included). Chosen when the widget is placed
 * ([FocusWidgetConfigActivity]) and stored by widget id ([FocusWidgetTargets]).
 */
class FocusWidget : GlanceAppWidget() {

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val initial = loadFocusState(context, widgetId)
        val updates = merge(
            SecurityPreferences(context).isLockEnabledFlow.map { },
            UiPreferences(context).accentColorFlow.map { },
            WidgetUnlock.changes(context),
            FocusWidgetTargets.changes(context),
            PaperclipDatabase.getDatabase(context).invalidationTracker.createFlow("archive_items", "folders").map { }
        )
            .debounce(200)
            .mapLatest { loadFocusState(context, widgetId) }
        provideContent {
            val state by updates.collectAsState(initial)
            PaperclipGlanceTheme(state.colors) { FocusContent(context, widgetId, state) }
        }
    }
}

class FocusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FocusWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { FocusWidgetTargets.clear(context, it) }
    }
}

/** What a widget shows: a checklist or a folder, by id. */
sealed interface FocusTarget {
    data class Checklist(val itemId: Long) : FocusTarget
    data class FolderItems(val folderId: Long) : FocusTarget
}

/** The target of each placed widget, in SharedPreferences by app widget id. */
object FocusWidgetTargets {
    private const val PREFS = "focus_widget"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context, widgetId: Int): FocusTarget? {
        val stored = prefs(context).getString("target_$widgetId", null) ?: return null
        val id = stored.substringAfter(':').toLongOrNull() ?: return null
        return when (stored.substringBefore(':')) {
            "C" -> FocusTarget.Checklist(id)
            "F" -> FocusTarget.FolderItems(id)
            else -> null
        }
    }

    fun set(context: Context, widgetId: Int, target: FocusTarget) {
        val value = when (target) {
            is FocusTarget.Checklist -> "C:${target.itemId}"
            is FocusTarget.FolderItems -> "F:${target.folderId}"
        }
        prefs(context).edit().putString("target_$widgetId", value).apply()
    }

    fun clear(context: Context, widgetId: Int) {
        prefs(context).edit().remove("target_$widgetId").apply()
    }

    /** Emits when any widget's target changes. */
    fun changes(context: Context) = callbackFlow {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
        prefs(context).registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs(context).unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

private sealed interface FocusBody {
    data object Locked : FocusBody
    data object NotChosen : FocusBody
    data object Gone : FocusBody
    data object Private : FocusBody
    data class Checklist(val itemId: Long, val entries: List<ChecklistItem>) : FocusBody
    data class Folder(val folderId: Long, val rows: List<FocusRow>) : FocusBody
}

private class FocusRow(val id: Long, val title: String, val type: ItemType, val subtitle: String?)

private class FocusState(val colors: ColorProviders?, val title: String, val body: FocusBody)

private const val MAX_FOLDER_ROWS = 40

private suspend fun loadFocusState(context: Context, widgetId: Int): FocusState {
    val colors = PaperclipWidgets.colors(context)
    val locked = SecurityPreferences(context).isLockEnabledFlow.first() && !WidgetUnlock.isUnlocked(context)
    if (locked) return FocusState(colors, "Paperclip", FocusBody.Locked)
    val database = PaperclipDatabase.getDatabase(context)
    val repository = ArchiveRepository(database)
    return when (val target = FocusWidgetTargets.get(context, widgetId)) {
        null -> FocusState(colors, "Paperclip", FocusBody.NotChosen)
        is FocusTarget.Checklist -> {
            val item = repository.getItemWithDetailsById(target.itemId)?.item
            when {
                item == null || item.deletedAt != null -> FocusState(colors, "Paperclip", FocusBody.Gone)
                item.isPrivate -> FocusState(colors, "Elemento privato", FocusBody.Private)
                else -> FocusState(
                    colors,
                    item.title.ifBlank { "Checklist" },
                    FocusBody.Checklist(item.id, Converters().toChecklistItems(item.checklistJson))
                )
            }
        }
        is FocusTarget.FolderItems -> {
            val folders = database.folderDao().getAllFolders()
            val folder = folders.firstOrNull { it.id == target.folderId }
                ?: return FocusState(colors, "Paperclip", FocusBody.Gone)
            val ids = FolderTree(folders).withDescendants(folder.id)
            val converters = Converters()
            val rows = repository.getFilteredItemsFlow(folderIds = ids).first()
                .map { it.item }
                .filterNot { it.isPrivate }
                .take(MAX_FOLDER_ROWS)
                .map { item ->
                    FocusRow(
                        id = item.id,
                        title = item.title.ifBlank { "Senza titolo" },
                        type = item.itemType,
                        subtitle = when (item.itemType) {
                            ItemType.CHECKLIST -> converters.toChecklistItems(item.checklistJson)
                                .takeIf { it.isNotEmpty() }?.let { list -> "${list.count { it.isChecked }}/${list.size}" }
                            else -> item.description?.let(RichText::strip)?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
                        }
                    )
                }
            FocusState(colors, folder.name, FocusBody.Folder(folder.id, rows))
        }
    }
}

/** Ticks an entry of the widget's checklist, as the feed does. */
class ToggleCheckAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val itemId = parameters[ITEM_ID] ?: return
        val checkId = parameters[CHECK_ID] ?: return
        val repository = ArchiveRepository(PaperclipDatabase.getDatabase(context))
        val item = repository.getItemWithDetailsById(itemId)?.item ?: return
        val converters = Converters()
        val entries = converters.toChecklistItems(item.checklistJson).map {
            if (it.id == checkId) it.copy(isChecked = !it.isChecked) else it
        }
        repository.updateItem(item.copy(checklistJson = converters.fromChecklistItems(entries)))
        // Redrawn by the invalidation flow; this also covers a session that has ended
        FocusWidget().updateAll(context)
    }

    companion object {
        val ITEM_ID = ActionParameters.Key<Long>("itemId")
        val CHECK_ID = ActionParameters.Key<String>("checkId")
    }
}

private fun configIntent(context: Context, widgetId: Int) =
    Intent(context, FocusWidgetConfigActivity::class.java)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

@Composable
private fun FocusContent(context: Context, widgetId: Int, state: FocusState) {
    val colors = GlanceTheme.colors
    val body = state.body
    Column(modifier = GlanceModifier.fillMaxSize().widgetContainer().padding(12.dp)) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val open = when (body) {
                is FocusBody.Checklist -> actionStartActivity(PaperclipWidgets.openItemIntent(context, body.itemId))
                else -> actionStartActivity(PaperclipWidgets.openAppIntent(context))
            }
            Row(modifier = GlanceModifier.defaultWeight().clickable(open), verticalAlignment = Alignment.CenterVertically) {
                Image(
                    provider = ImageProvider(
                        when (body) {
                            is FocusBody.Checklist -> R.drawable.ic_widget_checklist
                            is FocusBody.Folder -> R.drawable.ic_widget_folder
                            else -> R.drawable.ic_notification
                        }
                    ),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(colors.primary),
                    modifier = GlanceModifier.size(18.dp)
                )
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = state.title,
                    style = TextStyle(color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
            }
            if (body is FocusBody.Checklist) {
                val done = body.entries.count { it.isChecked }
                Text(
                    text = "$done/${body.entries.size}",
                    style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp),
                    modifier = GlanceModifier.padding(end = 6.dp)
                )
            }
            // Choose another checklist or folder
            Box(
                modifier = GlanceModifier
                    .size(32.dp)
                    .cornerRadius(16.dp)
                    .background(colors.secondaryContainer)
                    .clickable(actionStartActivity(configIntent(context, widgetId))),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_tune),
                    contentDescription = "Scegli cosa mostrare",
                    colorFilter = ColorFilter.tint(colors.onSecondaryContainer),
                    modifier = GlanceModifier.size(18.dp)
                )
            }
        }

        when (body) {
            FocusBody.Locked -> FocusMessage(
                "Paperclip è bloccato", "Tocca per sbloccare con PIN o impronta",
                actionStartActivity(Intent(context, WidgetUnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            )
            FocusBody.NotChosen -> FocusMessage(
                "Nessun elenco scelto", "Tocca per scegliere una checklist o una cartella",
                actionStartActivity(configIntent(context, widgetId))
            )
            FocusBody.Gone -> FocusMessage(
                "Non più disponibile", "L'elemento o la cartella è stato eliminato: tocca per sceglierne un altro",
                actionStartActivity(configIntent(context, widgetId))
            )
            FocusBody.Private -> FocusMessage(
                "Elemento privato", "Non viene mostrato sulla schermata home",
                actionStartActivity(configIntent(context, widgetId))
            )
            is FocusBody.Checklist -> if (body.entries.isEmpty()) {
                FocusMessage("Checklist vuota", "Tocca per aggiungere voci nell'app", actionStartActivity(PaperclipWidgets.openItemIntent(context, body.itemId)))
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                    // Entries still to do first, as in a shopping list
                    items(body.entries.sortedBy { it.isChecked }, itemId = { it.id.hashCode().toLong() }) { entry ->
                        CheckRow(body.itemId, entry)
                    }
                }
            }
            is FocusBody.Folder -> if (body.rows.isEmpty()) {
                FocusMessage("Cartella vuota", "Gli elementi della cartella compariranno qui", actionStartActivity(PaperclipWidgets.openAppIntent(context)))
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                    items(body.rows, itemId = { it.id }) { row -> FolderRow(context, row) }
                }
            }
        }
    }
}

@Composable
private fun CheckRow(itemId: Long, entry: ChecklistItem) {
    val colors = GlanceTheme.colors
    val toggle = actionRunCallback<ToggleCheckAction>(
        actionParametersOf(ToggleCheckAction.ITEM_ID to itemId, ToggleCheckAction.CHECK_ID to entry.id)
    )
    Row(
        modifier = GlanceModifier.fillMaxWidth().clickable(toggle).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CheckBox(checked = entry.isChecked, onCheckedChange = toggle)
        Text(
            text = entry.text,
            style = TextStyle(
                color = if (entry.isChecked) colors.onSurfaceVariant else colors.onSurface,
                fontSize = 14.sp,
                textDecoration = if (entry.isChecked) TextDecoration.LineThrough else TextDecoration.None
            ),
            maxLines = 2,
            modifier = GlanceModifier.defaultWeight()
        )
    }
}

@Composable
private fun FolderRow(context: Context, row: FocusRow) {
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
                    Text(text = row.subtitle, style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp), maxLines = 1)
                }
            }
        }
        Spacer(GlanceModifier.height(6.dp))
    }
}

@Composable
private fun FocusMessage(title: String, body: String, onClick: Action) {
    val colors = GlanceTheme.colors
    Column(
        modifier = GlanceModifier.fillMaxSize().clickable(onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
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
