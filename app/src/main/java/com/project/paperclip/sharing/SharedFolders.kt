package com.project.paperclip.sharing

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Folders shared with other people's phones over the local Wi-Fi (P2PSyncManager). A share is
 * the same folder on each side, whatever it is called there, identified by [Share.id]; each
 * partner has a secret agreed at the invitation, which signs every request between the two.
 *
 * Kept on the device only, outside backups: a restored archive doesn't bring someone else's
 * access with it.
 */
class SharedFolders private constructor(context: Context) {

    data class Partner(
        /** P2PSyncManager's device id of the other phone. */
        val deviceId: String,
        val name: String,
        /** Hex key for [sign]; never sent again after the invitation. */
        val secret: String,
        /** Null until the first sync: the invitation may not have been accepted yet. */
        val lastSyncAt: Long? = null
    )

    data class Share(val id: String, val folderId: Long, val partners: List<Partner>)

    private val prefs = context.applicationContext.getSharedPreferences("shared_folders", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<Share>>() {}.type

    private val _shares = MutableStateFlow(load())
    val shares: StateFlow<List<Share>> = _shares.asStateFlow()

    private fun load(): List<Share> =
        runCatching { gson.fromJson<List<Share>>(prefs.getString(KEY, null) ?: return emptyList(), listType) }.getOrNull().orEmpty()

    @Synchronized
    private fun update(transform: (List<Share>) -> List<Share>) {
        val updated = transform(_shares.value).filter { it.partners.isNotEmpty() }
        prefs.edit { putString(KEY, gson.toJson(updated)) }
        _shares.value = updated
    }

    fun byId(shareId: String): Share? = _shares.value.firstOrNull { it.id == shareId }

    fun forFolder(folderId: Long): Share? = _shares.value.firstOrNull { it.folderId == folderId }

    /** Every device some folder is shared with: other people, never trusted with the whole archive. */
    fun partnerIds(): Set<String> = _shares.value.flatMap { share -> share.partners.map { it.deviceId } }.toSet()

    /** Adds [partner] to the share of [folderId], creating it; the share id of the folder. */
    fun addPartner(folderId: Long, partner: Partner, shareId: String? = null): String {
        val id = forFolder(folderId)?.id ?: shareId ?: UUID.randomUUID().toString()
        update { shares ->
            val existing = shares.firstOrNull { it.id == id }
            val partners = existing?.partners.orEmpty().filterNot { it.deviceId == partner.deviceId } + partner
            shares.filterNot { it.id == id } + Share(id, folderId, partners)
        }
        return id
    }

    fun removePartner(shareId: String, deviceId: String) = update { shares ->
        shares.map { share -> if (share.id == shareId) share.copy(partners = share.partners.filterNot { it.deviceId == deviceId }) else share }
    }

    /** The partner's device now goes by [name] (as it announces itself on the network). */
    fun renamePartner(deviceId: String, name: String) {
        if (_shares.value.none { share -> share.partners.any { it.deviceId == deviceId && it.name != name } }) return
        update { shares ->
            shares.map { share -> share.copy(partners = share.partners.map { if (it.deviceId == deviceId) it.copy(name = name) else it }) }
        }
    }

    fun markSynced(shareId: String, deviceId: String) = update { shares ->
        shares.map { share ->
            if (share.id != shareId) share
            else share.copy(partners = share.partners.map { if (it.deviceId == deviceId) it.copy(lastSyncAt = System.currentTimeMillis()) else it })
        }
    }

    /** Drops shares whose folder no longer exists here. */
    fun removeMissingFolders(existingFolderIds: Set<Long>) {
        if (_shares.value.any { it.folderId !in existingFolderIds }) update { shares -> shares.filter { it.folderId in existingFolderIds } }
    }

    companion object {
        private const val KEY = "shares"

        @Volatile private var instance: SharedFolders? = null

        fun get(context: Context): SharedFolders =
            instance ?: synchronized(this) { instance ?: SharedFolders(context).also { instance = it } }

        fun newSecret(): String = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

        /** Signature of a request: HMAC-SHA256 of [message] with the partner's secret, as hex. */
        fun sign(secret: String, message: String): String {
            val key = secret.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
            return mac.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        }
    }
}
