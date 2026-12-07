package com.project.paperclip.ui.viewmodel

import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.reminder.ReminderScheduler
import com.project.paperclip.ui.drawing.DrawingState
import com.project.paperclip.util.AudioPlayerManager
import com.project.paperclip.util.AudioRecorderManager
import com.project.paperclip.util.FileStorageManager
import com.project.paperclip.util.LinkPreviewFetcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AddEditViewModel(
    private val repository: ArchiveRepository,
    private val fileStorageManager: FileStorageManager,
    val audioRecorderManager: AudioRecorderManager,
    val audioPlayerManager: AudioPlayerManager,
    private val reminderScheduler: ReminderScheduler
) : ViewModel() {

    val title = MutableStateFlow("")
    val description = MutableStateFlow("")
    val itemType = MutableStateFlow(ItemType.NOTE)
    val contentUrl = MutableStateFlow<String?>(null)
    val previewImageUrl = MutableStateFlow<String?>(null)
    val selectedFolderId = MutableStateFlow<Long?>(null)
    val selectedTagIds = MutableStateFlow<List<Long>>(emptyList())
    val checklistItems = MutableStateFlow<List<ChecklistItem>>(emptyList())
    val audioDurationMs = MutableStateFlow<Long?>(null)
    /** Behind the screen lock even in the unlocked app (`PrivateItems`). */
    val isPrivate = MutableStateFlow(false)
    /** Time of day of the reminder (null: none) and its weekdays, as on [ArchiveItem]; scheduled on save. */
    val reminderMinutes = MutableStateFlow<Int?>(null)
    val reminderDays = MutableStateFlow(0)

    /** Strokes of the drawing editor, kept here so they survive rotation. */
    val drawingState = DrawingState()

    val isLoading = MutableStateFlow(false)
    val isSaving = MutableStateFlow(false)

    /** An already saved link to the same page: saving stops to ask whether to keep both. */
    val duplicateLink = MutableStateFlow<ArchiveItem?>(null)

    /** The item being edited, so saving keeps fields this screen doesn't show (createdAt, pin, archive). */
    private var originalItem: ArchiveItem? = null
    private var linkPreviewJob: Job? = null

    fun resetState() {
        discardDrawingDraft()
        drawingState.reset()
        title.value = ""
        description.value = ""
        itemType.value = ItemType.NOTE
        contentUrl.value = null
        previewImageUrl.value = null
        selectedFolderId.value = null
        selectedTagIds.value = emptyList()
        checklistItems.value = emptyList()
        audioDurationMs.value = null
        isPrivate.value = false
        reminderMinutes.value = null
        reminderDays.value = 0
        isLoading.value = false
        isSaving.value = false
        duplicateLink.value = null
        originalItem = null
        linkPreviewJob?.cancel()
        audioRecorderManager.cancelRecording()
    }

    fun loadItem(itemId: Long) {
        resetState()
        if (itemId <= 0) return
        viewModelScope.launch {
            val itemWithDetails = repository.getItemWithDetailsById(itemId) ?: return@launch
            val item = itemWithDetails.item
            originalItem = item

            title.value = item.title
            description.value = item.description ?: ""
            itemType.value = item.itemType
            contentUrl.value = item.contentUrl
            previewImageUrl.value = item.previewImageUrl
            selectedFolderId.value = item.folderId
            selectedTagIds.value = itemWithDetails.tags.map { it.id }
            audioDurationMs.value = item.audioDurationMs
            isPrivate.value = item.isPrivate
            reminderMinutes.value = item.reminderMinutes
            reminderDays.value = item.reminderDays
            checklistItems.value = Converters().toChecklistItems(item.checklistJson)
        }
    }

    fun onUrlInputChanged(url: String) {
        contentUrl.value = url
        if (itemType.value != ItemType.LINK) return

        // Debounce: fetch the preview once the user pauses typing, not on every keystroke
        linkPreviewJob?.cancel()
        if (url.isBlank()) return
        linkPreviewJob = viewModelScope.launch {
            delay(LINK_PREVIEW_DEBOUNCE_MS)
            isLoading.value = true
            try {
                val metadata = LinkPreviewFetcher.fetchMetadata(LinkPreviewFetcher.extractUrl(url) ?: url)
                if (title.value.isBlank()) title.value = metadata.title
                if (description.value.isBlank()) description.value = metadata.description ?: ""
                previewImageUrl.value = metadata.imageUrl
                // Only normalize the URL if the user hasn't kept typing meanwhile
                if (contentUrl.value == url) contentUrl.value = metadata.url
            } finally {
                isLoading.value = false
            }
        }
    }

    fun onMediaSelected(uri: Uri, type: ItemType) {
        itemType.value = type
        viewModelScope.launch {
            isLoading.value = true
            // A document's file name is usually a better title than the generic default
            if (type == ItemType.PDF && title.value.isBlank()) {
                fileStorageManager.getDisplayName(uri)?.let { title.value = it.substringBeforeLast('.') }
            }
            contentUrl.value = fileStorageManager.saveUriToPrivateStorage(uri)
            isLoading.value = false
        }
    }

    /** A PDF from the document scanner: named after the time of the scan unless titled already. */
    fun onDocumentScanned(uri: Uri) {
        if (title.value.isBlank()) {
            title.value = "Scansione · " + SimpleDateFormat("d MMM yyyy HH:mm", Locale.ITALIAN).format(Date())
        }
        // A previously scanned or chosen file not yet saved with the item is replaced
        if (contentUrl.value != originalItem?.contentUrl) fileStorageManager.deleteFile(contentUrl.value)
        onMediaSelected(uri, ItemType.PDF)
    }

    /**
     * Imports an audio file chosen from the device. Returns false, keeping the current audio, if
     * the copy fails or Android can't play the format.
     */
    suspend fun onAudioFileSelected(uri: Uri): Boolean {
        isLoading.value = true
        try {
            val path = fileStorageManager.saveUriToPrivateStorage(uri) ?: return false
            val duration = fileStorageManager.audioDurationMs(path)
            if (duration == null) {
                fileStorageManager.deleteFile(path)
                return false
            }
            // A previously imported file not yet saved with the item is replaced
            if (contentUrl.value != originalItem?.contentUrl) fileStorageManager.deleteFile(contentUrl.value)
            if (title.value.isBlank()) {
                fileStorageManager.getDisplayName(uri)?.let { title.value = it.substringBeforeLast('.') }
            }
            itemType.value = ItemType.AUDIO
            contentUrl.value = path
            audioDurationMs.value = duration
            return true
        } finally {
            isLoading.value = false
        }
    }

    fun onMediaCaptured(path: String, type: ItemType) {
        itemType.value = type
        contentUrl.value = path
    }

    /**
     * Attaches a drawing exported by the editor. Every save writes a new file, so the previous
     * unsaved one is deleted; the file of the item being edited stays until the item is saved.
     */
    fun onDrawingSaved(path: String) {
        discardDrawingDraft()
        drawingState.reset()
        itemType.value = ItemType.DRAWING
        contentUrl.value = path
    }

    /**
     * A photo drawn on: the new file replaces the photo. A copy made earlier in this session is
     * deleted; the original goes when the item is saved (see [saveItem]).
     */
    fun onPhotoDrawn(path: String) {
        drawingState.reset()
        if (contentUrl.value != originalItem?.contentUrl) fileStorageManager.deleteFile(contentUrl.value)
        contentUrl.value = path
    }

    /** Deletes a drawing file exported in this session but not saved with the item. */
    private fun discardDrawingDraft() {
        val path = contentUrl.value
        if (itemType.value == ItemType.DRAWING && path != originalItem?.contentUrl) {
            fileStorageManager.deleteFile(path)
        }
    }

    /**
     * Appends text recognized by the scanner to the note body, separated by a blank line.
     * If the title is still empty, the first non-blank line of the text becomes the title.
     */
    fun appendScannedText(text: String) {
        if (title.value.isBlank()) {
            text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.let {
                title.value = it.take(MAX_SCANNED_TITLE_LENGTH)
            }
        }
        val current = description.value
        description.value = if (current.isBlank()) text else "${current.trimEnd()}\n\n$text"
    }

    /** Stops the recorder and attaches the recording. Returns false if nothing usable was recorded. */
    fun finishAudioRecording(): Boolean {
        val path = audioRecorderManager.stopRecording() ?: return false
        itemType.value = ItemType.AUDIO
        contentUrl.value = path
        audioDurationMs.value = audioRecorderManager.durationMs.value
        return true
    }

    fun addChecklistItem(text: String) {
        if (text.isBlank()) return
        checklistItems.update { it + ChecklistItem(text = text.trim()) }
        itemType.value = ItemType.CHECKLIST
    }

    fun toggleChecklistItem(id: String, isChecked: Boolean) {
        checklistItems.update { list -> list.map { if (it.id == id) it.copy(isChecked = isChecked) else it } }
    }

    fun removeChecklistItem(id: String) {
        checklistItems.update { list -> list.filterNot { it.id == id } }
    }

    fun updateChecklistItemText(id: String, newText: String) {
        if (newText.isBlank()) return
        checklistItems.update { list -> list.map { if (it.id == id) it.copy(text = newText.trim()) else it } }
    }

    /** Sets the reminder ([minutes] null: removes it); it is saved and scheduled with the item. */
    fun setReminder(minutes: Int?, days: Int) {
        reminderMinutes.value = minutes
        reminderDays.value = if (minutes == null) 0 else days
    }

    fun toggleTagSelection(tagId: Long) {
        selectedTagIds.update { if (tagId in it) it - tagId else it + tagId }
    }

    fun createAndSelectTag(tagName: String) {
        if (tagName.isBlank()) return
        viewModelScope.launch {
            val newTagId = repository.saveTag(Tag(name = tagName.trim()))
            selectedTagIds.update { if (newTagId in it) it else it + newTagId }
        }
    }

    /** Saves the item; [allowDuplicate] skips the check for a link already in the archive. */
    fun saveItem(onSaved: () -> Unit, allowDuplicate: Boolean = false) {
        if (isSaving.value) return
        isSaving.value = true
        duplicateLink.value = null

        viewModelScope.launch {
            val type = itemType.value
            if (type == ItemType.LINK && !allowDuplicate &&
                (originalItem == null || contentUrl.value != originalItem?.contentUrl)
            ) {
                val duplicate = repository.findLinkDuplicate(contentUrl.value, excludeId = originalItem?.id ?: 0)
                if (duplicate != null) {
                    duplicateLink.value = duplicate
                    isSaving.value = false
                    return@launch
                }
            }
            val defaultTitle = when (type) {
                ItemType.LINK -> "Link Web"
                ItemType.PHOTO -> "Immagine"
                ItemType.VIDEO -> "Video"
                ItemType.AUDIO -> "Registrazione Audio"
                ItemType.CHECKLIST -> checklistItems.value.firstOrNull()?.text?.take(30) ?: "Checklist"
                ItemType.NOTE -> "Nota"
                ItemType.DRAWING -> "Disegno"
                ItemType.PDF -> "Documento PDF"
            }
            val now = System.currentTimeMillis()
            val base = originalItem ?: ArchiveItem(title = "", itemType = type, createdAt = now)

            val item = base.copy(
                title = title.value.ifBlank { defaultTitle },
                description = description.value.ifBlank { null },
                itemType = type,
                contentUrl = contentUrl.value,
                previewImageUrl = previewImageUrl.value,
                folderId = selectedFolderId.value,
                audioDurationMs = audioDurationMs.value,
                checklistJson = checklistItems.value.takeIf { it.isNotEmpty() }
                    ?.let { Converters().fromChecklistItems(it) },
                // Highlights point at pages of the old file: a replaced PDF starts clean
                highlightsJson = base.highlightsJson.takeIf { contentUrl.value == base.contentUrl },
                // Another page or document is something new to read
                readAt = base.readAt.takeIf { contentUrl.value == base.contentUrl },
                isPrivate = isPrivate.value,
                reminderMinutes = reminderMinutes.value,
                reminderDays = reminderDays.value,
                updatedAt = now
            )

            val savedId = repository.saveItemWithTags(item, selectedTagIds.value)
            // A new item has its id only now; a removed reminder cancels the alarm
            reminderScheduler.schedule(item.copy(id = savedId))
            // An edited drawing or a photo drawn on is a new file: the previous one is no longer referenced
            val previousPath = originalItem?.contentUrl
            if ((type == ItemType.DRAWING || type == ItemType.PHOTO) && previousPath != null && previousPath != item.contentUrl) {
                fileStorageManager.deleteFile(previousPath)
            }
            originalItem = item.copy(id = savedId)
            // The screen resets the state once its exit animation is over
            onSaved()
        }
    }

    class Factory(
        private val repository: ArchiveRepository,
        private val fileStorageManager: FileStorageManager,
        private val audioRecorderManager: AudioRecorderManager,
        private val audioPlayerManager: AudioPlayerManager,
        private val reminderScheduler: ReminderScheduler
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AddEditViewModel(repository, fileStorageManager, audioRecorderManager, audioPlayerManager, reminderScheduler) as T
        }
    }

    private companion object {
        const val LINK_PREVIEW_DEBOUNCE_MS = 700L
        const val MAX_SCANNED_TITLE_LENGTH = 80
    }
}
