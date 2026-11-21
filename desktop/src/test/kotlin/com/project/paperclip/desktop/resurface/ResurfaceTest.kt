package com.project.paperclip.desktop.resurface

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.readaloud.ReadAloud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ResurfaceTest {
    private val day = LocalDate.of(2026, 11, 21).toEpochDay()
    private val old = (day - 400) * 24 * 60 * 60 * 1000L
    private val items = (1L..20L).map { ArchiveItem(id = it, title = "Elemento $it", itemType = ItemType.NOTE, createdAt = old) } +
        ArchiveItem(id = 50, title = "Recente", itemType = ItemType.NOTE, createdAt = day * 24 * 60 * 60 * 1000L) +
        ArchiveItem(id = 51, title = "Privato", itemType = ItemType.NOTE, createdAt = old, isPrivate = true) +
        ArchiveItem(id = 52, title = "Nel cestino", itemType = ItemType.NOTE, createdAt = old, deletedAt = 1)

    @Test
    fun picksAreFixedForTheDayAndSkipRecentPrivateAndTrashed() {
        val settings = ResurfaceSettings(enabled = true, count = 5)
        val picks = Resurface.pick(settings, items, emptySet(), day)
        assertEquals(5, picks.size)
        assertEquals(picks, Resurface.pick(settings, items.shuffled(), emptySet(), day))
        assertTrue(picks.none { it >= 50 })
        // The next day: what was shown is avoided while others are left
        val next = Resurface.pick(settings, items, picks.toSet(), day + 1)
        assertTrue(next.none { it in picks })
    }

    @Test
    fun readAloudGuessesTheLanguage() {
        assertEquals("it", ReadAloud.language("Il gatto è sul divano e non vuole scendere per la cena"))
        assertEquals("en", ReadAloud.language("The cat is on the sofa and it does not want to come down for dinner"))
    }
}
