package com.project.paperclip.desktop.data

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.project.paperclip.data.local.ArchiveDao
import com.project.paperclip.data.local.Converters
import com.project.paperclip.data.local.FolderDao
import com.project.paperclip.data.local.ItemContentDao
import com.project.paperclip.data.local.TagDao
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.Tag
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * The desktop's archive: the phone's `PaperclipDatabase` (app/.../data/local) with the same
 * entities, DAOs, converters and version, all compiled from the phone's sources. Only opening it
 * differs: the phone's class needs an Android Context, and SQLite comes from sqlite-jdbc
 * ([JdbcSQLiteDriver]), the one with a Windows ARM64 library. `PhoneSchemaTest` checks that the two
 * declarations and the generated schemas stay the same.
 *
 * It starts at the current version: there are no older desktop databases to migrate. When the
 * phone moves to a new version (new migration there), the desktop needs the same migration
 * here, written against `SQLiteConnection`.
 */
@Database(
    entities = [
        ArchiveItem::class,
        Folder::class,
        Tag::class,
        ItemTagCrossRef::class,
        ItemContent::class
    ],
    version = 6,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class DesktopDatabase : RoomDatabase() {

    abstract fun archiveDao(): ArchiveDao
    abstract fun folderDao(): FolderDao
    abstract fun tagDao(): TagDao
    abstract fun itemContentDao(): ItemContentDao

    /**
     * Runs [block] in one write transaction: DAO calls made inside it use the transaction's
     * connection. The desktop counterpart of the phone's `withTransaction`.
     */
    suspend fun inTransaction(block: suspend () -> Unit) {
        useWriterConnection { connection -> connection.immediateTransaction { block() } }
    }

    companion object {
        /** The archive stored in [file]. */
        fun open(file: File): DesktopDatabase =
            Room.databaseBuilder<DesktopDatabase>(name = file.absolutePath, factory = { DesktopDatabase_Impl() }).configure()

        /** An empty archive in memory, for tests. */
        fun inMemory(): DesktopDatabase =
            Room.inMemoryDatabaseBuilder<DesktopDatabase>(factory = { DesktopDatabase_Impl() }).configure()

        private fun RoomDatabase.Builder<DesktopDatabase>.configure(): DesktopDatabase =
            setDriver(JdbcSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}
