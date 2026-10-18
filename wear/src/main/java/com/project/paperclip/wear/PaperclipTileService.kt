package com.project.paperclip.wear

import androidx.compose.ui.graphics.toArgb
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
import androidx.wear.protolayout.material3.icon
import androidx.wear.protolayout.material3.iconButton
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.types.LayoutColor
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.project.paperclip.wear.ui.buildColorScheme

/**
 * Tile with the quick add buttons of the Aggiungi page: note, checklist, voice recording. Each
 * opens the app straight on that action; the bottom button opens the feed.
 */
class PaperclipTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            val layout = materialScope(
                context = this,
                deviceConfiguration = requestParams.deviceConfiguration,
                // "Automatico" follows the watch's system colors, as in the app
                allowDynamicTheme = colorScheme() == null,
                defaultColorScheme = colorScheme() ?: ColorScheme()
            ) { tileLayout() }
            completer.set(
                TileBuilders.Tile.Builder()
                    .setResourcesVersion(RESOURCES_VERSION)
                    .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
                    .build()
            )
            "PaperclipTile"
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> = CallbackToFutureAdapter.getFuture { completer ->
        val resources = ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION)
        ADD_BUTTONS.forEach { button ->
            resources.addIdToImageMapping(
                button.resourceId,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(
                        ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(button.drawable).build()
                    )
                    .build()
            )
        }
        completer.set(resources.build())
        "PaperclipTileResources"
    }

    /** The app color chosen on the watch, or null for the system colors. Tiles are always dark. */
    private fun colorScheme(): ColorScheme? {
        val accent = WearSettings(this).accent.value
        if (accent == WearAccent.SYSTEM) return null
        val scheme = buildColorScheme(this, dark = true, accent = accent)
        fun c(color: androidx.compose.ui.graphics.Color) = LayoutColor(color.toArgb())
        return ColorScheme(
            primary = c(scheme.primary),
            primaryDim = c(scheme.primaryDim),
            primaryContainer = c(scheme.primaryContainer),
            onPrimary = c(scheme.onPrimary),
            onPrimaryContainer = c(scheme.onPrimaryContainer),
            secondary = c(scheme.secondary),
            secondaryDim = c(scheme.secondaryDim),
            secondaryContainer = c(scheme.secondaryContainer),
            onSecondary = c(scheme.onSecondary),
            onSecondaryContainer = c(scheme.onSecondaryContainer),
            tertiary = c(scheme.tertiary),
            tertiaryDim = c(scheme.tertiaryDim),
            tertiaryContainer = c(scheme.tertiaryContainer),
            onTertiary = c(scheme.onTertiary),
            onTertiaryContainer = c(scheme.onTertiaryContainer),
            surfaceContainerLow = c(scheme.surfaceContainerLow),
            surfaceContainer = c(scheme.surfaceContainer),
            surfaceContainerHigh = c(scheme.surfaceContainerHigh),
            onSurface = c(scheme.onSurface),
            onSurfaceVariant = c(scheme.onSurfaceVariant),
            outline = c(scheme.outline),
            outlineVariant = c(scheme.outlineVariant),
            background = c(scheme.background),
            onBackground = c(scheme.onBackground),
            error = c(scheme.error),
            errorDim = c(scheme.errorDim),
            errorContainer = c(scheme.errorContainer),
            onError = c(scheme.onError),
            onErrorContainer = c(scheme.onErrorContainer)
        )
    }

    private fun MaterialScope.tileLayout(): LayoutElementBuilders.LayoutElement = primaryLayout(
        titleSlot = { text("Paperclip".layoutString) },
        mainSlot = {
            // A plain row of fixed-size buttons, centered in the slot. buttonGroup spreads its
            // items over the full width: the round buttons kept their size and the spare room
            // ended up on the right; wrapped, it shrinks them to nothing
            val row = LayoutElementBuilders.Row.Builder()
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            ADD_BUTTONS.forEachIndexed { index, button ->
                if (index > 0) row.addContent(LayoutElementBuilders.Spacer.Builder().setWidth(BUTTON_SPACING).build())
                row.addContent(
                    iconButton(
                        onClick = launchClickable("add_${button.type}", button.type),
                        iconContent = { icon(button.resourceId) },
                        width = BUTTON_SIZE,
                        height = BUTTON_SIZE,
                        // The note, the most common, stands out as on the Aggiungi page
                        colors = with(ButtonDefaults) {
                            if (index == 0) filledButtonColors() else filledTonalButtonColors()
                        }
                    )
                )
            }
            LayoutElementBuilders.Box.Builder()
                .setWidth(DimensionBuilders.expand())
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(row.build())
                .build()
        },
        bottomSlot = {
            textEdgeButton(
                onClick = launchClickable("open", null),
                labelContent = { text("Apri".layoutString) }
            )
        }
    )

    /** Opens the app; with [addType] it goes straight to that kind of new item. */
    private fun launchClickable(id: String, addType: String?): ModifiersBuilders.Clickable {
        val activity = ActionBuilders.AndroidActivity.Builder()
            .setPackageName(packageName)
            .setClassName(WearMainActivity::class.java.name)
        if (addType != null) {
            activity.addKeyToExtraMapping(
                WearMainActivity.EXTRA_ADD,
                ActionBuilders.AndroidStringExtra.Builder().setValue(addType).build()
            )
        }
        return ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(activity.build()).build())
            .build()
    }

    private class AddButton(val type: String, val drawable: Int) {
        val resourceId = "icon_$type"
    }

    private companion object {
        const val RESOURCES_VERSION = "1"
        val BUTTON_SIZE = DimensionBuilders.dp(48f)
        val BUTTON_SPACING = DimensionBuilders.dp(8f)
        val ADD_BUTTONS = listOf(
            AddButton("NOTE", R.drawable.ic_tile_note),
            AddButton("CHECKLIST", R.drawable.ic_tile_checklist),
            AddButton("AUDIO", R.drawable.ic_tile_mic)
        )
    }
}
