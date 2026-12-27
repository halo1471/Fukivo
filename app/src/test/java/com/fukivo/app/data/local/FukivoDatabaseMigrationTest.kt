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
 * 3 -> 4 migration testi. Eski bolum kayitlari korunmali ve yeni kolonlar
 * eklenmelidir. `fallbackToDestructiveMigration` kullanilmadigi icin sema
 * uyusmazligi burada yakalanir.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FukivoDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FukivoDatabase::class.java,
    )

    @Test
    fun `3ten 4e gecis bolumleri korur ve yeni kolonlari ekler`() {
        helper.createDatabase(TEST_DB, 3).apply {
            execSQL(
                "INSERT INTO folders (id, parentId, name, createdAt) " +
                    "VALUES (1, NULL, 'Seri', 10)",
            )
            execSQL(
                "INSERT INTO chapters " +
                    "(id, folderId, title, sourceUrl, pageCount, status, createdAt) " +
                    "VALUES (7, 1, 'Bolum 1', 'https://ornek.test/bolum/1', 12, 'RAW', 20)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            4,
            true,
            FukivoDatabase.MIGRATION_3_4,
        )

        db.query(
            "SELECT id, folderId, title, sourceUrl, pageCount, status, createdAt, " +
                "sourceId, mangaUrl, chapterUrl FROM chapters WHERE id = 7",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(7L, cursor.getLong(0))
            assertEquals(1L, cursor.getLong(1))
            assertEquals("Bolum 1", cursor.getString(2))
            assertEquals("https://ornek.test/bolum/1", cursor.getString(3))
            assertEquals(12, cursor.getInt(4))
            assertEquals("RAW", cursor.getString(5))
            assertEquals(20L, cursor.getLong(6))
            assertTrue("sourceId yeni kolon ve NULL olmali", cursor.isNull(7))
            assertTrue("mangaUrl yeni kolon ve NULL olmali", cursor.isNull(8))
            assertTrue("chapterUrl yeni kolon ve NULL olmali", cursor.isNull(9))
        }

        // Yeni kolonlar yazilabilir olmali.
        db.execSQL(
            "UPDATE chapters SET sourceId = 'eu.kanade.tachiyomi.extension.en.test', " +
                "mangaUrl = 'https://ornek.test/seri', " +
                "chapterUrl = 'https://ornek.test/bolum/1' WHERE id = 7",
        )
        db.query(
            "SELECT sourceId, mangaUrl, chapterUrl FROM chapters WHERE id = 7",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("eu.kanade.tachiyomi.extension.en.test", cursor.getString(0))
            assertEquals("https://ornek.test/seri", cursor.getString(1))
            assertEquals("https://ornek.test/bolum/1", cursor.getString(2))
        }

        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-3-4.db"
    }
}
