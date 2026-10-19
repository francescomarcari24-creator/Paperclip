package com.project.paperclip

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArticleHighlight
import com.project.paperclip.data.model.HighlightColor
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.importer.ExternalImporter
import com.project.paperclip.resurface.ResurfacePreferences
import com.project.paperclip.resurface.ResurfaceSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewFeaturesTest {

    @Test
    fun csvKeepsQuotedCommasQuotesAndNewlines() {
        val rows = ExternalImporter.parseCsv(
            "title,url,time_added,tags,status\r\n" +
                "\"Hello, \"\"world\"\"\",https://a.com,1700000000,x|y,unread\n" +
                "\"Two\nlines\",https://b.com,1700000001,,archive\n"
        )
        assertEquals(3, rows.size)
        assertEquals(listOf("Hello, \"world\"", "https://a.com", "1700000000", "x|y", "unread"), rows[1])
        assertEquals("Two\nlines", rows[2][0])
        assertEquals("archive", rows[2][4])
    }

    private fun item(id: Long, ageDays: Int, day: Long, type: ItemType = ItemType.NOTE, private: Boolean = false, archived: Boolean = false) =
        ArchiveItem(
            id = id,
            title = "Item $id",
            itemType = type,
            createdAt = (day - ageDays) * 86_400_000L,
            isPrivate = private,
            isArchived = archived
        )

    @Test
    fun resurfacePicksOnlyOldEnoughAllowedItemsAndIsStableForADay() {
        val day = 20_000L
        val items = listOf(
            item(1, 400, day), item(2, 200, day), item(3, 10, day),
            item(4, 400, day, private = true), item(5, 400, day, type = ItemType.LINK),
            item(6, 400, day, archived = true)
        )
        val settings = ResurfaceSettings(enabled = true, count = 5, minAgeDays = 90, types = setOf(ItemType.NOTE), includeArchived = false)
        val picks = ResurfacePreferences.pick(settings, items, emptySet(), day)
        assertEquals(setOf(1L, 2L), picks.toSet())
        assertEquals(picks, ResurfacePreferences.pick(settings, items.shuffled(), emptySet(), day))
    }

    @Test
    fun resurfacePrefersItemsNotShownRecently() {
        val day = 20_000L
        val items = (1L..4L).map { item(it, 400, day) }
        val settings = ResurfaceSettings(enabled = true, count = 2, minAgeDays = 30)
        val picks = ResurfacePreferences.pick(settings, items, recent = setOf(1L, 2L), day = day)
        assertEquals(setOf(3L, 4L), picks.toSet())
        // Nothing fresh left: the recent ones still fill the day
        assertEquals(2, ResurfacePreferences.pick(settings, items, recent = (1L..4L).toSet(), day = day).size)
    }

    @Test
    fun articleHighlightsRoundTripWithNoteAndColor() {
        val highlight = ArticleHighlight(text = "l'apostrofo", start = 12, prefix = "con ", suffix = " resta", note = "da rileggere")
            .withColor(HighlightColor.GREEN)
        val json = ArticleHighlight.toJson(listOf(highlight))!!
        assertTrue("l'apostrofo" in json)
        val back = ArticleHighlight.fromJson(json).single()
        assertEquals(highlight, back)
        assertEquals(HighlightColor.GREEN, back.highlightColor)
        assertEquals(null, ArticleHighlight.toJson(emptyList()))
    }
}
