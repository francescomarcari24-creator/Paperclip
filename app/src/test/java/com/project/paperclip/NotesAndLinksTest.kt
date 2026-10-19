package com.project.paperclip

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.project.paperclip.ui.addedit.toggleLinePrefix
import com.project.paperclip.ui.addedit.wrapSelection
import com.project.paperclip.util.LinkUrls
import com.project.paperclip.util.RichText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesAndLinksTest {

    @Test
    fun sameLinkMatchesDespiteTrackingAndFormatting() {
        assertTrue(LinkUrls.samePage("https://www.example.com/article/", "http://example.com/article"))
        assertTrue(LinkUrls.samePage("https://example.com/a?utm_source=x&id=3#top", "https://EXAMPLE.com/a?id=3"))
        assertTrue(LinkUrls.samePage("example.com/a", "https://example.com/a"))
        assertTrue(LinkUrls.samePage("https://site.it/p?b=2&a=1", "https://site.it/p?a=1&b=2"))
    }

    @Test
    fun differentPagesDontMatch() {
        assertFalse(LinkUrls.samePage("https://example.com/a", "https://example.com/b"))
        assertFalse(LinkUrls.samePage("https://example.com/a?id=1", "https://example.com/a?id=2"))
        assertFalse(LinkUrls.samePage(null, "https://example.com"))
        assertFalse(LinkUrls.samePage("", ""))
    }

    @Test
    fun renderRemovesMarkersAndKeepsText() {
        assertEquals("Ciao mondo", RichText.render("Ciao **mondo**").text)
        assertEquals("a b c", RichText.render("*a* _b_ ~~c~~").text)
        assertEquals("Titolo\n• voce", RichText.render("# Titolo\n- voce").text)
        assertEquals("grassetto e corsivo", RichText.render("**grassetto e *corsivo***").text)
    }

    @Test
    fun emptyPairFromToolbarIsHidden() {
        assertEquals("ab", RichText.render("a****b").text)
        assertEquals("ab", RichText.strip("a~~~~b"))
    }

    @Test
    fun editorMapsCursorAroundHiddenMarkers() {
        val original = "Ciao **mondo** bello"
        val transformed = RichText.editorTransformation.filter(AnnotatedString(original))
        assertEquals("Ciao mondo bello", transformed.text.text)
        val mapping = transformed.offsetMapping
        // Inside the bold word the cursor follows the visible letters
        assertEquals(5, mapping.originalToTransformed(7))
        assertEquals(10, mapping.originalToTransformed(12))
        // Right before "mondo" typing goes inside the markers, after it outside
        assertEquals(7, mapping.transformedToOriginal(5))
        assertEquals(14, mapping.transformedToOriginal(10))
        assertEquals(original.length, mapping.transformedToOriginal(transformed.text.length))
        // Empty pair from the toolbar: the cursor between the markers stays in place
        val empty = RichText.editorTransformation.filter(AnnotatedString("x ****")).offsetMapping
        assertEquals(2, empty.originalToTransformed(4))
    }

    @Test
    fun plainTextIsLeftAlone() {
        val text = "2 * 3 = 6, file_name_here, a*b"
        assertEquals(text, RichText.render(text).text)
        assertEquals(text, RichText.strip(text))
    }

    @Test
    fun stripKeepsBulletsReadable() {
        assertEquals("Spesa\n• latte\n• pane", RichText.strip("## Spesa\n- latte\n* **pane**"))
    }

    @Test
    fun boldWrapsSelectionAndUnwraps() {
        val wrapped = wrapSelection(TextFieldValue("ciao mondo", TextRange(5, 10)), "**")
        assertEquals("ciao **mondo**", wrapped.text)
        assertEquals(TextRange(7, 12), wrapped.selection)
        assertEquals("ciao mondo", wrapSelection(wrapped, "**").text)
    }

    @Test
    fun boldWithoutSelectionPlacesCursorInside() {
        val result = wrapSelection(TextFieldValue("ab", TextRange(1)), "**")
        assertEquals("a****b", result.text)
        assertEquals(TextRange(3), result.selection)
    }

    @Test
    fun linePrefixTogglesAndReplacesOtherStyles() {
        val bulleted = toggleLinePrefix(TextFieldValue("uno\ndue", TextRange(0, 7)), "- ")
        assertEquals("- uno\n- due", bulleted.text)
        assertEquals("uno\ndue", toggleLinePrefix(bulleted.copy(selection = TextRange(0, 11)), "- ").text)
        assertEquals("# voce", toggleLinePrefix(TextFieldValue("- voce", TextRange(3)), "# ").text)
        // Only the line with the cursor
        assertEquals("a\n> b\nc", toggleLinePrefix(TextFieldValue("a\nb\nc", TextRange(3)), "> ").text)
    }
}
