package com.project.paperclip.reminder

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.project.paperclip.R
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.ui.MainActivity
import com.project.paperclip.util.RichText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Fired by the alarm of an item's reminder: shows the notification and schedules the next one. */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val itemId = intent.getLongExtra(ReminderScheduler.EXTRA_ITEM_ID, 0L)
        if (itemId == 0L) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repository = ArchiveRepository(PaperclipDatabase.getDatabase(context))
                // Deleted or trashed item, or reminder removed in the meantime: nothing to show
                val item = repository.getItemWithDetailsById(itemId)?.item ?: return@launch
                if (item.deletedAt != null) return@launch
                // The archive behind the app lock: the notification says nothing of the item
                val archiveLocked = SecurityPreferences(context).isLockEnabledFlow.first()
                // Snoozed from the notification: shown again, even if the one-off reminder is spent
                if (intent.action == ReminderScheduler.ACTION_SNOOZED) {
                    showNotification(context, item, archiveLocked)
                    return@launch
                }
                if (item.reminderMinutes == null) return@launch
                showNotification(context, item, archiveLocked)
                if (item.reminderDays == 0) {
                    // One-off reminder: done, like an alarm clock that turns itself off
                    repository.updateItem(item.copy(reminderMinutes = null))
                } else {
                    ReminderScheduler(context).schedule(item)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    /**
     * The item's title and description; only that a reminder fired when the item is private or
     * [archiveLocked]: notifications also reach the watch and show with the phone unlocked.
     */
    private fun showNotification(context: Context, item: ArchiveItem, archiveLocked: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Promemoria", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Promemoria impostati sugli elementi dell'archivio"
            }
        )

        val openIntent = PendingIntent.getActivity(
            context,
            item.id.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_ITEM_ID, item.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = when {
            item.isPrivate -> "Promemoria privato"
            archiveLocked -> "Promemoria Paperclip"
            else -> item.title.ifBlank { "Promemoria" }
        }
        val text = if (item.isPrivate || archiveLocked) "Apri Paperclip per vederlo"
            else item.description?.takeIf { it.isNotBlank() }?.let(RichText::strip) ?: "Promemoria da Paperclip"

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            // Also shown on the watch, where the notification is bridged with its actions
            .addAction(R.drawable.ic_action_done, "Fatto", ReminderActionReceiver.intent(context, item.id, ReminderActionReceiver.ACTION_DONE))
            .addAction(
                R.drawable.ic_action_snooze,
                "Tra ${ReminderScheduler.SNOOZE_MINUTES} min",
                ReminderActionReceiver.intent(context, item.id, ReminderActionReceiver.ACTION_SNOOZE)
            )
            // The archive may be behind the app lock: on the lock screen show only that a reminder fired
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Promemoria Paperclip")
                    .build()
            )
            .build()
        NotificationManagerCompat.from(context).notify(item.id.toInt(), notification)
    }

    companion object {
        private const val CHANNEL_ID = "reminders"
    }
}

/** The buttons of a reminder notification: "Fatto" dismisses it, "Tra 10 min" shows it again later. */
class ReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val itemId = intent.getLongExtra(ReminderScheduler.EXTRA_ITEM_ID, 0L)
        if (itemId == 0L) return
        NotificationManagerCompat.from(context).cancel(itemId.toInt())
        if (intent.action == ACTION_SNOOZE) ReminderScheduler(context).snooze(itemId)
    }

    companion object {
        const val ACTION_DONE = "com.project.paperclip.action.REMINDER_DONE"
        const val ACTION_SNOOZE = "com.project.paperclip.action.REMINDER_SNOOZE"

        fun intent(context: Context, itemId: Long, action: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            itemId.toInt(),
            Intent(context, ReminderActionReceiver::class.java).setAction(action).putExtra(ReminderScheduler.EXTRA_ITEM_ID, itemId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

/** Alarms don't survive a reboot and follow wall-clock time: re-create them when either changes. */
class ReminderRescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Exported for the system broadcasts: ignore anything else another app could send
        if (intent.action !in RESCHEDULE_ACTIONS) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ReminderScheduler(context).rescheduleAll(ArchiveRepository(PaperclipDatabase.getDatabase(context)))
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        /** The intent-filter actions in the manifest. */
        // The exact-alarm action is an Android 12 constant compiled in as a plain string: harmless earlier
        @SuppressLint("InlinedApi")
        private val RESCHEDULE_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
    }
}
