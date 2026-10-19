package com.project.paperclip.wear

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * The phone reports that its archive changed (`WatchNotifier` in the phone app): the watch face
 * complications fetch their data again.
 */
class WearChangeListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == PATH_CHANGED) GlanceComplications.requestUpdate(this)
    }

    private companion object {
        const val PATH_CHANGED = "/paperclip/changed"
    }
}
