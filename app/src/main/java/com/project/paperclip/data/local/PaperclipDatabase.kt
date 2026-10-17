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
import com.project.paperclip.data.model.ItemTagCrossRef
import com.project.paperclip.data.model.Tag

@Database(
    entities = [
        ArchiveItem::class,
        Folder::class,
        Tag::class,
        ItemTagCrossRef::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class PaperclipDatabase : RoomDatabase() {

    abstract fun archiveDao(): ArchiveDao
    abstract fun folderDao(): FolderDao
    abstract fun tagDao(): TagDao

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

        @Volatile
        private var INSTANCE: PaperclipDatabase? = null

        fun getDatabase(context: Context): PaperclipDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    PaperclipDatabase::class.java,
                    "paperclip_database"
                )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
