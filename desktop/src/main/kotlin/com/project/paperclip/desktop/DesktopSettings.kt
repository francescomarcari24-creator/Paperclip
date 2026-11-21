package com.project.paperclip.desktop

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Properties

/** Feed order, as on the phone (`SortOrder` in its UiPreferences). Pinned items stay on top. */
enum class SortOrder(val label: String) {
    NEWEST("Più recenti"),
    OLDEST("Meno recenti"),
    UPDATED("Modificati di recente"),
    TITLE("Titolo"),
    TYPE("Tipo")
}

/** The desktop's own preferences, in settings.properties next to the archive. */
object DesktopSettings {
    private val file get() = File(DesktopStorage.dataDir, "settings.properties")

    private val properties = Properties().apply {
        runCatching { file.takeIf { it.isFile }?.reader(Charsets.UTF_8)?.use { load(it) } }
    }

    private fun save() {
        runCatching { file.writer(Charsets.UTF_8).use { properties.store(it, "Paperclip") } }
    }

    private val _sortOrder = MutableStateFlow(
        properties.getProperty("sortOrder")?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() } ?: SortOrder.NEWEST
    )
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    fun setSortOrder(order: SortOrder) {
        _sortOrder.value = order
        properties.setProperty("sortOrder", order.name)
        save()
    }

    fun get(key: String): String? = properties.getProperty(key)

    fun set(key: String, value: String?) {
        if (value == null) properties.remove(key) else properties.setProperty(key, value)
        save()
    }
}
