package com.project.paperclip

import android.app.Application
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
    }
}
