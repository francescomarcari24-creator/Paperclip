package com.project.paperclip.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The desktop archive must be the phone's: same entities, version, converters and DAOs as the
 * phone's `PaperclipDatabase`, and so the same schema. Backups and syncs carry rows between the
 * two, and a version or schema that drifts apart breaks them. This fails when the phone app
 * changes its database, as a reminder to follow it here (DesktopDatabase, plus a migration).
 */
class PhoneSchemaTest {

    // Tests run in the desktop folder; the phone app is next to it
    private val phoneSource = File("../app/src/main/java/com/project/paperclip/data/local/PaperclipDatabase.kt")
    private val desktopSource = File("src/main/kotlin/com/project/paperclip/desktop/data/DesktopDatabase.kt")

    /**
     * Identity hash Room generated for the phone's schema at each version (in the phone's
     * `PaperclipDatabase_Impl`). Room stores it in the database file and refuses to open a file
     * whose hash differs from the code's.
     */
    private val phoneIdentityHashes = mapOf(6 to "fab6b8633e8ea7db74853d4dfe70b901")

    private data class Declaration(val entities: List<String>, val version: Int, val converters: String, val daos: Set<String>)

    private fun declarationOf(source: File): Declaration {
        val text = source.readText()
        val database = Regex("""@Database\((.*?)\)\s*@TypeConverters\((\w+)::class\)""", RegexOption.DOT_MATCHES_ALL)
            .find(text) ?: error("@Database not found in $source")
        val (arguments, converters) = database.destructured
        val entities = Regex("""(\w+)::class""").findAll(arguments.substringAfter("entities").substringBefore("]"))
            .map { it.groupValues[1] }.toList()
        val version = Regex("""version\s*=\s*(\d+)""").find(arguments)!!.groupValues[1].toInt()
        val daos = Regex("""abstract fun (\w+)\(\): (\w+)""").findAll(text).map { "${it.groupValues[1]}: ${it.groupValues[2]}" }.toSet()
        return Declaration(entities, version, converters, daos)
    }

    @Test
    fun desktopDatabaseIsDeclaredLikeThePhones() {
        assertTrue("phone source not found: ${phoneSource.absolutePath}", phoneSource.isFile)
        assertEquals(declarationOf(phoneSource), declarationOf(desktopSource))
    }

    @Test
    fun desktopSchemaHasThePhonesIdentityHash() {
        val generated = File("build/generated/ksp/main/kotlin/com/project/paperclip/desktop/data/DesktopDatabase_Impl.kt")
        val (version, hash) = Regex("""RoomOpenDelegate\((\d+), "([0-9a-f]+)"""").find(generated.readText())!!.destructured
        assertEquals(
            "schema of version $version differs from the phone's",
            phoneIdentityHashes[version.toInt()],
            hash
        )
        // When the phone app has been built, compare with what Room generated there too
        File("../app/build/generated/ksp").walkTopDown().firstOrNull { it.name == "PaperclipDatabase_Impl.kt" }?.let { phone ->
            val (phoneVersion, phoneHash) = Regex("""RoomOpenDelegate\((\d+), "([0-9a-f]+)"""").find(phone.readText())!!.destructured
            assertEquals(phoneVersion to phoneHash, version to hash)
        }
    }
}
