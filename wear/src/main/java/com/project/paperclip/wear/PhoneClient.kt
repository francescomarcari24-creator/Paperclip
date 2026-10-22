package com.project.paperclip.wear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One archive item as the phone describes it in the feed. */
data class WearItem(
    val id: Long,
    val title: String,
    val type: String,
    val snippet: String?,
    val pinned: Boolean,
    /** A link not opened yet: "Da leggere". */
    val unread: Boolean = false
)

/** A phone folder for the feed filter, [depth] 0 at the top level. */
data class WearFolder(val id: Long, val name: String, val depth: Int)

data class WearTag(val id: Long, val name: String)

/** What the feed shows: everything, or one of the phone feed's filters. */
sealed interface FeedFilter {
    val label: String
    data object All : FeedFilter { override val label = "Tutti" }
    data object Pinned : FeedFilter { override val label = "Fissati" }
    data object Unread : FeedFilter { override val label = "Da leggere" }
    /** Its subfolders included, as on the phone. */
    data class InFolder(val id: Long, override val label: String) : FeedFilter
    data class WithTag(val id: Long, override val label: String) : FeedFilter
}

data class WearCheck(val id: String, val text: String, val checked: Boolean)

/** One item as the detail screen shows it. */
data class WearItemDetail(
    val id: Long,
    val title: String,
    val type: String,
    val description: String?,
    val checklist: List<WearCheck>,
    val pinned: Boolean,
    val createdAt: Long,
    /** Time of day in minutes, null when no reminder is set; days as a Monday-first bitmask. */
    val reminderMinutes: Int?,
    val reminderDays: Int,
    /** Length of an audio item, when known. */
    val audioDurationMs: Long?,
    /** A link's site ("example.com"). */
    val site: String? = null,
    /** A link not opened yet. */
    val unread: Boolean = false,
    /** A link whose article the phone keeps offline, and can read aloud. */
    val hasArticle: Boolean = false,
    /** An audio item's transcription, made on the phone. */
    val transcript: String? = null
)

/** What the watch face complications show; see `WearSyncService.glance` on the phone. */
sealed interface GlanceResult {
    data class Data(val checklist: GlanceChecklist?, val reminder: GlanceReminder?) : GlanceResult
    data object Locked : GlanceResult
    /** No phone or no answer: the complication keeps showing nothing. */
    data object Unavailable : GlanceResult
}

/** The checklist on top of the feed (pinned first) and how many of its entries are done. */
data class GlanceChecklist(val id: Long, val title: String, val done: Int, val total: Int)

/** The next reminder to fire, [at] in epoch milliseconds. */
data class GlanceReminder(val id: Long, val title: String, val at: Long)

/** The phone syncing with its paired devices, asked from the watch's settings. */
sealed interface DeviceSync {
    /** Running on the phone: its message comes as a `/paperclip/syncresult` message (WearChangeListenerService). */
    data object Started : DeviceSync
    data class Done(val message: String) : DeviceSync

    companion object {
        /** Outcomes of started syncs, as the phone reports them. */
        val results = MutableSharedFlow<String>(extraBufferCapacity = 1)
    }
}

sealed interface FeedResult {
    /** [folders] and [tags]: what the feed can be filtered by; empty for search results. */
    data class Items(
        val items: List<WearItem>,
        val phoneName: String,
        val folders: List<WearFolder> = emptyList(),
        val tags: List<WearTag> = emptyList()
    ) : FeedResult
    /** The archive is behind the app's PIN: the watch shows nothing of it. */
    data object Locked : FeedResult
    data object NoPhone : FeedResult
    data class Error(val message: String) : FeedResult
}

/**
 * Asks the phone app for data over the Wear Data Layer (request/response messages). The phone
 * owns the archive; protocol paths and JSON fields mirror `WearSyncService` in the phone app.
 */
class PhoneClient(context: Context) {

    private val appContext = context.applicationContext

    private val capabilityClient = Wearable.getCapabilityClient(context)
    private val messageClient = Wearable.getMessageClient(context)

    /** Phone found by the last lookup: reused, since each lookup is a round trip over Bluetooth. */
    @Volatile private var cachedPhone: Node? = null

