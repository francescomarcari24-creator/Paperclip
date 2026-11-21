package com.project.paperclip.desktop.ui

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser

/** Windows' own file dialogs. */
object FilePickers {
    fun open(title: String, multiple: Boolean = false, parent: Frame? = null): List<File> {
        val dialog = FileDialog(parent, title, FileDialog.LOAD)
        dialog.isMultipleMode = multiple
        dialog.isVisible = true
        return dialog.files.orEmpty().toList()
    }

    /** Where to save a file, suggested as [name]; [extension] is added when the user left it out. */
    fun save(title: String, name: String, extension: String, parent: Frame? = null): File? {
        val dialog = FileDialog(parent, title, FileDialog.SAVE)
        dialog.file = name
        dialog.isVisible = true
        val chosen = dialog.file ?: return null
        val file = File(dialog.directory, chosen)
        return if (file.name.endsWith(extension, ignoreCase = true)) file else File(file.parentFile, file.name + extension)
    }

    fun folder(title: String, start: File? = null): File? {
        val chooser = JFileChooser(start)
        chooser.dialogTitle = title
        chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        chooser.isAcceptAllFileFilterUsed = false
        return if (chooser.showDialog(null, "Scegli") == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }
}
