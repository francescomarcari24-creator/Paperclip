package com.project.paperclip.wear

import android.content.Context
import androidx.wear.tiles.TileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The watch's own look, chosen on the watch: light or dark theme and the app color. The colors
 * are the phone app's choices (`AccentColor` in `:app`), with the same seeds.
 */
enum class WearAccent(val label: String, val seed: Long?) {
    SYSTEM("Automatico", null),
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

class WearSettings(context: Context) {

    private val appContext = context.applicationContext

    private val prefs = context.getSharedPreferences("wear_settings", Context.MODE_PRIVATE)

    /** Dark is the Wear OS default: it saves battery on OLED screens. */
    private val _darkTheme = MutableStateFlow(prefs.getBoolean(KEY_DARK, true))
    val darkTheme: StateFlow<Boolean> = _darkTheme

    private val _accent = MutableStateFlow(
        prefs.getString(KEY_ACCENT, null)?.let { stored -> WearAccent.entries.firstOrNull { it.name == stored } }
            ?: WearAccent.SYSTEM
    )
    val accent: StateFlow<WearAccent> = _accent

    fun setDarkTheme(dark: Boolean) {
        _darkTheme.value = dark
        prefs.edit().putBoolean(KEY_DARK, dark).apply()
    }

    fun setAccent(accent: WearAccent) {
        _accent.value = accent
        prefs.edit().putString(KEY_ACCENT, accent.name).apply()
        // The tiles take the app color too
        TileService.getUpdater(appContext).requestUpdate(PaperclipTileService::class.java)
        TileService.getUpdater(appContext).requestUpdate(ChecklistTileService::class.java)
    }

    /**
     * The checklist the "Elenco" tile shows, chosen from its detail screen; null: the one on top
     * of the phone feed, as the complication.
     */
    private val _tileChecklistId = MutableStateFlow(prefs.getLong(KEY_TILE_CHECKLIST, 0L).takeIf { it != 0L })
    val tileChecklistId: StateFlow<Long?> = _tileChecklistId

    fun setTileChecklist(itemId: Long?) {
        _tileChecklistId.value = itemId
        prefs.edit().putLong(KEY_TILE_CHECKLIST, itemId ?: 0L).apply()
        TileService.getUpdater(appContext).requestUpdate(ChecklistTileService::class.java)
    }

    private companion object {
        const val KEY_DARK = "dark_theme"
        const val KEY_ACCENT = "accent"
        const val KEY_TILE_CHECKLIST = "tile_checklist"
    }
}
