package com.project.paperclip.desktop.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {

    @Test
    fun newerVersionsAreDetected() {
        assertTrue(Updates.isNewer("1.2.0", "1.0.9"))
        assertTrue(Updates.isNewer("v1.10", "1.9"))
        assertTrue(Updates.isNewer("2.0", "1.99.99"))
    }

    @Test
    fun sameOrOlderVersionsAreNotUpdates() {
        assertFalse(Updates.isNewer("1.2", "1.2.0"))
        assertFalse(Updates.isNewer("1.0.9", "1.2.0"))
        assertFalse(Updates.isNewer("1.2.0-beta", "1.2.0"))
    }

    @Test
    fun parsesGitHubLatestRelease() {
        val release = Updates.parseRelease("""{"tag_name":"v1.2.0","html_url":"https://github.com/x/y/releases/tag/v1.2.0","body":"notes"}""")!!
        assertEquals("1.2.0", release.version)
        assertEquals("https://github.com/x/y/releases/tag/v1.2.0", release.pageUrl)
        assertNull(Updates.parseRelease("""{"message":"Not Found"}"""))
        assertNull(Updates.parseRelease("not json"))
    }

    @Test
    fun highlightsTakeTheFirstSectionAsPlainText() {
        val notes = "## Novità\n\n- **Una** cosa\n- Un'altra\n\n## Installazione\n\nScarica l'MSI"
        assertEquals("• Una cosa\n• Un'altra", Updates.highlights(notes))
    }
}
