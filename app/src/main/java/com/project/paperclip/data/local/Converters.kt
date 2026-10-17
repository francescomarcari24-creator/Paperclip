package com.project.paperclip.data.local

import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.ItemType

class Converters {

    @TypeConverter
    fun fromItemType(value: ItemType): String {
        return value.name
    }

    @TypeConverter
    fun toItemType(value: String): ItemType {
        return try {
            ItemType.valueOf(value)
        } catch (_: Exception) {
            ItemType.NOTE
        }
    }

    @TypeConverter
    fun fromChecklistItems(value: List<ChecklistItem>?): String? {
        if (value == null) return null
        return gson.toJson(value)
    }

    @TypeConverter
    fun toChecklistItems(value: String?): List<ChecklistItem> {
        if (value.isNullOrEmpty()) return emptyList()
        return gson.fromJson(value, checklistType) ?: emptyList()
    }

    private companion object {
        val gson = Gson()
        val checklistType = object : TypeToken<List<ChecklistItem>>() {}.type
    }
}
