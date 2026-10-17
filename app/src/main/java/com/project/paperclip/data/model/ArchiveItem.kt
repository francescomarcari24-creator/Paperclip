package com.project.paperclip.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "archive_items",
    foreignKeys = [
        ForeignKey(
            entity = Folder::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index(value = ["folderId"])]
)
data class ArchiveItem(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val description: String? = null,
    val itemType: ItemType,
    val contentUrl: String? = null,
    val previewImageUrl: String? = null,
    val folderId: Long? = null,
    val audioDurationMs: Long? = null,
    val checklistJson: String? = null,
    /** Highlights of a PDF item, as JSON (see [PdfHighlight]). */
    val highlightsJson: String? = null,
    /** Reminder time as minutes after midnight; null: no reminder (see `ReminderScheduler`). */
    val reminderMinutes: Int? = null,
    /** Weekdays the reminder repeats on, bit 0 = Monday … bit 6 = Sunday; 0: it fires once. */
    @ColumnInfo(defaultValue = "0")
    val reminderDays: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isPinned: Boolean = false,
    val isArchived: Boolean = false
)
