package com.example.panelceviri.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity

@Database(
    entities = [
        FolderEntity::class,
        ChapterEntity::class,
        PageEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class PanelCeviriDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao

    abstract fun chapterDao(): ChapterDao

    abstract fun pageDao(): PageDao

    companion object {
        const val NAME = "panelceviri.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `chapterId` INTEGER NOT NULL,
                        `index` INTEGER NOT NULL,
                        `originalPath` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `hash` TEXT NOT NULL,
                        FOREIGN KEY(`chapterId`) REFERENCES `chapters`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pages_chapterId` ON `pages` (`chapterId`)",
                )
            }
        }
    }
}
