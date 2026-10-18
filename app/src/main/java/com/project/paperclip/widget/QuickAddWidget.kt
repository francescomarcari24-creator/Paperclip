package com.project.paperclip.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import com.project.paperclip.R
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.ui.MainActivity
import kotlinx.coroutines.flow.map

/** Home screen row of buttons that open the editor for a new item. */
class QuickAddWidget : GlanceAppWidget() {

    // Buttons are sized on the actual widget size, so they fit any resize
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = PaperclipWidgets.colors(context)
        // Followed live: a running session only recomposes on update (see PinnedWidget)
        val updates = UiPreferences(context).accentColorFlow.map { PaperclipWidgets.colors(context) }
        provideContent {
            val colors by updates.collectAsState(initial)
            PaperclipGlanceTheme(colors) { QuickAddContent(context) }
        }
    }
}

class QuickAddWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickAddWidget()
}

private class QuickAddButton(val type: String, val icon: Int, val label: String)

// Photo and audio open straight on the camera and the recorder; "Altro" opens the type selection
private val QUICK_ADD_BUTTONS = listOf(
    QuickAddButton(ItemType.NOTE.name, R.drawable.ic_widget_note, "Nuova nota"),
    QuickAddButton(ItemType.CHECKLIST.name, R.drawable.ic_widget_checklist, "Nuova checklist"),
    QuickAddButton(ItemType.PHOTO.name, R.drawable.ic_widget_photo, "Scatta una foto"),
    QuickAddButton(ItemType.AUDIO.name, R.drawable.ic_widget_mic, "Registra audio"),
    QuickAddButton(MainActivity.WIDGET_ADD_ANY, R.drawable.ic_widget_add, "Altro")
)

@Composable
private fun QuickAddContent(context: Context) {
    val size = LocalSize.current
    val buttonSize = minOf(56.dp, size.height - 16.dp, size.width / QUICK_ADD_BUTTONS.size - 8.dp)
        .coerceAtLeast(32.dp)
    Row(
        modifier = GlanceModifier.fillMaxSize().widgetContainer().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        QUICK_ADD_BUTTONS.forEach { button ->
            val other = button.type == MainActivity.WIDGET_ADD_ANY
            Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = GlanceModifier
                        .size(buttonSize)
                        .cornerRadius(buttonSize / 2)
                        .background(if (other) GlanceTheme.colors.secondaryContainer else GlanceTheme.colors.primaryContainer)
                        .clickable(actionStartActivity(PaperclipWidgets.addItemIntent(context, button.type))),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        provider = ImageProvider(button.icon),
                        contentDescription = button.label,
                        colorFilter = ColorFilter.tint(
                            if (other) GlanceTheme.colors.onSecondaryContainer else GlanceTheme.colors.onPrimaryContainer
                        ),
                        modifier = GlanceModifier.size(buttonSize / 2)
                    )
                }
            }
        }
    }
}
