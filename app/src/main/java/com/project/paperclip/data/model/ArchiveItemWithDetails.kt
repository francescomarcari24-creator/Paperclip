package com.project.paperclip.data.model

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation

data class ArchiveItemWithDetails(
    @Embedded
    val item: ArchiveItem,

    @Relation(
        parentColumn = "folderId",
        entityColumn = "id"
    )
    val folder: Folder? = null,

    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = ItemTagCrossRef::class,
            parentColumn = "itemId",
            entityColumn = "tagId"
        )
    )
    val tags: List<Tag> = emptyList()
)
