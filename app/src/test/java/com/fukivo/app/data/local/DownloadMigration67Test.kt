package com.fukivo.app.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.fukivo.app.data.db.FukivoDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 6 -> 7 migration testi. Tüm v6 verileri korunmalı, kalıcı indirme kuyruğu
 * tablosu boş olarak açılmalı ve yazılabilir olmalıdır.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadMigration67Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FukivoDatabase::class.java,
    )

    @Test
    fun `6dan 7ye gecis tum v6 verilerini korur kuyruk tablosunu acar`() {
        helper.createDatabase(TEST_DB, 6).apply {
            execSQL("INSERT INTO folders (id, parentId, name, createdAt) VALUES (1, NULL, 'Seri', 10)")
            execSQL(
                "INSERT INTO chapters " +
                    "(id, folderId, title, sourceUrl, pageCount, status, createdAt, sourceId, mangaUrl, chapterUrl) " +
                    "VALUES (7, 1, 'Bolum 1', 'https://x.test/ch', 1, 'RAW', 20, 'pkg.test', " +
                    "'https://x.test/manga', 'https://x.test/ch')",
            )
            execSQL(
                "INSERT INTO pages (chapterId, `index`, originalPath, width, height, hash) " +
                    "VALUES (7, 1, '/tmp/001.png', 100, 200, 'sha256-existing')",
            )
            execSQL("INSERT INTO reading_progress (chapterId, lastIndex) VALUES (7, 3)")
            execSQL(
                "INSERT INTO stream_progress " +
                    "(sourceId, chapterUrl, mangaUrl, lastPageIndex, pageCount, completed, updatedAt) " +
                    "VALUES ('pkg.test', 'https://x.test/ch', 'https://x.test/manga', 4, 10, 0, 1234)",
            )
            execSQL(
                "INSERT INTO library_categories (id, name, sortOrder, isDefault) " +
                    "VALUES (1, 'Varsayılan', 0, 1)",
            )
            execSQL(
                "INSERT INTO library_manga " +
                    "(id, sourceId, sourceRuntimeId, mangaUrl, relativeUrl, title, status, genresJson, " +
                    "addedAt, lastUpdatedAt, updateFailCount, sourceMissing) " +
                    "VALUES (1, 'pkg.test', 42, 'https://x.test/manga', '/manga', 'Seri', 0, '[]', " +
                    "1000, 1000, 0, 0)",
            )
            execSQL(
                "INSERT INTO library_manga_categories (mangaId, categoryId) VALUES (1, 1)",
            )
            execSQL(
                "INSERT INTO source_chapters " +
                    "(id, mangaId, chapterUrl, relativeUrl, name, chapterNumber, dateUpload, `read`, " +
                    "lastPageRead, discoveredAt, downloadedChapterId, chapterMemo) " +
                    "VALUES (5, 1, 'https://x.test/ch', '/ch', 'Bolum 1', 1.0, 0, 0, 0, 0, 7, '{\"k\":1}')",
            )
            execSQL(
                "INSERT INTO reading_history " +
                    "(entryKey, isLocal, chapterId, sourceId, mangaUrl, chapterUrl, mangaTitle, chapterName, " +
                    "chapterNumber, dateUpload, lastPageIndex, pageCount, readAt) " +
                    "VALUES ('chapter:pkg.test:https://x.test/ch', 1, 7, 'pkg.test', 'https://x.test/manga', " +
                    "'https://x.test/ch', 'Seri', 'Bolum 1', 1.0, 0, 0, 1, 5000)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            7,
            true,
            FukivoDatabase.MIGRATION_6_7,
        )

        fun count(table: String): Int = db.query("SELECT COUNT(*) FROM $table").use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }

        assertEquals(1, count("folders"))
        assertEquals(1, count("chapters"))
        assertEquals(1, count("pages"))
        assertEquals(1, count("reading_progress"))
        assertEquals(1, count("stream_progress"))
        assertEquals(1, count("library_manga"))
        assertEquals(1, count("library_categories"))
        assertEquals(1, count("library_manga_categories"))
        assertEquals(1, count("source_chapters"))
        assertEquals(1, count("reading_history"))
        assertEquals(0, count("download_queue_items"))

        db.query("SELECT hash FROM pages WHERE chapterId = 7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("sha256-existing", cursor.getString(0))
        }
        db.query("SELECT title FROM library_manga WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Seri", cursor.getString(0))
        }

        // Kuyruk tablosu yazılabilir olmalı (FK: folder 1 mevcut).
        db.execSQL(
            "INSERT INTO download_queue_items " +
                "(kind, status, queueOrder, folderId, chapterName, pageUrl, pageTitle, userAgent, " +
                "downloadedPages, totalPages, createdAt, updatedAt) " +
                "VALUES ('CAPTURE', 'PENDING', 1024, 1, 'Bolum', 'https://x.test/ch', 'Seri', 'UA', " +
                "0, 0, 100, 100)",
        )
        assertEquals(1, count("download_queue_items"))

        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-6-7.db"
    }
}
