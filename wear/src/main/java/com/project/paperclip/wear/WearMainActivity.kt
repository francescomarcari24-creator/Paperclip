package com.project.paperclip.wear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import com.project.paperclip.wear.ui.PaperclipWearApp
import kotlinx.coroutines.flow.MutableStateFlow

class WearMainActivity : ComponentActivity() {

    /** New item requested by the tile: "NOTE", "CHECKLIST" or "AUDIO". */
    private val pendingAdd = MutableStateFlow<String?>(null)

    /** Item to open, from a tapped watch face complication. */
    private val pendingOpenItem = MutableStateFlow<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val phoneClient = PhoneClient(applicationContext)
        val settings = WearSettings(applicationContext)
        // Not on recreation: the tile's request was already handled
        if (savedInstanceState == null) handleAddIntent(intent)
        setContent {
            PaperclipWearApp(
                phoneClient = phoneClient,
                settings = settings,
                pendingAdd = pendingAdd.collectAsState().value,
                onPendingAddHandled = { pendingAdd.value = null },
                pendingOpenItem = pendingOpenItem.collectAsState().value,
                onPendingOpenItemHandled = { pendingOpenItem.value = null }
            )
        }
    }

    // singleTask: a tile tap while the app is open arrives here instead of stacking a copy
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAddIntent(intent)
    }

    private fun handleAddIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_ADD)?.let {
            pendingAdd.value = it
            intent.removeExtra(EXTRA_ADD)
        }
        intent?.getLongExtra(EXTRA_OPEN_ITEM, 0L)?.takeIf { it != 0L }?.let {
            pendingOpenItem.value = it
            intent.removeExtra(EXTRA_OPEN_ITEM)
        }
    }

    companion object {
        const val EXTRA_ADD = "com.project.paperclip.wear.extra.ADD"
        /** From a complication: opens this item's detail. */
        const val EXTRA_OPEN_ITEM = "com.project.paperclip.wear.extra.OPEN_ITEM"
    }
}
