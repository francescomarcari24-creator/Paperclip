package com.project.paperclip.wear

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.ButtonDefaults
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.compactButton
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * "Elenco" tile, like the phone's widget of the same name: one checklist whose entries are ticked
 * from here, without opening the app. It shows the checklist chosen in its detail screen ("Mostra
 * nel riquadro"), otherwise the one on top of the phone feed. A tapped entry is ticked on the
 * phone, then the tile is drawn again without it.
 */
class ChecklistTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            val job = scope.launch {
                try {
                    val state = loadState(requestParams.currentState.lastClickableId)
                    val colors = tileColorScheme(this@ChecklistTileService)
                    val layout = materialScope(
                        context = this@ChecklistTileService,
                        deviceConfiguration = requestParams.deviceConfiguration,
                        allowDynamicTheme = colors == null,
                        defaultColorScheme = colors ?: ColorScheme()
                    ) { tileLayout(state) }
                    completer.set(
                        TileBuilders.Tile.Builder()
                            .setResourcesVersion(RESOURCES_VERSION)
                            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
                            // Also redrawn at once when the phone reports a change (WearChangeListenerService)
                            .setFreshnessIntervalMillis(FRESHNESS_MS)
                            .build()
                    )
                } catch (e: Exception) {
                    completer.setException(e)
                }
            }
            completer.addCancellationListener({ job.cancel() }, Runnable::run)
            "ChecklistTile"
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> = CallbackToFutureAdapter.getFuture { completer ->
        completer.set(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())
        "ChecklistTileResources"
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private sealed interface State {
        data class Checklist(val item: WearItemDetail) : State
        data object Locked : State
        data object NoChecklist : State
        data object Unavailable : State
    }

    /** Ticks the entry [clickedId] names, if any, then reads the checklist from the phone. */
    private suspend fun loadState(clickedId: String): State {
        val client = PhoneClient(this)
        if (clickedId.startsWith(CLICK_CHECK)) {
            val (itemId, checkId) = clickedId.removePrefix(CLICK_CHECK).split(CLICK_SEPARATOR, limit = 2)
            itemId.toLongOrNull()?.let { id ->
                client.update(id, "check") { put("checkId", checkId); put("checked", true) }
            }
        }
        val settings = WearSettings(this)
        settings.tileChecklistId.value?.let { chosen ->
            client.loadItem(chosen)?.takeIf { it.type == "CHECKLIST" }?.let { return State.Checklist(it) }
        }
        // None chosen, or the chosen one is out of reach (deleted, locked, phone away)
        return when (val glance = client.loadGlance()) {
            is GlanceResult.Data -> {
                // The phone answers but the chosen one is gone: back to the one on top of the feed
                settings.tileChecklistId.value?.let { settings.setTileChecklist(null) }
                val top = glance.checklist ?: return State.NoChecklist
                client.loadItem(top.id)?.let { State.Checklist(it) } ?: State.Unavailable
            }
            GlanceResult.Locked -> State.Locked
            GlanceResult.Unavailable -> State.Unavailable
        }
    }

    private fun MaterialScope.tileLayout(state: State): LayoutElementBuilders.LayoutElement = when (state) {
        is State.Checklist -> {
            val item = state.item
            val done = item.checklist.count { it.checked }
            val open = item.checklist.filterNot { it.checked }
            primaryLayout(
                // The count first: a long title gets cut at the end
                titleSlot = { text("$done/${item.checklist.size} · ${item.title}".layoutString) },
                mainSlot = {
                    if (open.isEmpty()) {
                        text((if (item.checklist.isEmpty()) "Lista vuota" else "Tutto fatto").layoutString)
                    } else {
                        val column = LayoutElementBuilders.Column.Builder().setWidth(DimensionBuilders.expand())
                        open.take(MAX_ENTRIES).forEachIndexed { index, check ->
                            if (index > 0) column.addContent(LayoutElementBuilders.Spacer.Builder().setHeight(ENTRY_SPACING).build())
                            column.addContent(
                                compactButton(
                                    onClick = loadClickable("$CLICK_CHECK${item.id}$CLICK_SEPARATOR${check.id}"),
                                    labelContent = { text(check.text.layoutString) },
                                    width = DimensionBuilders.expand(),
                                    colors = with(ButtonDefaults) { filledTonalButtonColors() }
                                )
                            )
                        }
                        column.build()
                    }
                },
                bottomSlot = {
                    textEdgeButton(
                        onClick = openClickable(item.id),
                        labelContent = { text((if (open.size > MAX_ENTRIES) "+${open.size - MAX_ENTRIES}" else "Apri").layoutString) }
                    )
                }
            )
        }
        else -> primaryLayout(
            titleSlot = { text("Elenco".layoutString) },
            mainSlot = {
                text(
                    when (state) {
                        State.Locked -> "Archivio protetto da PIN"
                        State.NoChecklist -> "Nessuna checklist nel feed"
                        else -> "Telefono non raggiungibile"
                    }.layoutString,
                    maxLines = 3
                )
            },
            bottomSlot = {
                textEdgeButton(onClick = openClickable(null), labelContent = { text("Apri".layoutString) })
            }
        )
    }

    /** Asks for the tile again: [onTileRequest] gets [id] as the clicked element. */
    private fun loadClickable(id: String): ModifiersBuilders.Clickable = ModifiersBuilders.Clickable.Builder()
        .setId(id)
        .setOnClick(ActionBuilders.LoadAction.Builder().build())
        .build()

    /** Opens the app on the checklist's detail, or on the feed. */
    private fun openClickable(itemId: Long?): ModifiersBuilders.Clickable {
        val activity = ActionBuilders.AndroidActivity.Builder()
            .setPackageName(packageName)
            .setClassName(WearMainActivity::class.java.name)
        if (itemId != null) {
            activity.addKeyToExtraMapping(
                WearMainActivity.EXTRA_OPEN_ITEM,
                ActionBuilders.AndroidLongExtra.Builder().setValue(itemId).build()
            )
        }
        return ModifiersBuilders.Clickable.Builder()
            .setId("open")
            .setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(activity.build()).build())
            .build()
    }

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val CLICK_CHECK = "check:"
        private const val CLICK_SEPARATOR = "|"
        /** Entries that fit a round screen between the title and the bottom button. */
        private const val MAX_ENTRIES = 3
        private val ENTRY_SPACING = DimensionBuilders.dp(4f)
        private const val FRESHNESS_MS = 15 * 60 * 1000L

        fun requestUpdate(context: android.content.Context) {
            getUpdater(context).requestUpdate(ChecklistTileService::class.java)
        }
    }
}
