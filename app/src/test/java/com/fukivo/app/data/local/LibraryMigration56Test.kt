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
 * 5 -> 6 migration testi. v5 verisi korunmali, yeni tablolar acilmali ve
 * "Varsayılan" kategorisi tam bir kez olusturulmalidir. Destructive
 * migration kullanilmadigi icin sema uyusmazligi burada yakalanir.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMigration56Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FukivoDatabase::class.java,
    )

    @Test
    fun `5ten 6ya gecis v5 verisini korur Varsayilan kategorisini tek kez ekler`() {
        helper.createDatabase(TEST_DB, 5).apply {
            execSQL("INSERT INTO folders (id, parentId, name, createdAt) VALUES (1, NULL, 'Seri', 10)")
            execSQL(
                "INSERT INTO chapters " +
                    "(id, folderId, title, sourceUrl, pageCount, status, createdAt, sourceId, mangaUrl, chapterUrl) " +
                    "VALUES (7, 1, 'Bolum 1', 'https://x.test/ch', 1, 'RAW', 20, 'pkg.test', " +
                    "'https://x.test/manga', 'https://x.test/ch')",
            )
            execSQL(
                "INSERT INTO stream_progress " +
                    "(sourceId, chapterUrl, mangaUrl, lastPageIndex, pageCount, completed, updatedAt) " +
                    "VALUES ('pkg.test', 'https://x.test/ch', 'https://x.test/manga', 4, 10, 0, 1234)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            6,
            true,
            FukivoDatabase.MIGRATION_5_6,
        )

        // v5 verisi aynen korunur.
        db.query("SELECT name FROM folders WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Seri", cursor.getString(0))
        }
        db.query("SELECT title, sourceId FROM chapters WHERE id = 7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Bolum 1", cursor.getString(0))
            assertEquals("pkg.test", cursor.getString(1))
        }
        db.query("SELECT lastPageIndex FROM stream_progress WHERE sourceId = 'pkg.test'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(4, cursor.getInt(0))
        }

        // "Varsayılan" kategorisi migration ile tam bir kez gelir.
        db.query(
            "SELECT name, isDefault FROM library_categories WHERE name = 'Varsayılan'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Varsayılan", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
        }
        db.query("SELECT COUNT(*) FROM library_categories").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }

        // Yeni tablolar bos baslar ama yazilabilir olmalidir.
        db.query("SELECT COUNT(*) FROM library_manga").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM source_chapters").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM reading_history").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }

        db.execSQL(
            "INSERT INTO library_manga " +
                "(sourceId, sourceRuntimeId, mangaUrl, relativeUrl, title, status, genresJson, " +
                "addedAt, lastUpdatedAt, updateFailCount, sourceMissing) " +
                "VALUES ('pkg.test', 42, 'https://x.test/manga', '/manga', 'Seri', 0, '[]', " +
                "1000, 1000, 0, 0)",
        )
        db.execSQL(
            "INSERT INTO source_chapters " +
                "(mangaId, chapterUrl, relativeUrl, name, chapterNumber, dateUpload, `read`, " +
                "lastPageRead, discoveredAt) " +
                "VALUES (1, 'https://x.test/ch2', '/ch2', 'Bolum 2', 2.0, 0, 0, 0, 2000)",
        )
        db.query("SELECT name, discoveredAt FROM source_chapters WHERE mangaId = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Bolum 2", cursor.getString(0))
            assertEquals(2000L, cursor.getLong(1))
        }

        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-5-6.db"
    }
}
