package com.example.panelceviri.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.local.entity.ReadingProgressEntity
import com.example.panelceviri.data.local.entity.StreamProgressEntity

@Database(
    entities = [
        FolderEntity::class,
        ChapterEntity::class,
        PageEntity::class,
        ReadingProgressEntity::class,
        StreamProgressEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class PanelCeviriDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao

    abstract fun chapterDao(): ChapterDao

    abstract fun pageDao(): PageDao

    abstract fun readingProgressDao(): ReadingProgressDao

    abstract fun streamProgressDao(): StreamProgressDao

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

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_progress` (
                        `chapterId` INTEGER NOT NULL,
                        `lastIndex` INTEGER NOT NULL,
                        PRIMARY KEY(`chapterId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * Bölümün hangi uzantidan ve hangi seri/bölüm adresinden indirildiğini
         * tutar. Kolonlar nullable'dir; mevcut kayıtlar korunur.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `chapters` ADD COLUMN `sourceId` TEXT")
                database.execSQL("ALTER TABLE `chapters` ADD COLUMN `mangaUrl` TEXT")
                database.execSQL("ALTER TABLE `chapters` ADD COLUMN `chapterUrl` TEXT")
            }
        }

        /** Stream okuma ilerlemesi; mevcut v4 verileri korunur. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stream_progress` (
                        `sourceId` TEXT NOT NULL,
                        `chapterUrl` TEXT NOT NULL,
                        `mangaUrl` TEXT NOT NULL,
                        `lastPageIndex` INTEGER NOT NULL,
                        `pageCount` INTEGER NOT NULL,
                        `completed` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`sourceId`, `chapterUrl`)
                    )
                    """.trimIndent(),
                )
            }
        }
    }
}
