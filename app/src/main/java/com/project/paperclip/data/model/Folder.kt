package com.project.paperclip.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "folders")
data class Folder(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val colorHex: String = "#6200EE",
    val createdAt: Long = System.currentTimeMillis(),
    /**
     * Folder this one is inside; null: top level. No foreign key on purpose: backups and P2P
     * sync insert folders in any order, and a missing parent just makes it top level (FolderTree).
     */
    val parentId: Long? = null
)
