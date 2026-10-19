package com.project.paperclip.resurface

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import kotlin.random.Random

private val Context.resurfaceDataStore: DataStore<Preferences> by preferencesDataStore(name = "resurface")

/** How "Riscopri" picks old items, chosen in the settings. */
data class ResurfaceSettings(
    val enabled: Boolean = false,
    /** Items shown each day. */
    val count: Int = 3,
    /** Only items saved at least this many days ago. */
    val minAgeDays: Int = 90,
    val types: Set<ItemType> = ItemType.entries.toSet(),
    val includeArchived: Boolean = true
) {
    companion object {
        val COUNT_OPTIONS = listOf(1, 3, 5)
        /** Days, with their labels. */
        val AGE_OPTIONS = listOf(30 to "1 mese", 90 to "3 mesi", 180 to "6 mesi", 365 to "1 anno")
    }
}

/** Today's picks: [ids] in order, minus the ones the user has put away ([dismissed]). */
data class ResurfaceDay(val day: Long, val ids: List<Long>, val dismissed: Set<Long>) {
    val visibleIds: List<Long> get() = ids.filterNot { it in dismissed }
}

/**
 * "Riscopri": every day a few old items come back at the top of the feed, so the archive
 * doesn't become a place things go to be forgotten. Picks are fixed for the day and avoid
 * what was shown in the last [HISTORY_DAYS] days, as long as there are other candidates.
 */
class ResurfacePreferences(private val context: Context) {

    val settingsFlow: Flow<ResurfaceSettings> = context.resurfaceDataStore.data.map { prefs ->
        val defaults = ResurfaceSettings()
        ResurfaceSettings(
            enabled = prefs[KEY_ENABLED] ?: defaults.enabled,
            count = prefs[KEY_COUNT] ?: defaults.count,
            minAgeDays = prefs[KEY_MIN_AGE_DAYS] ?: defaults.minAgeDays,
            types = prefs[KEY_TYPES]?.let { stored ->
                stored.split(',').mapNotNull { name -> ItemType.entries.firstOrNull { it.name == name } }.toSet()
            } ?: defaults.types,
            includeArchived = prefs[KEY_INCLUDE_ARCHIVED] ?: defaults.includeArchived
        )
    }

    val dayFlow: Flow<ResurfaceDay> = context.resurfaceDataStore.data.map { prefs ->
        ResurfaceDay(
            day = prefs[KEY_DAY] ?: 0L,
            ids = prefs[KEY_IDS].toIdList(),
            dismissed = prefs[KEY_DISMISSED].toIdList().toSet()
        )
    }

    /** Saves the settings; today's picks are made again with them. */
    suspend fun setSettings(settings: ResurfaceSettings) {
        context.resurfaceDataStore.edit { prefs ->
            prefs[KEY_ENABLED] = settings.enabled
            prefs[KEY_COUNT] = settings.count
            prefs[KEY_MIN_AGE_DAYS] = settings.minAgeDays
            prefs[KEY_TYPES] = settings.types.joinToString(",") { it.name }
            prefs[KEY_INCLUDE_ARCHIVED] = settings.includeArchived
            prefs[KEY_DAY] = 0L
        }
    }

    /**
     * Makes today's picks among [items], unless they were made already. Returns at once when
     * today is already done, so it can run on every change of the archive.
     */
    suspend fun ensureToday(settings: ResurfaceSettings, items: List<ArchiveItem>, today: LocalDate = LocalDate.now()) {
        val day = today.toEpochDay()
        context.resurfaceDataStore.edit { prefs ->
            if (prefs[KEY_DAY] == day) return@edit
            val history = prefs[KEY_HISTORY].toHistory().filterValues { it > day - HISTORY_DAYS }
            val picks = pick(settings, items, history.keys, day)
            prefs[KEY_DAY] = day
            prefs[KEY_IDS] = picks.joinToString(",")
            prefs[KEY_DISMISSED] = ""
            prefs[KEY_HISTORY] = (history + picks.associateWith { day }).entries.joinToString(",") { "${it.key}:${it.value}" }
        }
    }

    suspend fun dismiss(itemId: Long) {
        context.resurfaceDataStore.edit { prefs ->
            prefs[KEY_DISMISSED] = (prefs[KEY_DISMISSED].toIdList() + itemId).distinct().joinToString(",")
        }
    }

    suspend fun dismissAll() {
        context.resurfaceDataStore.edit { prefs -> prefs[KEY_DISMISSED] = prefs[KEY_IDS].orEmpty() }
    }

    companion object {
        /** An item shown in Riscopri is not picked again for this many days, if others are left. */
        const val HISTORY_DAYS = 60
        private val KEY_ENABLED = booleanPreferencesKey("enabled")
        private val KEY_COUNT = intPreferencesKey("count")
        private val KEY_MIN_AGE_DAYS = intPreferencesKey("min_age_days")
        private val KEY_TYPES = stringPreferencesKey("types")
        private val KEY_INCLUDE_ARCHIVED = booleanPreferencesKey("include_archived")
        private val KEY_DAY = longPreferencesKey("day")
        private val KEY_IDS = stringPreferencesKey("ids")
        private val KEY_DISMISSED = stringPreferencesKey("dismissed")
        /** "id:epochDay" of every item shown in the last [HISTORY_DAYS] days. */
        private val KEY_HISTORY = stringPreferencesKey("history")

        /**
         * The candidates are items old enough, of the chosen types, outside the trash and not
         * private; those not shown recently go first. Random, but the same for the same day.
         */
        internal fun pick(settings: ResurfaceSettings, items: List<ArchiveItem>, recent: Set<Long>, day: Long): List<Long> {
            val cutoff = (day - settings.minAgeDays) * MILLIS_PER_DAY
            val candidates = items.filter {
                it.deletedAt == null && !it.isPrivate && it.createdAt < cutoff &&
                    it.itemType in settings.types && (settings.includeArchived || !it.isArchived)
            }.sortedBy { it.id }
            val random = Random(day)
            val (shownRecently, fresh) = candidates.partition { it.id in recent }
            return (fresh.shuffled(random) + shownRecently.shuffled(random)).take(settings.count).map { it.id }
        }

        private const val MILLIS_PER_DAY = 24 * 60 * 60 * 1000L

        private fun String?.toIdList(): List<Long> =
            this?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()

        private fun String?.toHistory(): Map<Long, Long> =
            this?.split(',')?.mapNotNull { entry ->
                val (id, day) = entry.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                (id.toLongOrNull() ?: return@mapNotNull null) to (day.toLongOrNull() ?: return@mapNotNull null)
            }?.toMap().orEmpty()
    }
}
