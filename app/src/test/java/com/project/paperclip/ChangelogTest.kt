package com.project.paperclip

import com.project.paperclip.ui.settings.Changelog
import com.project.paperclip.ui.settings.ChangelogVersion
import com.project.paperclip.ui.onboarding.Welcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChangelogTest {

    @Test
    fun parsesVersionsAndEntries() {
        val versions = Changelog.parse(
            """
            # Changelog

            ## 1.1.0

            - Prima voce con **grassetto**.
            - Seconda voce
              che continua qui.

            ## 1.0
            - Vecchia voce
            """.trimIndent()
        )
        assertEquals(listOf("1.1.0", "1.0"), versions.map { it.version })
        assertEquals(listOf("Prima voce con **grassetto**.", "Seconda voce che continua qui."), versions[0].entries)
        assertEquals(listOf("Vecchia voce"), versions[1].entries)
    }

    /** The real CHANGELOG.md shown in Settings → "Novità": newest first, every version with entries. */
    @Test
    fun projectChangelogIsReadable() {
        val file = listOf(File("../CHANGELOG.md"), File("CHANGELOG.md")).first { it.exists() }
        val versions = Changelog.parse(file.readText())
        assertTrue(versions.size >= 4)
        assertTrue(versions.all { it.entries.isNotEmpty() })
        assertEquals(BuildConfigVersion.NAME, versions.first().version)
    }

    private val log = listOf(
        ChangelogVersion("1.4.0", listOf("d")),
        ChangelogVersion("1.3.0", listOf("c")),
        ChangelogVersion("1.2.0", listOf("b")),
        ChangelogVersion("1.1.0", listOf("a")),
    )

    @Test
    fun newInstallShowsTheGuide() {
        assertEquals(Welcome.Guide, Welcome.decide("1.4.0", null, freshInstall = true, log))
    }

    @Test
    fun updateShowsTheNewsOfTheSkippedVersions() {
        assertEquals(Welcome.News(log.take(2)), Welcome.decide("1.4.0", "1.2.0", freshInstall = false, log))
        // From a version that didn't record itself yet (before 1.4.0): only the installed one
        assertEquals(Welcome.News(log.take(1)), Welcome.decide("1.4.0", null, freshInstall = false, log))
    }

    @Test
    fun sameOrOlderVersionShowsNothing() {
        assertEquals(Welcome.Nothing, Welcome.decide("1.4.0", "1.4.0", freshInstall = false, log))
        assertEquals(Welcome.Nothing, Welcome.decide("1.3.0", "1.4.0", freshInstall = false, log))
        assertEquals(Welcome.Nothing, Welcome.decide("1.5.0", "1.4.0", freshInstall = false, log))
    }
}

/** The versionName in app/build.gradle.kts, read from the file: the changelog must start with it. */
private object BuildConfigVersion {
    val NAME: String = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.exists() }
        .readLines().first { it.trim().startsWith("versionName") }
        .substringAfter('"').substringBefore('"')
}
