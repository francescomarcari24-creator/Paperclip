package com.project.paperclip

import com.project.paperclip.readaloud.ReadAloudText
import com.project.paperclip.util.ReaderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudTextTest {

    @Test
    fun longTextIsSplitBetweenSentencesWithinTheLimit() {
        val text = (1..40).joinToString(" ") { "Questa è la frase numero $it." }
        val pieces = ReadAloudText.split(text, max = 100)
        assertTrue(pieces.all { it.length <= 100 })
        assertTrue(pieces.all { it.endsWith(".") })
        assertEquals(text, pieces.joinToString(" "))
    }

    @Test
    fun articleBlocksAreTheInnermostOnesWithText() {
        val article = ReaderMode.Article(
            title = "Titolo",
            byline = null,
            siteName = null,
            content = "<div><p>Primo.</p><blockquote><p>Citato.</p></blockquote><ul><li>Uno</li><li><p>Due</p></li></ul><p> </p></div>"
        )
        val segments = ReadAloudText.fromArticle(article)
        assertEquals(listOf("Titolo", "Primo.", "Citato.", "Uno", "Due"), segments.map { it.text })
        assertEquals(listOf(-1, 0, 1, 2, 3), segments.map { it.block })
    }

    @Test
    fun languageIsGuessedFromCommonWords() {
        assertEquals("it", ReadAloudText.guessLanguage("Il gatto che non è più nella casa della nonna, per questo anche gli altri sono tristi")?.language)
        assertEquals("en", ReadAloudText.guessLanguage("The cat is not in the house and that is why they are sad, which was expected from this")?.language)
        assertNull(ReadAloudText.guessLanguage("12345"))
    }
}
