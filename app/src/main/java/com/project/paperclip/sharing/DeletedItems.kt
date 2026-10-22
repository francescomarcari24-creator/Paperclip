package com.project.paperclip.sharing

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType

/**
 * An item deleted for good: it travels with the sync (P2PSyncManager) so the other devices delete
 * it too instead of sending it back. Same JSON as the iOS app's.
 */
data class DeletedItem(
    val title: String,
    val createdAt: Long,
    val itemType: ItemType,
    val deletedAt: Long,
    /** Its folder on the device that deleted it: which shared folders it is sent to. */
    val folderId: Long? = null
) {
    val identity: ItemIdentity get() = ItemIdentity(title, createdAt, itemType)

    companion object {
        fun of(item: ArchiveItem, deletedAt: Long) = DeletedItem(item.title, item.createdAt, item.itemType, deletedAt, item.folderId)
    }
}

/** The items deleted for good in the last [KEEP_DAYS] days, kept on the device only. */
class DeletedItems private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("deleted_items", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<DeletedItem>>() {}.type

    @Synchronized
    fun all(): List<DeletedItem> =
        runCatching { gson.fromJson<List<DeletedItem>>(prefs.getString(KEY, null) ?: return emptyList(), listType) }
            .getOrNull().orEmpty()
            // From another device, a field may be missing whatever Kotlin says
            .filter { it.title != null && it.itemType != null }

    /** Adds [deleted], keeping the latest deletion of each item and dropping the expired ones. */
    @Synchronized
    fun record(deleted: List<DeletedItem>) {
        if (deleted.isEmpty()) return
        val cutoff = System.currentTimeMillis() - KEEP_DAYS * 24 * 60 * 60 * 1000L
        val kept = (all() + deleted)
            .groupBy { it.identity.key }
            .map { (_, entries) -> entries.maxBy { it.deletedAt } }
            .filter { it.deletedAt >= cutoff }
            .sortedBy { it.deletedAt }
        prefs.edit { putString(KEY, gson.toJson(kept)) }
    }

    companion object {
        private const val KEY = "items"
        const val KEEP_DAYS = 180

        @Volatile private var instance: DeletedItems? = null

        fun get(context: Context): DeletedItems =
            instance ?: synchronized(this) { instance ?: DeletedItems(context).also { instance = it } }
    }
}
