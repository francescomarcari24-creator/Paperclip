package com.project.paperclip

import com.project.paperclip.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun newerVersionsAreDetected() {
        assertTrue(UpdateChecker.isNewer("1.1.0", "1.0"))
        assertTrue(UpdateChecker.isNewer("v1.1.0", "1.0"))
        assertTrue(UpdateChecker.isNewer("1.10", "1.9"))
        assertTrue(UpdateChecker.isNewer("2.0", "1.99.99"))
        assertTrue(UpdateChecker.isNewer("1.0.1", "1.0"))
    }

    @Test
    fun sameOrOlderVersionsAreNotUpdates() {
        assertFalse(UpdateChecker.isNewer("1.1", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("1.1.0", "1.1"))
        assertFalse(UpdateChecker.isNewer("1.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("1.9", "1.10"))
        assertFalse(UpdateChecker.isNewer("1.1.0-beta", "1.1.0"))
    }

    @Test
    fun parsesGitHubLatestRelease() {
        val json = """{"tag_name":"v1.1.0","html_url":"https://github.com/x/y/releases/tag/v1.1.0","body":"- Novità","assets":[]}"""
        val release = UpdateChecker.parseRelease(json)!!
        assertEquals("1.1.0", release.version)
        assertEquals("https://github.com/x/y/releases/tag/v1.1.0", release.pageUrl)
        assertEquals("- Novità", release.notes)
    }

    @Test
    fun releaseWithoutNotesOrPageStillParses() {
        val release = UpdateChecker.parseRelease("""{"tag_name":"1.2","body":null}""")!!
        assertEquals("1.2", release.version)
        assertEquals(UpdateChecker.RELEASES_URL, release.pageUrl)
        assertEquals("", release.notes)
    }

    @Test
    fun invalidAnswersAreRejected() {
        assertNull(UpdateChecker.parseRelease("""{"message":"Not Found"}"""))
        assertNull(UpdateChecker.parseRelease("not json"))
    }

    @Test
    fun highlightsTakeTheFirstSectionOfTheNotes() {
        val notes = "## Novità\n\n- Una cosa\n- Un'altra\n\n## Installazione\n\nScarica l'APK"
        assertEquals("- Una cosa\n- Un'altra", UpdateChecker.highlights(notes))
        assertEquals("- Solo questo", UpdateChecker.highlights("- Solo questo"))
        assertEquals("", UpdateChecker.highlights(""))
    }
}
