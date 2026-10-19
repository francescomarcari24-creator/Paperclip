package com.project.paperclip.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.Tag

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
abstract class PaperclipDatabase : RoomDatabase() {

    abstract fun archiveDao(): ArchiveDao
    abstract fun folderDao(): FolderDao
    abstract fun tagDao(): TagDao
    abstract fun itemContentDao(): ItemContentDao

    companion object {
        /** PDF highlights. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archive_items ADD COLUMN highlightsJson TEXT")
            }
        }

        /** Item reminders. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archive_items ADD COLUMN reminderMinutes INTEGER")
                db.execSQL("ALTER TABLE archive_items ADD COLUMN reminderDays INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Trash, read state, and the extracted content of items (offline copies, searchable text). */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archive_items ADD COLUMN deletedAt INTEGER")
                db.execSQL("ALTER TABLE archive_items ADD COLUMN readAt INTEGER")
                // Links saved before the read state existed count as read: only new ones are "Da leggere"
                db.execSQL("UPDATE archive_items SET readAt = updatedAt")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `item_content` (`itemId` INTEGER NOT NULL, `sourceKey` TEXT NOT NULL, " +
                        "`text` TEXT, `articleJson` TEXT, `indexedAt` INTEGER, `attempts` INTEGER NOT NULL, " +
                        "`attemptedAt` INTEGER NOT NULL, PRIMARY KEY(`itemId`), FOREIGN KEY(`itemId`) " +
                        "REFERENCES `archive_items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
            }
        }

        /** Nested folders. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE folders ADD COLUMN parentId INTEGER")
            }
        }

        /** Private items. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archive_items ADD COLUMN isPrivate INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var INSTANCE: PaperclipDatabase? = null

        fun getDatabase(context: Context): PaperclipDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    PaperclipDatabase::class.java,
                    "paperclip_database"
                )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
