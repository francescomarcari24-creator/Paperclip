package com.project.paperclip.widget

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProviders
import androidx.glance.material3.ColorProviders
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.ui.MainActivity
import com.project.paperclip.ui.theme.schemeFromSeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Shared pieces of the home screen widgets: theme, intents into the app, refresh. */
object PaperclipWidgets {

    /**
     * Redraws the widgets when what they show changes. Every write to the archive goes through
     * the one Room instance (app, share sheet, watch, P2P sync, backup restore), so its
     * invalidation tracker sees them all without hooks in each writer.
     */
    @OptIn(FlowPreview::class)
    fun observeChanges(context: Context, scope: CoroutineScope) {
        val appContext = context.applicationContext
        scope.launch {
            PaperclipDatabase.getDatabase(appContext).invalidationTracker
                .createFlow("archive_items", emitInitialState = false)
                // A sync or a bulk action writes many rows in a burst: redraw once at the end
                .debounce(500)
                .collect {
                    PinnedWidget().updateAll(appContext)
                    FocusWidget().updateAll(appContext)
                }
        }
        scope.launch {
            combine(
                SecurityPreferences(appContext).isLockEnabledFlow,
                UiPreferences(appContext).accentColorFlow
            ) { locked, accent -> locked to accent }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    QuickAddWidget().updateAll(appContext)
                    PinnedWidget().updateAll(appContext)
                    FocusWidget().updateAll(appContext)
                }
        }
    }

    /**
     * The app color chosen in the settings, light and dark. Null for the system color: Glance's
     * default is Material You, as in the app. Widgets follow the system light/dark, like the
     * rest of the home screen.
     */
    suspend fun colors(context: Context): ColorProviders? {
        val seed = UiPreferences(context).accentColorFlow.first().seed ?: return null
        return ColorProviders(light = schemeFromSeed(seed, dark = false), dark = schemeFromSeed(seed, dark = true))
    }

    // Brings back the running app instead of stacking a second copy, like reminder notifications
    private fun appIntent(context: Context) = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun openAppIntent(context: Context): Intent = appIntent(context)

    fun openItemIntent(context: Context, itemId: Long): Intent =
        appIntent(context).putExtra(MainActivity.EXTRA_OPEN_ITEM_ID, itemId)

    /** [type]: an ItemType name, or [MainActivity.WIDGET_ADD_ANY] for the type selection. */
    fun addItemIntent(context: Context, type: String): Intent =
        appIntent(context).putExtra(MainActivity.EXTRA_WIDGET_ADD, type)
}

@Composable
internal fun PaperclipGlanceTheme(colors: ColorProviders?, content: @Composable () -> Unit) {
    GlanceTheme(colors = colors ?: GlanceTheme.colors, content = content)
}

/** Widget container: themed background with the launcher's corner radius (Android 12+). */
@Composable
internal fun GlanceModifier.widgetContainer(): GlanceModifier {
    val base = appWidgetBackground().background(GlanceTheme.colors.widgetBackground)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        base.cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        base.cornerRadius(24.dp)
    }
}
