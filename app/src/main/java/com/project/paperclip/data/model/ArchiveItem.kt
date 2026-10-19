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
    val isArchived: Boolean = false,
    /** When the item was moved to the trash; null: not in the trash. Purged after [TRASH_DAYS]. */
    val deletedAt: Long? = null,
    /** When a link or PDF was opened or marked as read; null: still to read ("Da leggere"). */
    val readAt: Long? = null,
    /** Shown only after the device's screen lock, even in the unlocked app; kept off watch, widget and notifications. */
    @ColumnInfo(defaultValue = "0")
    val isPrivate: Boolean = false
) {
    /** Links and PDFs are the things one saves to read later. */
    val hasReadState: Boolean get() = itemType == ItemType.LINK || itemType == ItemType.PDF

    val isUnread: Boolean get() = hasReadState && readAt == null

    companion object {
        /** Days an item stays in the trash before it is deleted for good. */
        const val TRASH_DAYS = 30
    }
}
