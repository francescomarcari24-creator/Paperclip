package com.project.paperclip.readaloud

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.project.paperclip.R
import com.project.paperclip.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps [ReadAloud] running with the app in the background or the screen off, with its controls
 * in a notification. Lives as long as there is a reading, paused or not.
 */
class ReadAloudService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Lettura ad alta voce", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Controlli della lettura ad alta voce di articoli e note"
                setShowBadge(false)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> ReadAloud.toggle()
            ACTION_NEXT -> ReadAloud.next()
            ACTION_PREVIOUS -> ReadAloud.previous()
            ACTION_STOP -> ReadAloud.stop()
        }
        val state = ReadAloud.state.value
        if (state == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Must be in the foreground within seconds of startForegroundService, whatever the action
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(state), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (!started) {
            started = true
            scope.launch {
                ReadAloud.state.collect { current ->
                    if (current == null) {
                        ServiceCompat.stopForeground(this@ReadAloudService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(current))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        ReadAloud.shutdown()
        super.onDestroy()
    }

    private fun notification(state: ReadAloud.State): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_ITEM_ID, state.itemId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(state.title.ifBlank { "Lettura ad alta voce" })
            .setContentText("${state.index + 1} di ${state.segments.size}" + if (state.playing) "" else " · in pausa")
            .setProgress(state.segments.size, state.index + 1, false)
            .setContentIntent(open)
            .setOngoing(state.playing)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setDeleteIntent(action(ACTION_STOP))
            .addAction(R.drawable.ic_action_previous, "Indietro", action(ACTION_PREVIOUS))
            .addAction(
                if (state.playing) R.drawable.ic_action_pause else R.drawable.ic_action_play,
                if (state.playing) "Pausa" else "Riprendi",
                action(ACTION_TOGGLE)
            )
            .addAction(R.drawable.ic_action_next, "Avanti", action(ACTION_NEXT))
            .addAction(R.drawable.ic_action_stop, "Stop", action(ACTION_STOP))
            .build()
    }

    private fun action(name: String): PendingIntent = PendingIntent.getService(
        this,
        name.hashCode(),
        Intent(this, ReadAloudService::class.java).setAction(name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        private const val CHANNEL_ID = "read_aloud"
        private const val NOTIFICATION_ID = 0x7EAD
        private const val ACTION_TOGGLE = "com.project.paperclip.readaloud.TOGGLE"
        private const val ACTION_NEXT = "com.project.paperclip.readaloud.NEXT"
        private const val ACTION_PREVIOUS = "com.project.paperclip.readaloud.PREVIOUS"
        private const val ACTION_STOP = "com.project.paperclip.readaloud.STOP"

        fun intent(context: Context) = Intent(context, ReadAloudService::class.java)
    }
}
