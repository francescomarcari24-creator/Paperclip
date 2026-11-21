package com.project.paperclip.desktop.ui

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.desktop.AppServices
import com.project.paperclip.desktop.backup.DesktopBackup
import com.project.paperclip.desktop.sharing.DesktopSharePackage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What writes files for the user (backups, packages to share, exports), from the menu, the
 * settings and the detail: asks where, runs in the background, tells how it went.
 */
class FileActions(private val services: AppServices, private val onMessage: (String) -> Unit) {

    private val _busy = MutableStateFlow(false)
    /** A file is being written: the window shows a progress bar. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private fun run(done: (File) -> String, target: File?, write: suspend (File) -> Unit) {
        target ?: return
        services.scope.launch {
            _busy.value = true
            runCatching { write(target) }
                .onSuccess { onMessage(done(target)) }
                .onFailure { onMessage("Non riuscito: ${it.message ?: it.javaClass.simpleName}") }
            _busy.value = false
        }
    }

    fun createBackup() = run(
        done = { "Backup salvato: ${it.name}" + if (com.project.paperclip.desktop.backup.BackupPassword.isSet()) " (protetto da password)" else "" },
        target = FilePickers.save("Crea un backup di Paperclip", DesktopBackup.defaultName(), ".paperclip")
    ) { services.backup.write(it) }

    fun shareItem(item: ArchiveItem) = run(
        done = { "Pronto da inviare: ${it.name}" },
        target = FilePickers.save("Condividi \"${item.title}\"", DesktopSharePackage.safeFileName(item.title) + DesktopSharePackage.EXTENSION, DesktopSharePackage.EXTENSION)
    ) { services.sharePackage.write(services.sharePackage.ofItems(listOf(item.id)), item.title, it) }

    fun shareFolder(folder: Folder) = run(
        done = { "Pronto da inviare: ${it.name} (gli elementi privati restano esclusi)" },
        target = FilePickers.save("Condividi la cartella \"${folder.name}\"", DesktopSharePackage.safeFileName(folder.name) + DesktopSharePackage.EXTENSION, DesktopSharePackage.EXTENSION)
    ) { services.sharePackage.write(services.sharePackage.ofFolder(folder.id), folder.name, it) }

    fun shareItems(itemIds: Set<Long>) = run(
        done = { "Pronto da inviare: ${it.name}" },
        target = FilePickers.save("Condividi ${itemIds.size} elementi", "Paperclip ${itemIds.size} elementi" + DesktopSharePackage.EXTENSION, DesktopSharePackage.EXTENSION)
    ) { services.sharePackage.write(services.sharePackage.ofItems(itemIds), "${itemIds.size} elementi", it) }

    private val day get() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    fun exportMarkdown() {
        var count = 0
        run(
            done = { "Esportati $count elementi in ${it.name}" },
            target = FilePickers.save("Esporta in Markdown (Obsidian)", "Paperclip Markdown $day.zip", ".zip")
        ) { count = services.exporter.exportMarkdown(it).exported }
    }

    fun exportBookmarks() {
        var count = 0
        run(
            done = { "Esportati $count link in ${it.name}" },
            target = FilePickers.save("Esporta i link come segnalibri", "Paperclip segnalibri $day.html", ".html")
        ) { count = services.exporter.exportBookmarks(it).exported }
    }

    fun exportHighlights() {
        var count = 0
        run(
            done = { "Esportate $count evidenziazioni in ${it.name}" },
            target = FilePickers.save("Esporta le evidenziazioni (Readwise)", "Paperclip evidenziazioni $day.csv", ".csv")
        ) { count = services.exporter.exportHighlightsCsv(it).exported }
    }
}