    /** The connected phone running Paperclip, or null. */
    suspend fun findPhone(): Node? {
        cachedPhone?.let { return it }
        val capability = capabilityClient
            .getCapability(PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
            .await()
        // Prefer the directly connected phone over a cloud relay
        return (capability.nodes.firstOrNull { it.isNearby } ?: capability.nodes.firstOrNull())
            .also { cachedPhone = it }
    }

    suspend fun loadFeed(filter: FeedFilter = FeedFilter.All): FeedResult = loadItems(
        PATH_FEED,
        JSONObject().apply {
            when (filter) {
                FeedFilter.All -> {}
                FeedFilter.Pinned -> put("pinned", true)
                FeedFilter.Unread -> put("unread", true)
                is FeedFilter.InFolder -> put("folderId", filter.id)
                is FeedFilter.WithTag -> put("tagId", filter.id)
            }
        }
    )

    /** The items the phone's own search finds for [query]: title, text, links and extracted text. */
    suspend fun search(query: String): FeedResult = loadItems(PATH_SEARCH, JSONObject().put("query", query))

    private suspend fun loadItems(path: String, body: JSONObject): FeedResult = try {
        val phone = findPhone() ?: return FeedResult.NoPhone
        val json = send(phone, path, body)
        if (json.optBoolean("locked")) {
            FeedResult.Locked
        } else {
            FeedResult.Items(
                items = json.getJSONArray("items").items(),
                phoneName = phone.displayName,
                folders = json.optJSONArray("folders").objects().map {
                    WearFolder(it.getLong("id"), it.getString("name"), it.optInt("depth"))
                },
                tags = json.optJSONArray("tags").objects().map { WearTag(it.getLong("id"), it.getString("name")) }
            )
        }
    } catch (e: Exception) {
        Log.w(TAG, "Feed request failed", e)
        FeedResult.Error(e.localizedMessage ?: "Errore di comunicazione con il telefono")
    }

    /**
     * Today's "Riscopri" picks on the phone. Empty when it's off there or nothing is left for
     * today; null if the phone is unreachable or locked.
     */
    suspend fun loadResurfaced(): List<WearItem>? = try {
        request(PATH_RESURFACE, JSONObject())
            ?.takeIf { !it.optBoolean("locked") }
            ?.let { json -> if (json.optBoolean("enabled")) json.getJSONArray("items").items() else emptyList() }
    } catch (e: Exception) {
        Log.w(TAG, "Resurface request failed", e)
        null
    }

    /**
     * Has the phone sync now with its paired devices (as its feed's sync button). On
     * [DeviceSync.Started] the outcome arrives later, through [DeviceSync.results].
     */
    suspend fun syncDevices(): DeviceSync {
        val json = request(PATH_SYNC_DEVICES, JSONObject()) ?: return DeviceSync.Done("Telefono non raggiungibile")
        return when {
            json.optBoolean("locked") -> DeviceSync.Done("Archivio protetto da PIN")
            json.optBoolean("started") -> DeviceSync.Started
            else -> DeviceSync.Done(json.optStringOrNull("message") ?: "Sincronizzazione non riuscita")
        }
    }

    /** The item for the detail screen, or null if it's gone, locked or the phone is unreachable. */
    suspend fun loadItem(id: Long): WearItemDetail? = try {
        val json = request(PATH_ITEM, JSONObject().put("id", id))
        if (json == null || !json.optBoolean("ok")) {
            null
        } else {
            val array = json.getJSONArray("checklist")
            WearItemDetail(
                id = json.getLong("id"),
                title = json.getString("title"),
                type = json.getString("type"),
                description = json.optStringOrNull("description"),
                checklist = (0 until array.length()).map { i ->
                    val check = array.getJSONObject(i)
                    WearCheck(check.getString("id"), check.getString("text"), check.getBoolean("checked"))
                },
                pinned = json.optBoolean("pinned"),
                createdAt = json.optLong("createdAt"),
                reminderMinutes = if (json.isNull("reminderMinutes")) null else json.getInt("reminderMinutes"),
                reminderDays = json.optInt("reminderDays"),
                audioDurationMs = if (json.isNull("audioDurationMs")) null else json.optLong("audioDurationMs"),
                site = json.optStringOrNull("site"),
                unread = json.optBoolean("unread"),
                hasArticle = json.optBoolean("hasArticle"),
                transcript = json.optStringOrNull("transcript")
            )
        }
    } catch (e: Exception) {
        Log.w(TAG, "Item request failed", e)
        null
    }

    suspend fun loadGlance(): GlanceResult {
        val json = request(PATH_GLANCE, JSONObject()) ?: return GlanceResult.Unavailable
        if (json.optBoolean("locked")) return GlanceResult.Locked
        return try {
            GlanceResult.Data(
                checklist = json.optJSONObject("checklist")?.let {
                    GlanceChecklist(it.getLong("id"), it.getString("title"), it.getInt("done"), it.getInt("total"))
                },
                reminder = json.optJSONObject("reminder")?.let {
                    GlanceReminder(it.getLong("id"), it.getString("title"), it.getLong("at"))
                }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Glance parse failed", e)
            GlanceResult.Unavailable
        }
    }

    /**
     * Downloads an audio item from the phone to play it here. Returns the file, or null if the
     * phone is unreachable or doesn't share it (locked archive, item gone).
     */
    suspend fun fetchAudio(itemId: Long): File? {
        val channelClient = Wearable.getChannelClient(appContext)
        val target = File(appContext.cacheDir, "$PLAYBACK_PREFIX$itemId.m4a")
        // Only the last one played is kept
        appContext.cacheDir.listFiles { file -> file.name.startsWith(PLAYBACK_PREFIX) }?.forEach { it.delete() }
        return try {
            val phone = findPhone() ?: return null
            val trusted = if (WearTrust.isTrusted(appContext)) AUDIO_TRUSTED_SEGMENT else ""
            val channel = channelClient.openChannel(phone.id, "$PATH_PLAY_PREFIX$trusted$itemId").await()
            val received = CompletableDeferred<Boolean>()
            val callback = object : ChannelClient.ChannelCallback() {
                override fun onInputClosed(channel: ChannelClient.Channel, closeReason: Int, appSpecificErrorCode: Int) {
                    received.complete(closeReason == CLOSE_REASON_NORMAL)
                }
                override fun onChannelClosed(channel: ChannelClient.Channel, closeReason: Int, appSpecificErrorCode: Int) {
                    received.complete(closeReason == CLOSE_REASON_NORMAL)
                }
            }
            channelClient.registerChannelCallback(channel, callback).await()
            try {
                channelClient.receiveFile(channel, Uri.fromFile(target), false).await()
                val ok = withTimeoutOrNull(AUDIO_TIMEOUT_MS) { received.await() } == true
                // A refusal closes the channel with nothing written
                target.takeIf { ok && it.length() > 0 }
            } finally {
                channelClient.unregisterChannelCallback(channel, callback)
                channelClient.close(channel)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio download failed", e)
            cachedPhone = null
            null
        }.also { if (it == null) target.delete() }
    }

    /**
     * Downloads a photo item from the phone, already scaled down for the watch. Returns null if
     * the phone is unreachable or doesn't share it (locked archive, item gone).
     */
    suspend fun fetchImage(itemId: Long): Bitmap? {
        val channelClient = Wearable.getChannelClient(appContext)
        return try {
            val phone = findPhone() ?: return null
            val trusted = if (WearTrust.isTrusted(appContext)) AUDIO_TRUSTED_SEGMENT else ""
            val channel = channelClient.openChannel(phone.id, "$PATH_IMAGE_PREFIX$trusted$itemId").await()
            try {
                withTimeoutOrNull(AUDIO_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        // A refusal closes the channel with nothing written
                        val bytes = channelClient.getInputStream(channel).await().use { it.readBytes() }
                        if (bytes.isEmpty()) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                }
            } finally {
                channelClient.close(channel)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Image download failed", e)
            cachedPhone = null
            null
        }
    }

    /** Saves a new note or checklist in the phone's archive. Returns false if it couldn't be saved. */
    suspend fun addItem(type: String, title: String, text: String): Boolean =
        request(PATH_ADD, JSONObject().put("type", type).put("title", title).put("text", text))
            ?.optBoolean("ok") == true

    /**
     * Applies one change to an item on the phone, as the phone's own screens do. [op] and its
     * fields are those handled by `WearSyncService.update`. Returns false if it wasn't applied.
     */
    suspend fun update(id: Long, op: String, fields: JSONObject.() -> Unit = {}): Boolean =
        request(PATH_UPDATE, JSONObject().put("id", id).put("op", op).apply(fields))
            ?.optBoolean("ok") == true

    /**
     * Sends a recording to the phone, which saves it as an audio item. Too big for a message,
     * it travels on a channel; returns true once the whole file has been delivered.
     */
    suspend fun sendAudio(file: File): Boolean {
        val channelClient = Wearable.getChannelClient(appContext)
        return try {
            val phone = findPhone() ?: return false
            // A channel carries no body: the trust flag travels in the path
            val trusted = if (WearTrust.isTrusted(appContext)) AUDIO_TRUSTED_SEGMENT else ""
            val channel = channelClient.openChannel(phone.id, "$PATH_AUDIO_PREFIX$trusted${file.name}").await()
            val delivered = CompletableDeferred<Boolean>()
            val callback = object : ChannelClient.ChannelCallback() {
                override fun onOutputClosed(channel: ChannelClient.Channel, closeReason: Int, appSpecificErrorCode: Int) {
                    delivered.complete(closeReason == CLOSE_REASON_NORMAL)
                }
                override fun onChannelClosed(channel: ChannelClient.Channel, closeReason: Int, appSpecificErrorCode: Int) {
                    delivered.complete(closeReason == CLOSE_REASON_NORMAL)
                }
            }
            channelClient.registerChannelCallback(channel, callback).await()
            try {
                channelClient.sendFile(channel, Uri.fromFile(file)).await()
                withTimeoutOrNull(AUDIO_TIMEOUT_MS) { delivered.await() } == true
            } finally {
                channelClient.unregisterChannelCallback(channel, callback)
                channelClient.close(channel)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio transfer failed", e)
            cachedPhone = null
            false
        }
    }

    /** Sends a request to the phone; null if there's no phone or the exchange fails. */
    private suspend fun request(path: String, body: JSONObject): JSONObject? = try {
        findPhone()?.let { send(it, path, body) }
    } catch (e: Exception) {
        Log.w(TAG, "Request $path failed", e)
        null
    }

    private suspend fun send(phone: Node, path: String, body: JSONObject): JSONObject = try {
        // Lets the phone answer while its archive is PIN-locked (see WearTrust)
        body.put(FIELD_TRUSTED, WearTrust.isTrusted(appContext))
        JSONObject(String(messageClient.sendRequest(phone.id, path, body.toString().toByteArray()).await()))
    } catch (e: Exception) {
        // The phone may have disconnected or changed: look it up again next time
        cachedPhone = null
        throw e
    }

    companion object {
        /** Declared by the phone app in res/values/wear.xml. */
        const val PHONE_CAPABILITY = "paperclip_phone"
        const val PATH_FEED = "/paperclip/feed"
        const val PATH_ITEM = "/paperclip/item"
        const val PATH_ADD = "/paperclip/add"
        const val PATH_UPDATE = "/paperclip/update"
        const val PATH_GLANCE = "/paperclip/glance"
        const val PATH_SEARCH = "/paperclip/search"
        const val PATH_RESURFACE = "/paperclip/resurface"
        const val PATH_SYNC_DEVICES = "/paperclip/syncdevices"
        /** Channel path to play an audio item: the prefix, the trusted segment if any, its id. */
        const val PATH_PLAY_PREFIX = "/paperclip/play/"
        private const val PLAYBACK_PREFIX = "playback_"
        /** Channel path to show a photo item: the prefix, the trusted segment if any, its id. */
        const val PATH_IMAGE_PREFIX = "/paperclip/image/"
        /** Channel path of a recording: the prefix plus the file name, unique per recording. */
        const val PATH_AUDIO_PREFIX = "/paperclip/audio/"
        /** Path segment before the file name of a recording sent by a trusted watch. */
        const val AUDIO_TRUSTED_SEGMENT = "trusted/"
        /** Request field: the watch is unlocked, worn and has a screen lock (WearTrust). */
        const val FIELD_TRUSTED = "watchTrusted"
        private const val AUDIO_TIMEOUT_MS = 60_000L
        private const val TAG = "PhoneClient"
    }
}

private fun JSONObject.optStringOrNull(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/** Feed entries as the phone sends them (`WearSyncService.feedEntry`). */
private fun JSONArray.items(): List<WearItem> = objects().map { item ->
    WearItem(
        id = item.getLong("id"),
        title = item.getString("title"),
        type = item.getString("type"),
        snippet = item.optStringOrNull("snippet"),
        pinned = item.optBoolean("pinned"),
        unread = item.optBoolean("unread")
    )
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
