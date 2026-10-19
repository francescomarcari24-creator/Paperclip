package com.project.paperclip

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.project.paperclip.content.ContentIndexer
import com.project.paperclip.wear.WatchNotifier
import com.project.paperclip.security.WidgetRelockReceiver
import com.project.paperclip.widget.PaperclipWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class PaperclipApplication : Application() {

    /** Lives as long as the process: work that isn't tied to a screen. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Started with the process, whichever entry point woke it (app, share, watch, alarms)
        PaperclipWidgets.observeChanges(this, appScope)
        // Offline copies of links and searchable text of PDFs and photos, for new and changed items
        ContentIndexer.observeChanges(this, appScope)
        // Refreshes the watch face complications right after a change
        WatchNotifier.observeChanges(this, appScope)
        // An unlocked widget locks again with the screen. Only while this process lives: the
        // unlock's time limit covers the rest (WidgetUnlock)
        ContextCompat.registerReceiver(
            this,
            WidgetRelockReceiver(),
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }
}
