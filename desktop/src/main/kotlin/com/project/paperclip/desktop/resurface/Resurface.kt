package com.project.paperclip.desktop.resurface

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.DesktopSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import kotlin.random.Random

/** How "Riscopri" picks old items (phone: `ResurfaceSettings`). */
data class ResurfaceSettings(
    val enabled: Boolean = false,
    val count: Int = 3,
    val minAgeDays: Int = 90,
    val types: Set<ItemType> = ItemType.entries.toSet(),
    val includeArchived: Boolean = true
) {
    companion object {
        val COUNT_OPTIONS = listOf(1, 3, 5)
        val AGE_OPTIONS = listOf(30 to "1 mese", 90 to "3 mesi", 180 to "6 mesi", 365 to "1 anno")
    }
}

/** Today's picks, minus the ones put away. */
data class ResurfaceDay(val day: Long, val ids: List<Long>, val dismissed: Set<Long>) {
    val visibleIds: List<Long> get() = ids.filterNot { it in dismissed }
}

/**
 * "Riscopri" on the PC (phone: `resurface/Resurface.kt`, same picking): every day a few old
 * items come back at the top of the feed. Picks are fixed for the day (seeded by it) and avoid
 * what was shown in the last [HISTORY_DAYS] days. Kept per device, like on the phone.
 */
object Resurface {
    const val HISTORY_DAYS = 60
    private const val MILLIS_PER_DAY = 24 * 60 * 60 * 1000L

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<ResurfaceSettings> = _settings.asStateFlow()

    private val _day = MutableStateFlow(loadDay())
    val day: StateFlow<ResurfaceDay> = _day.asStateFlow()

    private fun loadSettings(): ResurfaceSettings {
        val d = ResurfaceSettings()
        return ResurfaceSettings(
            enabled = DesktopSettings.get("resurface.enabled")?.toBooleanStrictOrNull() ?: d.enabled,
            count = DesktopSettings.get("resurface.count")?.toIntOrNull() ?: d.count,
            minAgeDays = DesktopSettings.get("resurface.minAgeDays")?.toIntOrNull() ?: d.minAgeDays,
            types = DesktopSettings.get("resurface.types")?.split(',')?.mapNotNull { n -> ItemType.entries.firstOrNull { it.name == n } }?.toSet() ?: d.types,
            includeArchived = DesktopSettings.get("resurface.includeArchived")?.toBooleanStrictOrNull() ?: d.includeArchived,
        )
    }

    private fun loadDay() = ResurfaceDay(
        day = DesktopSettings.get("resurface.day")?.toLongOrNull() ?: 0L,
        ids = DesktopSettings.get("resurface.ids").toIdList(),
        dismissed = DesktopSettings.get("resurface.dismissed").toIdList().toSet()
    )

    /** Saves the settings; today's picks are made again with them. */
    fun setSettings(value: ResurfaceSettings) {
        DesktopSettings.set("resurface.enabled", value.enabled.toString())
        DesktopSettings.set("resurface.count", value.count.toString())
        DesktopSettings.set("resurface.minAgeDays", value.minAgeDays.toString())
        DesktopSettings.set("resurface.types", value.types.joinToString(",") { it.name })
        DesktopSettings.set("resurface.includeArchived", value.includeArchived.toString())
        DesktopSettings.set("resurface.day", "0")
        _settings.value = value
        _day.value = loadDay()
    }

    /** Makes today's picks among [items], unless already made. Cheap when today is done. */
    @Synchronized
    fun ensureToday(items: List<ArchiveItem>, today: LocalDate = LocalDate.now()) {
        val day = today.toEpochDay()
        if (_day.value.day == day) return
        val history = DesktopSettings.get("resurface.history").toHistory().filterValues { it > day - HISTORY_DAYS }
        val picks = pick(_settings.value, items, history.keys, day)
        DesktopSettings.set("resurface.day", day.toString())
        DesktopSettings.set("resurface.ids", picks.joinToString(","))
        DesktopSettings.set("resurface.dismissed", "")
        DesktopSettings.set("resurface.history", (history + picks.associateWith { day }).entries.joinToString(",") { "${it.key}:${it.value}" })
        _day.value = loadDay()
    }

    fun dismiss(itemId: Long) {
        DesktopSettings.set("resurface.dismissed", (_day.value.dismissed + itemId).joinToString(","))
        _day.value = loadDay()
    }

    fun dismissAll() {
        DesktopSettings.set("resurface.dismissed", _day.value.ids.joinToString(","))
        _day.value = loadDay()
    }

    /** The phone's `ResurfacePreferences.pick`: old enough, chosen types, not trashed or private; unseen first. */
    fun pick(settings: ResurfaceSettings, items: List<ArchiveItem>, recent: Set<Long>, day: Long): List<Long> {
        val cutoff = (day - settings.minAgeDays) * MILLIS_PER_DAY
        val candidates = items.filter {
            it.deletedAt == null && !it.isPrivate && it.createdAt < cutoff &&
                it.itemType in settings.types && (settings.includeArchived || !it.isArchived)
        }.sortedBy { it.id }
        val random = Random(day)
        val (shownRecently, fresh) = candidates.partition { it.id in recent }
        return (fresh.shuffled(random) + shownRecently.shuffled(random)).take(settings.count).map { it.id }
    }

    private fun String?.toIdList(): List<Long> = this?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()

    private fun String?.toHistory(): Map<Long, Long> =
        this?.split(',')?.mapNotNull { entry ->
            val (id, day) = entry.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            (id.toLongOrNull() ?: return@mapNotNull null) to (day.toLongOrNull() ?: return@mapNotNull null)
        }?.toMap().orEmpty()
}
