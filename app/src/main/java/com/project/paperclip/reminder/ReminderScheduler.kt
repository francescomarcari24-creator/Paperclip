package com.project.paperclip.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.repository.ArchiveRepository
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * Schedules item reminders with [AlarmManager]: one alarm per item, for the next occurrence only.
 * [ReminderReceiver] shows the notification and schedules the following one for repeating reminders.
 */
class ReminderScheduler(context: Context) {

    private val context = context.applicationContext
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    /** Schedules the next occurrence of the item's reminder, or cancels its alarm if it has none. */
    fun schedule(item: ArchiveItem) {
        val minutes = item.reminderMinutes
        if (minutes == null) {
            cancel(item.id)
            return
        }
        val triggerAt = nextTrigger(minutes, item.reminderDays, System.currentTimeMillis())
        val intent = alarmIntent(item.id)
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, intent)
        } else {
            // Without the "Alarms & reminders" permission the system may deliver it some minutes late
            alarmManager.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, INEXACT_WINDOW_MS, intent)
        }
    }

    fun cancel(itemId: Long) {
        alarmManager.cancel(alarmIntent(itemId))
        alarmManager.cancel(snoozeIntent(itemId))
    }

    /**
     * Shows the item's reminder again in [SNOOZE_MINUTES] minutes ("Tra 10 min" on the
     * notification). A separate alarm: the reminder's own schedule stays as it is.
     */
    fun snooze(itemId: Long) {
        val triggerAt = System.currentTimeMillis() + SNOOZE_MINUTES * 60 * 1000L
        val intent = snoozeIntent(itemId)
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, intent)
        } else {
            alarmManager.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, INEXACT_WINDOW_MS, intent)
        }
    }

    /** Re-creates every alarm: they are lost on reboot, and synced or restored items bring new ones. */
    suspend fun rescheduleAll(repository: ArchiveRepository) {
        repository.getItemsWithReminder().forEach(::schedule)
    }

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private fun alarmIntent(itemId: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        itemId.toInt(),
        Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ITEM_ID, itemId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    // Its own action makes it a different PendingIntent from the item's regular alarm
    private fun snoozeIntent(itemId: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        itemId.toInt(),
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_SNOOZED).putExtra(EXTRA_ITEM_ID, itemId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        const val EXTRA_ITEM_ID = "com.project.paperclip.extra.REMINDER_ITEM_ID"
        /** The alarm of a snoozed reminder: shows the notification again, nothing else. */
        const val ACTION_SNOOZED = "com.project.paperclip.action.REMINDER_SNOOZED"
        const val SNOOZE_MINUTES = 10
        private const val INEXACT_WINDOW_MS = 10 * 60 * 1000L

        /** Every weekday selected. */
        const val ALL_DAYS = 0b1111111

        /** Labels of the weekdays, Monday first, in bit order of `ArchiveItem.reminderDays`. */
        val DAY_INITIALS = listOf("L", "M", "M", "G", "V", "S", "D")
        private val DAY_SHORT_NAMES = listOf("Lun", "Mar", "Mer", "Gio", "Ven", "Sab", "Dom")

        fun dayBit(day: DayOfWeek): Int = 1 shl (day.value - 1)

        /**
         * Next time strictly after [now] at [minutes] past midnight, on one of [days]
         * (any day when [days] is 0, like a one-off alarm clock).
         */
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
}
