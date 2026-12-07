package com.project.paperclip.desktop

import com.project.paperclip.desktop.ui.Changelog
import com.project.paperclip.desktop.ui.ChangelogVersion
import com.project.paperclip.desktop.ui.Welcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChangelogTest {

    /** Settings → "Novità": the bundled CHANGELOG.md starts with this build's version. */
    @Test
    fun bundledChangelogStartsWithAppVersion() {
        val versions = Changelog.load()
        assertTrue("CHANGELOG.md missing from the resources", versions.isNotEmpty())
        assertTrue(versions.all { it.entries.isNotEmpty() })
        val appVersion = File("build.gradle.kts").readLines().first { it.startsWith("val appVersion") }
            .substringAfter('"').substringBefore('"')
        assertEquals(appVersion, versions.first().version)
    }

    private val log = listOf(
        ChangelogVersion("1.4.0", listOf("d")),
        ChangelogVersion("1.3.0", listOf("c")),
        ChangelogVersion("1.2.0", listOf("b")),
        ChangelogVersion("1.1.0", listOf("a")),
    )

    @Test
    fun newInstallShowsTheGuide() {
        assertEquals(Welcome.Guide, Welcome.decide("1.4.0", null, archiveExisted = false, log))
    }

    @Test
    fun updateShowsTheNewsOfTheSkippedVersions() {
        assertEquals(Welcome.News(log.take(2)), Welcome.decide("1.4.0", "1.2.0", archiveExisted = true, log))
        // From a version that didn't record itself yet (before 1.4.0): only the installed one
        assertEquals(Welcome.News(log.take(1)), Welcome.decide("1.4.0", null, archiveExisted = true, log))
    }

    @Test
    fun sameOrOlderVersionShowsNothing() {
        assertEquals(Welcome.Nothing, Welcome.decide("1.4.0", "1.4.0", archiveExisted = true, log))
        assertEquals(Welcome.Nothing, Welcome.decide("1.3.0", "1.4.0", archiveExisted = true, log))
        assertEquals(Welcome.Nothing, Welcome.decide("1.5.0", "1.4.0", archiveExisted = true, log))
    }
}
