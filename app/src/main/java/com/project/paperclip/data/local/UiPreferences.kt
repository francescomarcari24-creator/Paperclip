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
    RED("Rosso", 0xFFE53935),
    YELLOW("Giallo", 0xFFFDD835),
    GREEN("Verde", 0xFF43A047),
    BLUE("Blu", 0xFF1E5BD8),
    PURPLE("Viola", 0xFF7B3FC4),
    PINK("Rosa", 0xFFF48FB1),
    ORANGE("Arancione", 0xFFF57C00),
    LIGHT_BLUE("Celeste", 0xFF4FC3F7),
    FUCHSIA("Fucsia", 0xFFD500C8),
    LIGHT_ORANGE("Arancione chiaro", 0xFFFFB870)
}

class UiPreferences(private val context: Context) {

    companion object {
        val KEY_SHOW_FEED_FILTERS = booleanPreferencesKey("show_feed_filters")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_ACCENT_COLOR = stringPreferencesKey("accent_color")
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
