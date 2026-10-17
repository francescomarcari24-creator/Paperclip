package com.project.paperclip

import com.google.gson.Gson
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ChecklistItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.model.Tag
import com.project.paperclip.util.BackupPayload
import com.project.paperclip.util.LinkPreviewFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.security.MessageDigest

class PaperclipUnitTest {

    @Test
    fun testUrlExtraction() {
        val text = "Guarda questo link interessante: https://www.android.com/ ed altro testo"
        val extracted = LinkPreviewFetcher.extractUrl(text)
        assertEquals("https://www.android.com/", extracted)
    }

    @Test
    fun testChecklistConverters() {
        val converters = Converters()
        val items = listOf(
            ChecklistItem(id = "1", text = "Comprar latte", isChecked = false),
            ChecklistItem(id = "2", text = "Spedire pacco", isChecked = true)
        )

        val json = converters.fromChecklistItems(items)
        assertNotNull(json)

        val restored = converters.toChecklistItems(json)
        assertEquals(2, restored.size)
        assertEquals("Comprar latte", restored[0].text)
        assertEquals(true, restored[1].isChecked)
    }

    @Test
    fun testItemTypeConverters() {
        val converters = Converters()
        val type = ItemType.LINK
        val str = converters.fromItemType(type)
        assertEquals("LINK", str)

        val restored = converters.toItemType(str)
        assertEquals(ItemType.LINK, restored)
    }

    @Test
    fun testPinHash() {
        val pin = "1234"
        val bytes = MessageDigest.getInstance("SHA-256").digest(pin.toByteArray())
        val hash = bytes.joinToString("") { "%02x".format(it) }
        assertEquals(64, hash.length)
    }

    @Test
    fun testBackupPayloadSerialization() {
        val gson = Gson()
        val payload = BackupPayload(
            folders = listOf(Folder(id = 1, name = "Lavoro")),
            tags = listOf(Tag(id = 1, name = "Importante")),
            items = listOf(ArchiveItem(id = 1, title = "Nota Test", itemType = ItemType.NOTE)),
            crossRefs = emptyList()
        )

        val json = gson.toJson(payload)
        assertNotNull(json)

        val restored = gson.fromJson(json, BackupPayload::class.java)
        assertEquals(1, restored.folders.size)
        assertEquals("Lavoro", restored.folders[0].name)
        assertEquals(1, restored.items.size)
        assertEquals("Nota Test", restored.items[0].title)
    }
}
