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

class UiPreferences(private val context: Context) {

    companion object {
        val KEY_SHOW_FEED_FILTERS = booleanPreferencesKey("show_feed_filters")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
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
}
