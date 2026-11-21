package com.project.paperclip.desktop.sync

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.InetAddress
import java.util.Base64
import java.util.UUID

/** This PC as the other devices see it: a stable id, kept next to the archive, and a readable name. */
class DeviceIdentity(dir: File) {
    val deviceId: String
    val deviceName: String

    init {
        val host = runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
            ?: System.getenv("COMPUTERNAME") ?: "PC"
        val file = File(dir, "device_id")
        val stored = runCatching { file.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
        // Like the phone (model + random suffix), with the computer name: no spaces, mDNS-friendly
        deviceId = stored ?: "${host.filter { it.isLetterOrDigit() || it == '-' }.take(30)}_${UUID.randomUUID().toString().take(6)}"
            .also { runCatching { file.writeText(it) } }
        deviceName = host
    }
}

/**
 * The user's devices paired with this PC (phone: `TrustedDevices`), in trusted_devices.json.
 * Each secret gives access to the whole archive, so on Windows it is encrypted with the user's
 * login (DPAPI): the file copied to another account or PC is useless.
 */
class TrustedDeviceStore(dir: File) {
    data class Device(val deviceId: String, val name: String, val secret: String, val pairedAt: Long)

    private data class Stored(val deviceId: String, val name: String, val protectedSecret: String, val pairedAt: Long)

    private val file = File(dir, "trusted_devices.json")
    private val gson = Gson()
    private val listType = object : TypeToken<List<Stored>>() {}.type
    private val _devices = MutableStateFlow(load())
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()

    fun byId(deviceId: String?): Device? = _devices.value.firstOrNull { it.deviceId == deviceId }

    @Synchronized
    fun add(device: Device) = save(_devices.value.filterNot { it.deviceId == device.deviceId } + device)

    @Synchronized
    fun remove(deviceId: String) = save(_devices.value.filterNot { it.deviceId == deviceId })

    @Synchronized
    fun rename(deviceId: String, name: String) {
        byId(deviceId)?.takeIf { it.name != name }?.let { add(it.copy(name = name)) }
    }

    private fun load(): List<Device> = runCatching {
        gson.fromJson<List<Stored>>(file.readText(), listType).orEmpty()
            .mapNotNull { s -> runCatching { Device(s.deviceId, s.name, unprotect(s.protectedSecret), s.pairedAt) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun save(list: List<Device>) {
        file.writeText(gson.toJson(list.map { Stored(it.deviceId, it.name, protect(it.secret), it.pairedAt) }))
        _devices.value = list
    }

    private val windows = System.getProperty("os.name").startsWith("Windows")

    private fun protect(secret: String): String =
        if (windows) "dpapi:" + Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(secret.toByteArray()))
        else "plain:$secret"

    private fun unprotect(value: String): String = when {
        value.startsWith("dpapi:") -> String(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(value.removePrefix("dpapi:"))))
        else -> value.removePrefix("plain:")
    }
}

/** Items deleted for good in the last [KEEP_DAYS] days (phone: `DeletedItems`), in deleted_items.json. */
class DeletedItemStore(dir: File) {
    private val file = File(dir, "deleted_items.json")
    private val gson = Gson()
    private val listType = object : TypeToken<List<DeletedItem>>() {}.type

    @Synchronized
    fun all(): List<DeletedItem> =
        runCatching { gson.fromJson<List<DeletedItem>>(file.readText(), listType) }.getOrNull().orEmpty()
            // From another device, a field may be missing whatever Kotlin says
            .filter { @Suppress("SENSELESS_COMPARISON") (it.title != null && it.itemType != null) }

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
        file.writeText(gson.toJson(kept))
    }

    companion object {
        const val KEEP_DAYS = 180
    }
}
