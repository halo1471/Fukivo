package com.fukivo.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fukivo.app.data.local.ChapterDao
import com.fukivo.app.data.local.DetectedBubbleDao
import com.fukivo.app.data.local.DownloadQueueDao
import com.fukivo.app.data.local.FolderDao
import com.fukivo.app.data.local.LibraryCategoryDao
import com.fukivo.app.data.local.LibraryMangaDao
import com.fukivo.app.data.local.PageDao
import com.fukivo.app.data.local.PageReviewDao
import com.fukivo.app.data.local.ReadingHistoryDao
import com.fukivo.app.data.local.ReadingProgressDao
import com.fukivo.app.data.local.RenderPatchDao
import com.fukivo.app.data.local.SourceChapterDao
import com.fukivo.app.data.local.StitchedBubbleDao
import com.fukivo.app.data.local.StreamProgressDao
import com.fukivo.app.data.local.TranslationCacheDao
import com.fukivo.app.data.local.entity.ChapterEntity
import com.fukivo.app.data.local.entity.DetectedBubbleEntity
import com.fukivo.app.data.local.entity.DownloadQueueEntity
import com.fukivo.app.data.local.entity.FolderEntity
import com.fukivo.app.data.local.entity.LibraryCategoryEntity
import com.fukivo.app.data.local.entity.LibraryMangaCategoryEntity
import com.fukivo.app.data.local.entity.LibraryMangaEntity
import com.fukivo.app.data.local.entity.PageEntity
import com.fukivo.app.data.local.entity.PageReviewEntity
import com.fukivo.app.data.local.entity.ReadingHistoryEntity
import com.fukivo.app.data.local.entity.ReadingProgressEntity
import com.fukivo.app.data.local.entity.RenderPatchEntity
import com.fukivo.app.data.local.entity.SourceChapterEntity
import com.fukivo.app.data.local.entity.StreamProgressEntity
import com.fukivo.app.data.local.entity.StitchedBubbleEntity
import com.fukivo.app.data.local.entity.TranslationCacheEntity

