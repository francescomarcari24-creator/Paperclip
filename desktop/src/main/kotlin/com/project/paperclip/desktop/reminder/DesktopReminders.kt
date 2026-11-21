package com.project.paperclip.desktop.reminder

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.desktop.DesktopSettings
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.data.DesktopRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * The phone's reminder times (`ReminderScheduler` companion): an item's reminder is a time of day
 * ([ArchiveItem.reminderMinutes]) and the weekdays it repeats on ([ArchiveItem.reminderDays],
 * Monday = bit 0; 0: once). Same results on both, since reminders travel with the item.
 */
object ReminderTimes {
    const val ALL_DAYS = 0b1111111
    const val SNOOZE_MINUTES = 10

    /** Labels of the weekdays, Monday first, in bit order of `ArchiveItem.reminderDays`. */
    val DAY_INITIALS = listOf("L", "M", "M", "G", "V", "S", "D")
    private val DAY_SHORT_NAMES = listOf("Lun", "Mar", "Mer", "Gio", "Ven", "Sab", "Dom")

    fun dayBit(day: DayOfWeek): Int = 1 shl (day.value - 1)

    /** Next time strictly after [now] at [minutes] past midnight, on one of [days] (any day when 0). */
    fun nextTrigger(minutes: Int, days: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val nowDateTime = Instant.ofEpochMilli(now).atZone(zone)
        val time = LocalTime.of(minutes / 60, minutes % 60)
        // A week ahead is always enough: today at an earlier time comes back 7 days later
        for (offset in 0L..7L) {
            val date = nowDateTime.toLocalDate().plusDays(offset)
            val candidate = date.atTime(time).atZone(zone)
            if (!candidate.isAfter(nowDateTime)) continue
            if (days == 0 || days and dayBit(date.dayOfWeek) != 0) return candidate.toInstant().toEpochMilli()
        }
        error("No weekday in $days")
    }

    /** Like an alarm clock's summary: "Domani alle 08:30", "Lun, Mer alle 08:30"… */
    fun describe(minutes: Int, days: Int, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val time = "%02d:%02d".format(minutes / 60, minutes % 60)
        val whenText = when (days) {
            0 -> {
                val date = Instant.ofEpochMilli(nextTrigger(minutes, 0, now, zone)).atZone(zone).toLocalDate()
                if (date == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) "Oggi" else "Domani"
            }
            ALL_DAYS -> "Ogni giorno"
            else -> DAY_SHORT_NAMES.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ")
        }
        return "$whenText alle $time"
    }
}

/**
 * Reminders on the PC (phone: `ReminderScheduler` + `ReminderReceiver`): while Paperclip runs,
 * also hidden in the notification area, it checks every half minute which reminders came due
 * since the last check, notifies them ([notify]), and clears a one-off reminder once shown, as the
 * phone does (the change travels with the sync). Missed while the PC was off: shown at start if
 * no older than [CATCH_UP_MS].
 */
class DesktopReminders(
    private val database: DesktopDatabase,
    private val repository: DesktopRepository,
    private val scope: CoroutineScope,
    private val notify: (ArchiveItem) -> Unit,
) {
    /** Reminders postponed with "Tra 10 min": item id to the time they come back. */
    private val snoozed = ConcurrentHashMap<Long, Long>()

    var enabled: Boolean
        get() = DesktopSettings.get("reminders") != "false"
        set(value) = DesktopSettings.set("reminders", value.toString())

    fun start() {
        scope.launch {
            var lastCheck = maxOf(
                DesktopSettings.get("remindersChecked")?.toLongOrNull() ?: System.currentTimeMillis(),
                System.currentTimeMillis() - CATCH_UP_MS
            )
            while (isActive) {
                val now = System.currentTimeMillis()
                runCatching { if (enabled) check(lastCheck, now) }
                lastCheck = now
                DesktopSettings.set("remindersChecked", now.toString())
                delay(CHECK_MS)
            }
        }
    }

    fun snooze(item: ArchiveItem) {
        snoozed[item.id] = System.currentTimeMillis() + ReminderTimes.SNOOZE_MINUTES * 60_000L
    }

    internal suspend fun check(from: Long, to: Long) {
        snoozed.entries.filter { it.value in (from + 1)..to }.forEach { (id, _) ->
            snoozed.remove(id)
            database.archiveDao().getItemWithDetailsById(id)?.item?.takeIf { it.deletedAt == null }?.let(notify)
        }
        database.archiveDao().getItemsWithReminder().forEach { item ->
            val minutes = item.reminderMinutes ?: return@forEach
            if (item.deletedAt != null) return@forEach
            // Due if its next time after the last check has passed by now
            val due = runCatching { ReminderTimes.nextTrigger(minutes, item.reminderDays, from) }.getOrNull() ?: return@forEach
            if (due > to) return@forEach
            notify(item)
            // One-off reminder: done, like an alarm clock that turns itself off
            if (item.reminderDays == 0) repository.update(item.copy(reminderMinutes = null))
        }
    }

    companion object {
        private const val CHECK_MS = 30_000L
        /** Reminders missed while the PC was off are shown at start if this recent. */
        private const val CATCH_UP_MS = 12 * 60 * 60 * 1000L
    }
}
