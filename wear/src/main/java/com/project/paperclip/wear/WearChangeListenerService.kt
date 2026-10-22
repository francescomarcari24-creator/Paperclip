package com.project.paperclip.wear

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * The phone reports that its archive changed (`WatchNotifier` in the phone app): the watch face
 * complications and the "Elenco" tile fetch their data again.
 */
class WearChangeListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            PATH_CHANGED -> {
                GlanceComplications.requestUpdate(this)
                ChecklistTileService.requestUpdate(this)
            }
            // The sync with the phone's devices asked from the settings is over: shown even if
            // the app was left meanwhile
            PATH_SYNC_RESULT -> {
                val message = String(messageEvent.data)
                DeviceSync.results.tryEmit(message)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private companion object {
        const val PATH_CHANGED = "/paperclip/changed"
        const val PATH_SYNC_RESULT = "/paperclip/syncresult"
    }
}
