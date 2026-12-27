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

/** Faz E/v4 verisi korunarak StreamProgress v4 -> v5; no destructive migration. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StreamProgressMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FukivoDatabase::class.java,
    )

    @Test
    fun `4ten 5e gecis mevcut verileri korur StreamProgress ekler ve schema validates`() {
        helper.createDatabase(TEST_DB, 4).apply {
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
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            5,
            true,
            FukivoDatabase.MIGRATION_4_5,
        )

        db.query("SELECT title, sourceId, mangaUrl, chapterUrl FROM chapters WHERE id = 7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Bolum 1", cursor.getString(0))
            assertEquals("pkg.test", cursor.getString(1))
            assertEquals("https://x.test/manga", cursor.getString(2))
            assertEquals("https://x.test/ch", cursor.getString(3))
        }
        db.query("SELECT originalPath, hash FROM pages WHERE chapterId = 7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("/tmp/001.png", cursor.getString(0))
            assertEquals("sha256-existing", cursor.getString(1))
        }
        db.query("SELECT lastIndex FROM reading_progress WHERE chapterId = 7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(3, cursor.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM stream_progress").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }

        db.execSQL(
            "INSERT INTO stream_progress " +
                "(sourceId, chapterUrl, mangaUrl, lastPageIndex, pageCount, completed, updatedAt) " +
                "VALUES ('pkg.test', 'https://x.test/ch', 'https://x.test/manga', 4, 10, 0, 1234)",
        )
        db.execSQL(
            "INSERT OR REPLACE INTO stream_progress " +
                "(sourceId, chapterUrl, mangaUrl, lastPageIndex, pageCount, completed, updatedAt) " +
                "VALUES ('pkg.test', 'https://x.test/ch', 'https://x.test/manga', 5, 10, 0, 1235)",
        )
        db.query(
            "SELECT lastPageIndex, pageCount, completed, updatedAt FROM stream_progress " +
                "WHERE sourceId = 'pkg.test' AND chapterUrl = 'https://x.test/ch'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(5, cursor.getInt(0))
            assertEquals(10, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))
            assertEquals(1235L, cursor.getLong(3))
        }
        db.query("SELECT COUNT(*) FROM stream_progress").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-4-5.db"
    }
}
