package com.project.paperclip.wear

import com.google.android.gms.tasks.Task
import android.net.Uri
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.FolderTree
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.readaloud.ReadAloud
import com.project.paperclip.readaloud.ReadAloudText
import com.project.paperclip.reminder.ReminderScheduler
import com.project.paperclip.resurface.ResurfacePreferences
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.sharing.TrustedDevices
import com.project.paperclip.sync.AutoSync
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.ReaderMode
import com.project.paperclip.util.RichText
import com.project.paperclip.util.TextScanner
import androidx.core.net.toUri
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Answers the Wear OS app (module `:wear`, `PhoneClient`) over the Data Layer: the archive stays
 * on the phone, the watch reads the feed and single items and sends changes. Request paths and
 * JSON fields must match `PhoneClient`. Changes have the same side effects as in the phone UI
 * (`MainViewModel`): reminders are rescheduled, deleted items lose their files and alarms.
 */
class WearSyncService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository by lazy { ArchiveRepository(PaperclipDatabase.getDatabase(applicationContext)) }
    private val converters = Converters()

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray> {
        val result = TaskCompletionSource<ByteArray>()
        scope.launch {
            try {
                val body = if (request.isEmpty()) JSONObject() else JSONObject(String(request))
                val reply = if (!isAllowed(nodeId, body.optBoolean(FIELD_TRUSTED))) {
                    JSONObject().put("locked", true).put("ok", false)
                } else {
                    when (path) {
                        PATH_FEED -> feed(filter = body)
                        PATH_SEARCH -> body.optString("query").trim().let { query ->
                            if (query.isEmpty()) JSONObject().put("locked", false).put("items", JSONArray()) else feed(query)
                        }
                        PATH_ITEM -> item(body.getLong("id"))
                        PATH_ADD -> add(body)
                        PATH_UPDATE -> update(body)
                        PATH_GLANCE -> glance()
                        PATH_RESURFACE -> resurfaced()
                        PATH_SYNC_DEVICES -> syncDevices(nodeId)
                        else -> JSONObject().put("error", "unknown path")
                    }
                }
                result.setResult(reply.toString().toByteArray())
            } catch (e: Exception) {
                result.setException(e)
            }
        }
        return result.task
    }

    /**
     * A recording sent from the watch: too big for a message, it arrives on a channel. The file
     * is written into the media folder; the item is created once the whole file has arrived.
     */
    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path.startsWith(PATH_PLAY_PREFIX)) {
            sendRecording(channel)
            return
        }
        if (channel.path.startsWith(PATH_IMAGE_PREFIX)) {
            sendImage(channel)
            return
        }
        if (!channel.path.startsWith(PATH_AUDIO_PREFIX)) return
        val file = FileStorageManager(applicationContext).createAudioOutputFile()
        pendingAudio[channel.key()] = file
        Wearable.getChannelClient(applicationContext).receiveFile(channel, Uri.fromFile(file), false)
    }

    override fun onInputClosed(channel: ChannelClient.Channel, closeReason: Int, appSpecificErrorCode: Int) {
        val file = pendingAudio.remove(channel.key()) ?: return
        scope.launch {
            val storage = FileStorageManager(applicationContext)
            val duration = storage.audioDurationMs(file.absolutePath)
            val trusted = channel.path.removePrefix(PATH_AUDIO_PREFIX).startsWith(AUDIO_TRUSTED_SEGMENT)
            val locked = !isAllowed(channel.nodeId, trusted)
            if (closeReason != ChannelClient.ChannelCallback.CLOSE_REASON_NORMAL || duration == null || locked) {
                // Interrupted transfer, unreadable file, or the archive is locked: nothing is saved
                file.delete()
                return@launch
            }
            repository.saveItemWithTags(
                ArchiveItem(
                    title = "Audio dall'orologio · " + SimpleDateFormat("d MMM HH:mm", Locale.ITALIAN).format(Date()),
                    itemType = ItemType.AUDIO,
                    contentUrl = file.absolutePath,
                    audioDurationMs = duration
                ),
                emptyList()
            )
        }
    }

    private fun ChannelClient.Channel.key() = "$nodeId$path"

    /**
     * An audio item the watch wants to play: the file goes back on the channel the watch opened
     * ("/paperclip/play/[trusted/]<id>"). Closed empty when it may not be shared.
     */
    private fun sendRecording(channel: ChannelClient.Channel) {
        val channelClient = Wearable.getChannelClient(applicationContext)
        scope.launch {
            val request = channel.path.removePrefix(PATH_PLAY_PREFIX)
            val trusted = request.startsWith(AUDIO_TRUSTED_SEGMENT)
            val file = request.removePrefix(AUDIO_TRUSTED_SEGMENT).toLongOrNull()
                ?.takeIf { isAllowed(channel.nodeId, trusted) }
                ?.let { loadItem(it) }
                ?.takeIf { it.itemType == ItemType.AUDIO }
                ?.contentUrl
                ?.let { FileStorageManager.resolveMediaFile(applicationContext, it) }
            if (file == null) {
                channelClient.close(channel)
            } else {
                // The channel closes itself once the whole file is sent
                channelClient.sendFile(channel, Uri.fromFile(file))
            }
        }
    }

    /**
     * A photo the watch wants to show (channel "/paperclip/image/[trusted/]<id>"): sent as a JPEG
     * scaled down to the watch screen, a few tens of KB instead of the original megabytes.
     * Closed empty when it may not be shared.
     */
    private fun sendImage(channel: ChannelClient.Channel) {
        val channelClient = Wearable.getChannelClient(applicationContext)
        scope.launch {
            try {
                val request = channel.path.removePrefix(PATH_IMAGE_PREFIX)
                val trusted = request.startsWith(AUDIO_TRUSTED_SEGMENT)
                val file = request.removePrefix(AUDIO_TRUSTED_SEGMENT).toLongOrNull()
                    ?.takeIf { isAllowed(channel.nodeId, trusted) }
                    ?.let { loadItem(it) }
                    ?.takeIf { it.itemType == ItemType.PHOTO }
                    ?.contentUrl
                    ?.let { FileStorageManager.resolveMediaFile(applicationContext, it) }
                val bitmap = file?.let { TextScanner.loadBitmap(applicationContext, Uri.fromFile(it), WATCH_IMAGE_SIDE) }
                if (bitmap == null) {
                    channelClient.close(channel)
                    return@launch
                }
                val scale = WATCH_IMAGE_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height)
                val scaled = if (scale < 1f) {
                    Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
                } else bitmap
                val bytes = java.io.ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, WATCH_IMAGE_QUALITY, it) }.toByteArray()
                Tasks.await(channelClient.getOutputStream(channel)).use { it.write(bytes) }
            } catch (e: Exception) {
                Log.w(TAG, "Image for the watch failed", e)
                channelClient.close(channel)
            }
        }
    }

    /**
     * What the watch face shows (Complications in `:wear`): the checklist on top of the feed
     * (pinned first) with its progress, and the next reminder to fire.
     */
    private suspend fun glance(): JSONObject {
        val checklist = repository.getFilteredItemsFlow().first()
            .map { it.item }
            .firstOrNull { it.itemType == ItemType.CHECKLIST && !it.isPrivate }
        val now = System.currentTimeMillis()
        val reminder = repository.getItemsWithReminder().filterNot { it.isPrivate }
            .map { it to ReminderScheduler.nextTrigger(it.reminderMinutes!!, it.reminderDays, now) }
            .minByOrNull { it.second }
        return JSONObject()
            .put("locked", false)
            .put("checklist", checklist?.let { item ->
                val entries = converters.toChecklistItems(item.checklistJson)
                JSONObject()
                    .put("id", item.id)
                    .put("title", item.title)
                    .put("done", entries.count { it.isChecked })
                    .put("total", entries.size)
            } ?: JSONObject.NULL)
            .put("reminder", reminder?.let { (item, at) ->
                JSONObject().put("id", item.id).put("title", item.title).put("at", at)
            } ?: JSONObject.NULL)
    }

    /**
     * With the PIN lock on, the archive is shared only with a watch that vouches for its wearer
     * ([trusted]: unlocked, worn, with a screen lock; see `WearTrust` in `:wear`) and is
     * connected nearby, not relayed through the cloud from wherever it is. The watch is our own
     * app: the Data Layer only connects apps signed with the same key.
     */
    private suspend fun isAllowed(nodeId: String, trusted: Boolean): Boolean {
        if (!SecurityPreferences(applicationContext).isLockEnabledFlow.first()) return true
        if (!trusted) return false
        // Blocking wait: always called from [scope], on the IO dispatcher
        return try {
            Tasks.await(Wearable.getNodeClient(applicationContext).connectedNodes, NODES_TIMEOUT_S, TimeUnit.SECONDS)
                .any { it.id == nodeId && it.isNearby }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * The feed, or with [query] the items the phone's own search finds (title, text, links,
     * extracted text). [filter], from the watch's filter screen: "pinned", "unread", "folderId"
     * (subfolders included, as on the phone) or "tagId". The feed also lists the folders and tags
     * to filter by.
     */
    private suspend fun feed(query: String? = null, filter: JSONObject? = null): JSONObject {
        val folders = repository.getAllFoldersFlow().first()
        val tree = FolderTree(folders)
        val folderIds = filter?.optLong("folderId", 0L)?.takeIf { id -> id != 0L && folders.any { it.id == id } }
            ?.let { tree.withDescendants(it) }
            .orEmpty()
        val tagIds = filter?.optLong("tagId", 0L)?.takeIf { it != 0L }?.let { setOf(it) }.orEmpty()
        val pinnedOnly = filter?.optBoolean("pinned") == true
        val unreadOnly = filter?.optBoolean("unread") == true
        val items = JSONArray()
        // Same order as the phone feed: pinned first, newest first; archived items excluded
        repository.getFilteredItemsFlow(folderIds = folderIds, query = query, tagIds = tagIds).first()
            .map { it.item }
            .filter { it.itemType !in PHONE_ONLY_TYPES && !it.isPrivate }
            .filter { (!pinnedOnly || it.isPinned) && (!unreadOnly || it.isUnread) }
            .sortedByDescending { it.isPinned }
            .take(MAX_FEED_ITEMS)
            .forEach { items.put(feedEntry(it)) }
        val result = JSONObject().put("locked", false).put("items", items)
        if (query == null) {
            result.put("folders", JSONArray().apply {
                tree.entries.forEach { (folder, depth) -> put(JSONObject().put("id", folder.id).put("name", folder.name).put("depth", depth)) }
            })
            result.put("tags", JSONArray().apply {
                repository.getAllTagsFlow().first().sortedBy { it.name.lowercase() }
                    .forEach { put(JSONObject().put("id", it.id).put("name", it.name)) }
            })
        }
        return result
    }

    private fun feedEntry(item: ArchiveItem): JSONObject = JSONObject()
        .put("id", item.id)
        .put("title", item.title)
        .put("type", item.itemType.name)
        .put("snippet", snippet(item))
        .put("pinned", item.isPinned)
        .put("unread", item.isUnread)

    /**
     * Today's "Riscopri" picks still to look at, as the phone feed shows them; only those the
     * watch can open. Makes today's picks first if the phone hasn't yet.
     */
    private suspend fun resurfaced(): JSONObject {
        val preferences = ResurfacePreferences(applicationContext)
        val settings = preferences.settingsFlow.first()
        val result = JSONObject().put("locked", false).put("enabled", settings.enabled)
        if (!settings.enabled) return result.put("items", JSONArray())
        val items = repository.getActiveItemsFlow().first()
        preferences.ensureToday(settings, items)
        val byId = items.associateBy { it.id }
        val picks = preferences.dayFlow.first().visibleIds
            .mapNotNull { byId[it] }
            .filter { !it.isPrivate && it.itemType !in PHONE_ONLY_TYPES }
        return result.put("items", JSONArray().apply { picks.forEach { put(feedEntry(it)) } })
    }

    /**
     * Syncs now with the phone's paired devices in reach, as the feed's sync button does
     * (AutoSync.syncNow). It takes longer than the system keeps this service bound for a
     * request, so the answer only says it started; the message the phone would show goes to the
     * watch [nodeId] afterwards ([PATH_SYNC_RESULT]).
     */
    private fun syncDevices(nodeId: String): JSONObject {
        if (TrustedDevices.get(applicationContext).devices.value.isEmpty()) {
            return JSONObject().put("ok", false).put("message", "Nessun dispositivo associato: associalo dall'app del telefono")
        }
        val context = applicationContext
        processScope.launch {
            val message = try {
                AutoSync.syncNow(context)
            } catch (e: Exception) {
                Log.w(TAG, "Device sync for the watch failed", e)
                "Sincronizzazione non riuscita"
            }
            runCatching {
                Tasks.await(Wearable.getMessageClient(context).sendMessage(nodeId, PATH_SYNC_RESULT, message.toByteArray()))
            }.onFailure { Log.w(TAG, "Sync result not delivered to the watch", it) }
        }
        return JSONObject().put("ok", true).put("started", true)
    }

    /** Everything the watch's detail screen shows. */
    private suspend fun item(id: Long): JSONObject {
        val item = loadItem(id) ?: return JSONObject().put("ok", false).put("error", "not found")
        val checklist = JSONArray()
        converters.toChecklistItems(item.checklistJson).forEach {
            checklist.put(JSONObject().put("id", it.id).put("text", it.text).put("checked", it.isChecked))
        }
        // The offline copy of a link, the transcription of an audio item
        val content = if (item.itemType == ItemType.LINK || item.itemType == ItemType.AUDIO) {
            repository.getItemContentFlow(item.id).first()
        } else null
        return JSONObject()
            .put("site", if (item.itemType == ItemType.LINK) item.contentUrl?.let { url -> runCatching { url.toUri().host?.removePrefix("www.") }.getOrNull() } else null)
            .put("unread", item.isUnread)
            .put("hasArticle", item.itemType == ItemType.LINK && content?.articleJson != null)
            .put("transcript", if (item.itemType == ItemType.AUDIO) content?.text?.takeIf { it.isNotBlank() } else null)
            .put("ok", true)
            .put("id", item.id)
            .put("title", item.title)
            .put("type", item.itemType.name)
            .put("description", item.description)
            .put("checklist", checklist)
            .put("pinned", item.isPinned)
            .put("createdAt", item.createdAt)
            .put("reminderMinutes", item.reminderMinutes ?: JSONObject.NULL)
            .put("reminderDays", item.reminderDays)
            .put("audioDurationMs", item.audioDurationMs ?: JSONObject.NULL)
    }

    private suspend fun add(body: JSONObject): JSONObject {
        val type = if (body.optString("type") == "CHECKLIST") ItemType.CHECKLIST else ItemType.NOTE
        val text = body.optString("text").trim()
        if (text.isEmpty()) return JSONObject().put("ok", false)
        val item = ArchiveItem(
            title = body.optString("title").ifBlank { if (type == ItemType.CHECKLIST) "Checklist" else "Nota" },
            itemType = type,
            description = if (type == ItemType.NOTE) text else null,
            checklistJson = if (type == ItemType.CHECKLIST) {
                converters.fromChecklistItems(listOf(ChecklistItem(text = text)))
            } else null
        )
        val id = repository.saveItemWithTags(item, emptyList())
        return JSONObject().put("ok", true).put("id", id)
    }

    /** One change from the watch's detail screen, named by "op". */
    private suspend fun update(body: JSONObject): JSONObject {
        val item = loadItem(body.getLong("id")) ?: return JSONObject().put("ok", false)
        when (body.getString("op")) {
            "pin" -> repository.updateItem(item.copy(isPinned = body.getBoolean("pinned")))
            "archive" -> repository.updateItem(item.copy(isArchived = true))
            "title" -> body.optString("title").trim().takeIf { it.isNotEmpty() }?.let {
                repository.updateItem(item.copy(title = it))
            }
            "description" -> repository.updateItem(item.copy(description = body.optString("description").trim().ifEmpty { null }))
            "check" -> {
                val checkId = body.getString("checkId")
                val checked = body.getBoolean("checked")
                val list = converters.toChecklistItems(item.checklistJson).map {
                    if (it.id == checkId) it.copy(isChecked = checked) else it
                }
                repository.updateItem(item.copy(checklistJson = converters.fromChecklistItems(list)))
            }
            "addCheck" -> body.optString("text").trim().takeIf { it.isNotEmpty() }?.let { text ->
                val list = converters.toChecklistItems(item.checklistJson) + ChecklistItem(text = text)
                repository.updateItem(item.copy(checklistJson = converters.fromChecklistItems(list)))
            }
            "reminder" -> {
                val minutes = if (body.isNull("minutes")) null else body.getInt("minutes")
                val updated = item.copy(
                    reminderMinutes = minutes,
                    reminderDays = if (minutes == null) 0 else body.optInt("days")
                )
                repository.updateItem(updated)
                ReminderScheduler(applicationContext).schedule(updated)
            }
            // The phone speaks it, as from its own detail screen: a link's offline copy, a note's text
            "readAloud" -> {
                val segments = if (item.itemType == ItemType.LINK) {
                    val article = ReaderMode.fromJson(repository.getItemContentFlow(item.id).first()?.articleJson)
                        ?: return JSONObject().put("ok", false).put("error", "empty")
                    // As the reader shows it, so the reader marks the block being read if opened
                    ReadAloudText.fromArticle(ReaderMode.scriptFree(article, item.contentUrl ?: "about:blank"))
                } else {
                    val text = if (item.itemType == ItemType.CHECKLIST) {
                        converters.toChecklistItems(item.checklistJson).joinToString("\n") { it.text }
                    } else item.description?.let(RichText::strip)
                    ReadAloudText.fromNote(item.title, text)
                }
                if (segments.isEmpty()) return JSONObject().put("ok", false).put("error", "empty")
                withContext(Dispatchers.Main) { ReadAloud.start(applicationContext, item.id, item.title, segments) }
            }
            // "Da leggere" or not, as the phone's "Segna come letto"
            "read" -> repository.updateItem(item.copy(readAt = if (body.getBoolean("read")) System.currentTimeMillis() else null))
            // Put away from today's "Riscopri", as from the phone feed
            "resurfaceDismiss" -> ResurfacePreferences(applicationContext).dismiss(item.id)
            "readAloudStop" -> withContext(Dispatchers.Main) { ReadAloud.stop() }
            // To the trash, as on the phone: its files stay until it is deleted for good
            "delete" -> {
                repository.setItemsTrashed(listOf(item.id), trashed = true)
                ReminderScheduler(applicationContext).cancel(item.id)
            }
            else -> return JSONObject().put("ok", false).put("error", "unknown op")
        }
        return JSONObject().put("ok", true)
    }

    /** The item if the watch may see it: phone-only types, trashed and private items are refused here too. */
    private suspend fun loadItem(id: Long): ArchiveItem? =
        repository.getItemWithDetailsById(id)?.item?.takeIf { it.itemType !in PHONE_ONLY_TYPES && it.deletedAt == null && !it.isPrivate }

    /** A short text the watch can show under the title. */
    private fun snippet(item: ArchiveItem): String? = when (item.itemType) {
        ItemType.CHECKLIST -> converters.toChecklistItems(item.checklistJson).let { list ->
            if (list.isEmpty()) null else "${list.count { it.isChecked }} di ${list.size} completati"
        }
        // A link without a description: at least its site
        ItemType.LINK -> item.description?.let(RichText::strip)?.takeIf { it.isNotBlank() }
            ?: item.contentUrl?.let { url -> runCatching { url.toUri().host?.removePrefix("www.") }.getOrNull() }
        else -> item.description?.let(RichText::strip)
    }?.take(MAX_SNIPPET_LENGTH)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val PATH_FEED = "/paperclip/feed"
        const val PATH_ITEM = "/paperclip/item"
        const val PATH_ADD = "/paperclip/add"
        const val PATH_UPDATE = "/paperclip/update"
        /** Search by "query": answers like the feed, with the matching items. */
        const val PATH_SEARCH = "/paperclip/search"
        /** Summary for the watch face complications. */
        const val PATH_GLANCE = "/paperclip/glance"
        /** Today's "Riscopri" picks. */
        const val PATH_RESURFACE = "/paperclip/resurface"
        /** Sync with the phone's paired devices, as its feed's sync button. */
        const val PATH_SYNC_DEVICES = "/paperclip/syncdevices"
        /** Message to the watch once that sync is over: the text to show. */
        const val PATH_SYNC_RESULT = "/paperclip/syncresult"
        /** For work that outlives the service, destroyed soon after a request is answered. */
        val processScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        /** Channel opened by the watch to play an audio item: the prefix plus [trusted/]<id>. */
        const val PATH_PLAY_PREFIX = "/paperclip/play/"
        /** Channel opened by the watch to show a photo: the prefix plus [trusted/]<id>. */
        const val PATH_IMAGE_PREFIX = "/paperclip/image/"
        /** Longest side of a photo sent to the watch: about twice a watch screen, for zooming. */
        const val WATCH_IMAGE_SIDE = 900
        const val WATCH_IMAGE_QUALITY = 85
        const val TAG = "WearSyncService"
        /** Channel path of a recording: the prefix plus a unique id from the watch. */
        const val PATH_AUDIO_PREFIX = "/paperclip/audio/"
        /** Path segment before the file name of a recording sent by a trusted watch. */
        const val AUDIO_TRUSTED_SEGMENT = "trusted/"
        /** Request field: the watch is unlocked, worn and has a screen lock. */
        const val FIELD_TRUSTED = "watchTrusted"
        private const val NODES_TIMEOUT_S = 5L
        /** Recordings being received, by channel; the service may get a new instance per event. */
        val pendingAudio = java.util.concurrent.ConcurrentHashMap<String, java.io.File>()
        const val MAX_FEED_ITEMS = 30
        const val MAX_SNIPPET_LENGTH = 140
        /**
         * Never sent to the watch: they need the phone's screen and apps to be used. Links do go,
         * for "Da leggere": the watch shows their site and reads their offline copy on the phone.
         */
        val PHONE_ONLY_TYPES = setOf(ItemType.VIDEO, ItemType.PDF, ItemType.DRAWING)
    }
}
