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
    version = 2,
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

        @Volatile
        private var INSTANCE: PaperclipDatabase? = null

        fun getDatabase(context: Context): PaperclipDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    PaperclipDatabase::class.java,
                    "paperclip_database"
                )
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
