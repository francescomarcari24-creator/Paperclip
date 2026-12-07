package com.project.paperclip

import com.project.paperclip.ui.settings.Changelog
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
}

/** The versionName in app/build.gradle.kts, read from the file: the changelog must start with it. */
private object BuildConfigVersion {
    val NAME: String = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.exists() }
        .readLines().first { it.trim().startsWith("versionName") }
        .substringAfter('"').substringBefore('"')
}