@Database(
    entities = [
        FolderEntity::class,
        ChapterEntity::class,
        PageEntity::class,
        ReadingProgressEntity::class,
        StreamProgressEntity::class,
        LibraryMangaEntity::class,
        LibraryCategoryEntity::class,
        LibraryMangaCategoryEntity::class,
        SourceChapterEntity::class,
        ReadingHistoryEntity::class,
        DownloadQueueEntity::class,
        DetectedBubbleEntity::class,
        StitchedBubbleEntity::class,
        PageReviewEntity::class,
        RenderPatchEntity::class,
        TranslationCacheEntity::class,
    ],
    version = 10,
    exportSchema = true,
)
abstract class FukivoDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao

    abstract fun chapterDao(): ChapterDao

    abstract fun pageDao(): PageDao

    abstract fun readingProgressDao(): ReadingProgressDao

    abstract fun streamProgressDao(): StreamProgressDao

    abstract fun libraryMangaDao(): LibraryMangaDao

    abstract fun libraryCategoryDao(): LibraryCategoryDao

    abstract fun sourceChapterDao(): SourceChapterDao

    abstract fun readingHistoryDao(): ReadingHistoryDao

    abstract fun downloadQueueDao(): DownloadQueueDao

    abstract fun detectedBubbleDao(): DetectedBubbleDao

    abstract fun stitchedBubbleDao(): StitchedBubbleDao

    abstract fun pageReviewDao(): PageReviewDao

    abstract fun renderPatchDao(): RenderPatchDao

    abstract fun translationCacheDao(): TranslationCacheDao

    companion object {
        const val NAME = "fukivo.db"
        const val DEFAULT_CATEGORY_NAME = "Varsayılan"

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

        /**
         * Takip edilen kutuphane, kaynak bolumleri ve okuma gecmisi. Mevcut v5
         * tablolarina dokunulmaz. `"Varsayılan"` kategorisi migration icinde
         * olusturulur; temiz kurulumda ayni isi `AppModule` callback'i yapar.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `library_manga` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `sourceRuntimeId` INTEGER NOT NULL,
                        `mangaUrl` TEXT NOT NULL,
                        `relativeUrl` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `coverUrl` TEXT,
                        `author` TEXT,
                        `description` TEXT,
                        `status` INTEGER NOT NULL,
                        `genresJson` TEXT NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        `lastUpdatedAt` INTEGER NOT NULL,
                        `lastCheckedAt` INTEGER,
                        `updateFailCount` INTEGER NOT NULL,
                        `sourceMissing` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_library_manga_sourceId_mangaUrl` " +
                        "ON `library_manga` (`sourceId`, `mangaUrl`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_library_manga_sourceRuntimeId` " +
                        "ON `library_manga` (`sourceRuntimeId`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_library_manga_lastCheckedAt` " +
                        "ON `library_manga` (`lastCheckedAt`)",
                )

                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `library_categories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `isDefault` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_library_categories_name` " +
                        "ON `library_categories` (`name`)",
                )
                database.execSQL(
                    "INSERT OR IGNORE INTO `library_categories` (`name`, `sortOrder`, `isDefault`) " +
                        "VALUES ('$DEFAULT_CATEGORY_NAME', 0, 1)",
                )

                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `library_manga_categories` (
                        `mangaId` INTEGER NOT NULL,
                        `categoryId` INTEGER NOT NULL,
                        PRIMARY KEY(`mangaId`, `categoryId`),
                        FOREIGN KEY(`mangaId`) REFERENCES `library_manga`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`categoryId`) REFERENCES `library_categories`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_library_manga_categories_mangaId` " +
                        "ON `library_manga_categories` (`mangaId`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_library_manga_categories_categoryId` " +
                        "ON `library_manga_categories` (`categoryId`)",
                )

                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_chapters` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `mangaId` INTEGER NOT NULL,
                        `chapterUrl` TEXT NOT NULL,
                        `relativeUrl` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `chapterNumber` REAL NOT NULL,
                        `dateUpload` INTEGER NOT NULL,
                        `scanlator` TEXT,
                        `read` INTEGER NOT NULL,
                        `lastPageRead` INTEGER NOT NULL,
                        `discoveredAt` INTEGER NOT NULL,
                        `downloadedChapterId` INTEGER,
                        `chapterMemo` TEXT,
                        FOREIGN KEY(`mangaId`) REFERENCES `library_manga`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`downloadedChapterId`) REFERENCES `chapters`(`id`)
                            ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_source_chapters_mangaId_chapterUrl` " +
                        "ON `source_chapters` (`mangaId`, `chapterUrl`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_source_chapters_mangaId` " +
                        "ON `source_chapters` (`mangaId`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_source_chapters_downloadedChapterId` " +
                        "ON `source_chapters` (`downloadedChapterId`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_source_chapters_discoveredAt` " +
                        "ON `source_chapters` (`discoveredAt`)",
                )

                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `entryKey` TEXT NOT NULL,
                        `isLocal` INTEGER NOT NULL,
                        `chapterId` INTEGER,
                        `sourceId` TEXT,
                        `sourceRuntimeId` INTEGER,
                        `mangaUrl` TEXT,
                        `chapterUrl` TEXT,
                        `relativeUrl` TEXT,
                        `mangaTitle` TEXT NOT NULL,
                        `chapterName` TEXT NOT NULL,
                        `coverUrl` TEXT,
                        `chapterNumber` REAL NOT NULL,
                        `dateUpload` INTEGER NOT NULL,
                        `scanlator` TEXT,
                        `chapterMemo` TEXT,
                        `lastPageIndex` INTEGER NOT NULL,
                        `pageCount` INTEGER NOT NULL,
                        `readAt` INTEGER NOT NULL,
                        FOREIGN KEY(`chapterId`) REFERENCES `chapters`(`id`)
                            ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_reading_history_entryKey` " +
                        "ON `reading_history` (`entryKey`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_history_chapterId` " +
                        "ON `reading_history` (`chapterId`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_history_sourceId` " +
                        "ON `reading_history` (`sourceId`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_history_readAt` " +
                        "ON `reading_history` (`readAt`)",
                )
            }
        }

        /**
         * Kalıcı indirme kuyruğu. Mevcut v6 tablolarına dokunulmaz; yeni tablo
         * boş başlar. Hedef klasör silinirse kuyruk satırı CASCADE ile gider.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_queue_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `queueOrder` INTEGER NOT NULL,
                        `folderId` INTEGER NOT NULL,
                        `chapterName` TEXT NOT NULL,
                        `pageUrl` TEXT NOT NULL,
                        `pageTitle` TEXT NOT NULL,
                        `userAgent` TEXT NOT NULL,
                        `sourceId` TEXT,
                        `sourceRuntimeId` INTEGER,
                        `mangaUrl` TEXT,
                        `chapterUrl` TEXT,
                        `chapterRelativeUrl` TEXT,
                        `chapterMemo` TEXT,
                        `captureImagesJson` TEXT,
                        `downloadedPages` INTEGER NOT NULL,
                        `totalPages` INTEGER NOT NULL,
                        `failedPagesJson` TEXT,
                        `errorMessage` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_download_queue_items_status_queueOrder` " +
                        "ON `download_queue_items` (`status`, `queueOrder`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_download_queue_items_folderId` " +
                        "ON `download_queue_items` (`folderId`)",
                )
            }
        }

        /**
         * Aşama 10-a: baloncuk algılama/OCR katmanı.
         *
         * `detected_bubbles`, `stitched_bubbles` ve `page_review_status` tabloları
         * boş olarak açılır; mevcut v7 tablolarına dokunulmaz. Bölüm durumları yeni
         * sözlüğe güvenle eşlenir: pending/captured/translating -> RAW,
         * translated -> TRANSLATED, failed -> ERROR; bilinmeyen her değer RAW.
         * Yıkıcı göç kullanılmaz.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `detected_bubbles` (
                        `id` TEXT NOT NULL,
                        `chapterId` INTEGER,
                        `pagePath` TEXT NOT NULL,
                        `pageIndex` INTEGER NOT NULL,
                        `left` INTEGER NOT NULL,
                        `top` INTEGER NOT NULL,
                        `right` INTEGER NOT NULL,
                        `bottom` INTEGER NOT NULL,
                        `type` TEXT NOT NULL,
                        `manualType` TEXT,
                        `detectionSource` TEXT NOT NULL,
                        `score` REAL NOT NULL,
                        `ocrText` TEXT,
                        `ocrRawText` TEXT,
                        `ocrConfidence` REAL,
                        `lowConfidence` INTEGER NOT NULL,
                        `readingOrder` INTEGER NOT NULL,
                        `touchesTop` INTEGER NOT NULL,
                        `touchesBottom` INTEGER NOT NULL,
                        `touchesInternalEdge` INTEGER NOT NULL,
                        `hasBubbleRegion` INTEGER NOT NULL,
                        `isIgnored` INTEGER NOT NULL,
                        `isManual` INTEGER NOT NULL,
                        `translateOverride` TEXT,
                        `translatedText` TEXT,
                        `isTranslationManual` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`chapterId`) REFERENCES `chapters`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_detected_bubbles_chapterId` " +
                        "ON `detected_bubbles` (`chapterId`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_detected_bubbles_pagePath_readingOrder` " +
                        "ON `detected_bubbles` (`pagePath`, `readingOrder`)",
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stitched_bubbles` (
                        `groupId` TEXT NOT NULL,
                        `chapterId` INTEGER,
                        `partsJson` TEXT NOT NULL,
                        `combinedOcrText` TEXT,
                        `ocrRawText` TEXT,
                        `isApproved` INTEGER NOT NULL,
                        `isManual` INTEGER NOT NULL,
                        PRIMARY KEY(`groupId`),
                        FOREIGN KEY(`chapterId`) REFERENCES `chapters`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stitched_bubbles_chapterId` " +
                        "ON `stitched_bubbles` (`chapterId`)",
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `page_review_status` (
                        `pagePath` TEXT NOT NULL,
                        `chapterId` INTEGER,
                        `isApproved` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`pagePath`),
                        FOREIGN KEY(`chapterId`) REFERENCES `chapters`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_page_review_status_chapterId` " +
                        "ON `page_review_status` (`chapterId`)",
                )

                // Bölüm durumu eşlemesi: bilinen eski değerler korunur, bilinmeyen RAW.
                database.execSQL(
                    "UPDATE `chapters` SET `status` = 'RAW' WHERE `status` IN " +
                        "('pending', 'captured', 'translating')",
                )
                database.execSQL(
                    "UPDATE `chapters` SET `status` = 'TRANSLATED' WHERE `status` = 'translated'",
                )
                database.execSQL(
                    "UPDATE `chapters` SET `status` = 'ERROR' WHERE `status` = 'failed'",
                )
                database.execSQL(
                    "UPDATE `chapters` SET `status` = 'RAW' WHERE `status` NOT IN " +
                        "('RAW', 'ANALYZING', 'ANALYZED', 'TRANSLATING', 'TRANSLATED', 'ERROR')",
                )
            }
        }

        /**
         * Aşama 10-b: render yamaları + düzenleyici manuel alanları.
         *
         * `render_patches` tablosu boş açılır; `detected_bubbles`'a nullable
         * `manualFontSizeSp` (REAL) ve `manualCleanMethod` (TEXT) eklenir.
         * v8 verileri (detected_bubbles, stitched_bubbles, page_review_status
         * dahil) aynen korunur. Yıkıcı göç kullanılmaz.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `render_patches` (
                        `patchKey` TEXT NOT NULL,
                        `chapterId` INTEGER,
                        `pagePath` TEXT NOT NULL,
                        `pageIndex` INTEGER NOT NULL,
                        `left` INTEGER NOT NULL,
                        `top` INTEGER NOT NULL,
                        `right` INTEGER NOT NULL,
                        `bottom` INTEGER NOT NULL,
                        `innerLeft` INTEGER NOT NULL,
                        `innerTop` INTEGER NOT NULL,
                        `innerRight` INTEGER NOT NULL,
                        `innerBottom` INTEGER NOT NULL,
                        `patchFilePath` TEXT NOT NULL,
                        `inputHash` TEXT NOT NULL,
                        `fontSizeSp` REAL NOT NULL,
                        `isOverflow` INTEGER NOT NULL,
                        `cleanMethod` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`patchKey`),
                        FOREIGN KEY(`chapterId`) REFERENCES `chapters`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_render_patches_chapterId` " +
                        "ON `render_patches` (`chapterId`)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_render_patches_pagePath` " +
                        "ON `render_patches` (`pagePath`)",
                )
                database.execSQL(
                    "ALTER TABLE `detected_bubbles` ADD COLUMN `manualFontSizeSp` REAL",
                )
                database.execSQL(
                    "ALTER TABLE `detected_bubbles` ADD COLUMN `manualCleanMethod` TEXT",
                )
            }
        }

        /**
         * Aşama 10-c: çeviri önbelleği + birleşik baloncuk çevirisi.
         *
         * `translation_cache` boş açılır. `stitched_bubbles`'a nullable
         * `translatedText` ve varsayılanı 0 olan `isTranslationManual` eklenir.
         * v9 verileri (detected_bubbles, stitched_bubbles, render_patches dahil)
         * aynen korunur. Yıkıcı göç kullanılmaz.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `translation_cache` (
                        `cacheKey` TEXT NOT NULL,
                        `pageHash` TEXT NOT NULL,
                        `targetLang` TEXT NOT NULL,
                        `modelKey` TEXT NOT NULL,
                        `translatedJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent(),
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_translation_cache_pageHash` " +
                        "ON `translation_cache` (`pageHash`)",
                )
                database.execSQL(
                    "ALTER TABLE `stitched_bubbles` ADD COLUMN `translatedText` TEXT",
                )
                database.execSQL(
                    "ALTER TABLE `stitched_bubbles` ADD COLUMN `isTranslationManual` " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
            }
        }
    }
}
