package com.project.paperclip.ui.reader

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.project.paperclip.ui.video.toCss
import com.project.paperclip.util.ReaderMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.readerDataStore: DataStore<Preferences> by preferencesDataStore(name = "reader_settings")

/** Page background of the reader: the app's colors, or a fixed paper-like one. */
enum class ReaderTheme(val label: String) { APP("App"), LIGHT("Chiaro"), SEPIA("Seppia"), DARK("Scuro") }

enum class ReaderSpacing(val label: String, val lineHeight: Float) {
    COMPACT("Stretta", 1.4f),
    NORMAL("Normale", 1.65f),
    WIDE("Ampia", 1.95f)
}

/** How articles look in the reader (offline copy and the in-app browser's reader mode). */
data class ReaderSettings(
    val textZoom: Int = 100,
    val font: ReaderMode.Font = ReaderMode.Font.SERIF,
    val spacing: ReaderSpacing = ReaderSpacing.NORMAL,
    val theme: ReaderTheme = ReaderTheme.APP
)

class ReaderPreferences(context: Context) {
    private val store = context.applicationContext.readerDataStore

    val flow: Flow<ReaderSettings> = store.data.map { prefs ->
        ReaderSettings(
            textZoom = prefs[KEY_ZOOM] ?: 100,
            font = prefs[KEY_FONT].toEnum(ReaderMode.Font.SERIF),
            spacing = prefs[KEY_SPACING].toEnum(ReaderSpacing.NORMAL),
            theme = prefs[KEY_THEME].toEnum(ReaderTheme.APP)
        )
    }

    suspend fun set(settings: ReaderSettings) {
        store.edit {
            it[KEY_ZOOM] = settings.textZoom
            it[KEY_FONT] = settings.font.name
            it[KEY_SPACING] = settings.spacing.name
            it[KEY_THEME] = settings.theme.name
        }
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
        enumValues<T>().firstOrNull { it.name == this } ?: default

    private companion object {
        val KEY_ZOOM = intPreferencesKey("text_zoom")
        val KEY_FONT = stringPreferencesKey("font")
        val KEY_SPACING = stringPreferencesKey("spacing")
        val KEY_THEME = stringPreferencesKey("theme")
    }
}

/**
 * Where the user stopped reading each offline copy, as a fraction of the page (0 to 1), so the
 * reader opens there again. Kept on the device only.
 */
object ReadingProgress {
    fun get(context: Context, itemId: Long): Float? =
        prefs(context).getFloat(itemId.toString(), -1f).takeIf { it >= 0f }

    fun set(context: Context, itemId: Long, fraction: Float) {
        prefs(context).edit { putFloat(itemId.toString(), fraction.coerceIn(0f, 1f)) }
    }

    /** "40%" while the reading is under way; null before starting or once at the end. */
    fun label(fraction: Float?): String? =
        fraction?.takeIf { it in STARTED..FINISHED }?.let { "${(it * 100).toInt()}%" }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("reading_progress", Context.MODE_PRIVATE)

    private const val STARTED = 0.02f
    private const val FINISHED = 0.97f
}

/** The reader page's style for [settings], with the app's colors when the theme is [ReaderTheme.APP]. */
@Composable
fun readerStyle(settings: ReaderSettings): ReaderMode.Style {
    val scheme = MaterialTheme.colorScheme
    val colors = when (settings.theme) {
        ReaderTheme.APP -> ReaderMode.Colors(
            background = scheme.surface.toCss(),
            text = scheme.onSurface.toCss(),
            secondaryText = scheme.onSurfaceVariant.toCss(),
            link = scheme.primary.toCss()
        )
        ReaderTheme.LIGHT -> ReaderMode.Colors("#FFFFFF", "#1B1B1B", "#5F5F5F", "#1A5FB4")
        ReaderTheme.SEPIA -> ReaderMode.Colors("#F4ECD8", "#4B3A2A", "#7A6650", "#9A4A12")
        ReaderTheme.DARK -> ReaderMode.Colors("#121212", "#E2E2E2", "#A0A0A0", "#8AB4F8")
    }
    return ReaderMode.Style(colors, settings.font, settings.spacing.lineHeight)
}

/** "Aa" sheet of the reader: text size, typeface, line spacing, background. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderSettingsSheet(settings: ReaderSettings, onChange: (ReaderSettings) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp)
        ) {
            Text("Dimensione del testo", style = MaterialTheme.typography.labelLarge)
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(
                    onClick = { onChange(settings.copy(textZoom = (settings.textZoom - ZOOM_STEP).coerceAtLeast(ZOOM_MIN))) },
                    enabled = settings.textZoom > ZOOM_MIN
                ) { Icon(Icons.Default.TextDecrease, contentDescription = "Testo più piccolo") }
                Text(
                    "${settings.textZoom}%",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                FilledTonalIconButton(
                    onClick = { onChange(settings.copy(textZoom = (settings.textZoom + ZOOM_STEP).coerceAtMost(ZOOM_MAX))) },
                    enabled = settings.textZoom < ZOOM_MAX
                ) { Icon(Icons.Default.TextIncrease, contentDescription = "Testo più grande") }
            }

            Spacer(modifier = Modifier.height(20.dp))
            Text("Carattere", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderMode.Font.entries.forEach { font ->
                    FilterChip(
                        selected = settings.font == font,
                        onClick = { onChange(settings.copy(font = font)) },
                        label = { Text(font.label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Interlinea", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderSpacing.entries.forEach { spacing ->
                    FilterChip(
                        selected = settings.spacing == spacing,
                        onClick = { onChange(settings.copy(spacing = spacing)) },
                        label = { Text(spacing.label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Sfondo", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderTheme.entries.forEach { theme ->
                    FilterChip(
                        selected = settings.theme == theme,
                        onClick = { onChange(settings.copy(theme = theme)) },
                        label = { Text(theme.label) }
                    )
                }
            }
        }
    }
}

private const val ZOOM_STEP = 10
private const val ZOOM_MIN = 70
private const val ZOOM_MAX = 200
