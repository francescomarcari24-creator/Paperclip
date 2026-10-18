package com.project.paperclip.security

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import com.project.paperclip.widget.PinnedWidget
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The PIN-locked widget unlocked from the home screen (`WidgetUnlockActivity`): its content shows
 * until the screen turns off or [DURATION_MS] at most, and the app opens without asking again
 * meanwhile. Stored rather than kept in memory, since the widget is drawn by other processes
 * (the widget's own update, the alarm that locks it again) and the app's may be gone.
 */
object WidgetUnlock {

    const val DURATION_MS = 5 * 60_000L

    private const val PREFS = "widget_unlock"
    private const val KEY_UNTIL_ELAPSED = "until_elapsed"
    private const val KEY_BOOT_COUNT = "boot_count"
    /** Set by the widget's lock button: the app, unlocked in memory, locks on its next start. */
    private const val KEY_APP_LOCK_REQUESTED = "app_lock_requested"

    // Time since boot, not the wall clock: changing the time can't stretch the unlock. The boot
    // count makes a reboot end it, since the time since boot starts again from zero
    fun isUnlocked(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val until = prefs.getLong(KEY_UNTIL_ELAPSED, 0L)
        return until > 0L &&
            prefs.getInt(KEY_BOOT_COUNT, -1) == bootCount(context) &&
            SystemClock.elapsedRealtime() < until
    }

    suspend fun unlock(context: Context) {
        val until = SystemClock.elapsedRealtime() + DURATION_MS
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putLong(KEY_UNTIL_ELAPSED, until)
            putInt(KEY_BOOT_COUNT, bootCount(context))
            // Unlocking again overrides an earlier lock request
            remove(KEY_APP_LOCK_REQUESTED)
        }
        scheduleRelock(context, until)
        PinnedWidget().updateAll(context)
    }

    /** Ends the unlock: time is up or the screen turned off. The app keeps its own lock state. */
    suspend fun lock(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_UNTIL_ELAPSED)) return
        endUnlock(context) {}
    }

    /** The widget's lock button: locks the widget and the app's archive at once. */
    suspend fun lockAll(context: Context) {
        endUnlock(context) { putBoolean(KEY_APP_LOCK_REQUESTED, true) }
    }

    /** True once after [lockAll]: the app must show its lock screen again. */
    fun consumeAppLockRequest(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_APP_LOCK_REQUESTED, false)) return false
        prefs.edit(commit = true) { remove(KEY_APP_LOCK_REQUESTED) }
        return true
    }

    private suspend fun endUnlock(context: Context, extra: SharedPreferences.Editor.() -> Unit) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            remove(KEY_UNTIL_ELAPSED)
            remove(KEY_BOOT_COUNT)
            extra()
        }
        context.getSystemService(AlarmManager::class.java).cancel(relockIntent(context))
        PinnedWidget().updateAll(context)
    }

    /** Emits on start and on every change of the unlock state, for the widget's live content. */
    fun changes(context: Context): Flow<Unit> = callbackFlow {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Kept in a val: the preferences hold their listeners weakly
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun bootCount(context: Context): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    // Not a wakeup alarm: with the screen off nobody sees the widget, and turning it off already
    // locks it again while the app's process is alive (PaperclipApplication)
    private fun scheduleRelock(context: Context, atElapsed: Long) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val intent = relockIntent(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExact(AlarmManager.ELAPSED_REALTIME, atElapsed, intent)
        } else {
            alarmManager.setWindow(AlarmManager.ELAPSED_REALTIME, atElapsed, 30_000L, intent)
        }
    }

    private fun relockIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, WidgetRelockReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/** Ends the widget unlock: its time is up, or the screen turned off. */
class WidgetRelockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                WidgetUnlock.lock(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
