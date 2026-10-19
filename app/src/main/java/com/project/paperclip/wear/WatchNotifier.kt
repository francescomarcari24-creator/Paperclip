package com.project.paperclip.wear

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Wearable
import com.project.paperclip.data.local.PaperclipDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Tells the watch when the archive changes, so its watch face complications (a checklist's
 * progress, the next reminder) don't wait for their periodic refresh. Like the widgets, it
 * watches the one Room instance, so every writer is covered.
 */
object WatchNotifier {

    /** Message path; `WearChangeListenerService` in `:wear` listens for it. */
    const val PATH_CHANGED = "/paperclip/changed"

    @OptIn(FlowPreview::class)
    fun observeChanges(context: Context, scope: CoroutineScope) {
        val appContext = context.applicationContext
        scope.launch {
            PaperclipDatabase.getDatabase(appContext).invalidationTracker
                .createFlow("archive_items", emitInitialState = false)
                // A sync or a bulk action writes many rows in a burst: one message at the end
                .debounce(3000)
                .collect { notifyWatches(appContext) }
        }
    }

    private suspend fun notifyWatches(context: Context) = withContext(Dispatchers.IO) {
        // No watch, or one without the app: nothing to do, the message is just dropped
        runCatching {
            val nodes = Tasks.await(Wearable.getNodeClient(context).connectedNodes, TIMEOUT_S, TimeUnit.SECONDS)
            val messageClient = Wearable.getMessageClient(context)
            nodes.forEach { node ->
                Tasks.await(messageClient.sendMessage(node.id, PATH_CHANGED, ByteArray(0)), TIMEOUT_S, TimeUnit.SECONDS)
            }
        }
    }

    private const val TIMEOUT_S = 5L
}
