package com.project.paperclip.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.uiDataStore: DataStore<Preferences> by preferencesDataStore(name = "ui_settings")

/** App theme chosen in the settings. */
enum class ThemeMode { LIGHT, SYSTEM, DARK }

/**
 * App color chosen in the settings: the system one (Material You from the wallpaper, Android 12+),
 * or a fixed base color from which the whole light and dark palette is generated.
 */
enum class AccentColor(val label: String, val seed: Long?) {
    SYSTEM("Automatico", null),
    // In spectrum order, as shown in the settings; stored by name, so reordering is safe
    RED("Rosso", 0xFFE53935),
    ORANGE("Arancione", 0xFFF57C00),
    LIGHT_ORANGE("Arancione chiaro", 0xFFFFB870),
    YELLOW("Giallo", 0xFFFDD835),
    GREEN("Verde", 0xFF43A047),
    TEAL("Verde acqua", 0xFF00897B),
    LIGHT_BLUE("Celeste", 0xFF4FC3F7),
    BLUE("Blu", 0xFF1E5BD8),
    PURPLE("Viola", 0xFF7B3FC4),
    FUCHSIA("Fucsia", 0xFFD500C8),
    PINK("Rosa", 0xFFF48FB1)
}

/** Order of the feed, chosen from its filter bar. Pinned items stay on top in every order. */
enum class SortOrder(val label: String) {
    NEWEST("Più recenti"),
    OLDEST("Meno recenti"),
    UPDATED("Modificati di recente"),
    TITLE("Titolo (A-Z)"),
    TYPE("Tipo")
}

class UiPreferences(private val context: Context) {

    companion object {
        val KEY_SHOW_FEED_FILTERS = booleanPreferencesKey("show_feed_filters")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_ACCENT_COLOR = stringPreferencesKey("accent_color")
        val KEY_SORT_ORDER = stringPreferencesKey("sort_order")
        val KEY_LAST_SEEN_VERSION = stringPreferencesKey("last_seen_version")
    }

    /** The version that last opened past the lock screen: tells a new install or an update (`Welcome`). */
    val lastSeenVersionFlow: Flow<String?> = context.uiDataStore.data.map { prefs -> prefs[KEY_LAST_SEEN_VERSION] }

    suspend fun setLastSeenVersion(version: String) {
        context.uiDataStore.edit { prefs ->
            prefs[KEY_LAST_SEEN_VERSION] = version
        }
    }

    val sortOrderFlow: Flow<SortOrder> = context.uiDataStore.data.map { prefs ->
        prefs[KEY_SORT_ORDER]?.let { stored -> SortOrder.entries.firstOrNull { it.name == stored } } ?: SortOrder.NEWEST
    }

    suspend fun setSortOrder(order: SortOrder) {
        context.uiDataStore.edit { prefs ->
            prefs[KEY_SORT_ORDER] = order.name
        }
    }

    val showFeedFiltersFlow: Flow<Boolean> = context.uiDataStore.data.map { prefs ->
        prefs[KEY_SHOW_FEED_FILTERS] ?: true
    }

    suspend fun setShowFeedFilters(show: Boolean) {
        context.uiDataStore.edit { prefs ->
            prefs[KEY_SHOW_FEED_FILTERS] = show
        }
    }

    val themeModeFlow: Flow<ThemeMode> = context.uiDataStore.data.map { prefs ->
        prefs[KEY_THEME_MODE]?.let { stored -> ThemeMode.entries.firstOrNull { it.name == stored } } ?: ThemeMode.SYSTEM
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.uiDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    val accentColorFlow: Flow<AccentColor> = context.uiDataStore.data.map { prefs ->
        prefs[KEY_ACCENT_COLOR]?.let { stored -> AccentColor.entries.firstOrNull { it.name == stored } } ?: AccentColor.SYSTEM
    }

    suspend fun setAccentColor(color: AccentColor) {
        context.uiDataStore.edit { prefs ->
            prefs[KEY_ACCENT_COLOR] = color.name
        }
    }
}
