package com.project.paperclip.desktop

import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.lang.reflect.Type

/**
 * A value kept as a JSON file next to the archive: the PC's counterpart of the phone's small
 * DataStores (rules, feeds, link checks). Written beside the file and renamed, so a crash never
 * leaves half a file.
 */
class JsonStore<T : Any>(name: String, private val type: Type, private val default: () -> T) {
    private val file = File(DesktopStorage.dataDir, name)
    private val gson = Gson()
    private val _value = MutableStateFlow(load())
    val value: StateFlow<T> = _value.asStateFlow()

    private fun load(): T = runCatching { gson.fromJson<T>(file.readText(Charsets.UTF_8), type) }.getOrNull() ?: default()

    @Synchronized
    fun update(change: (T) -> T): T {
        val next = change(_value.value)
        val part = File(file.parentFile, file.name + ".part")
        part.writeText(gson.toJson(next), Charsets.UTF_8)
        if (file.exists()) file.delete()
        part.renameTo(file)
        _value.value = next
        return next
    }
}
