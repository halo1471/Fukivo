package com.fukivo.app.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.fukivo.app.data.db.FukivoDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Gerçek v9 verisiyle 9 -> 10 migration testi (10-c).
 *
 * v9 verileri (detected_bubbles, stitched_bubbles, render_patches dahil) aynen
 * korunmalı; `stitched_bubbles` yeni `translatedText`/`isTranslationManual`
 * kolonlarını almalı ve `translation_cache` boş + yazılabilir açılmalı.
 * `fallbackToDestructiveMigration` kullanılmaz.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TranslationMigration910Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FukivoDatabase::class.java,
    )

    @Test
    fun `9dan 10a gecis verileri korur ve ceviri onbellegini acar`() {
        helper.createDatabase(TEST_DB, 9).apply {
            execSQL(
                "INSERT INTO folders (id, parentId, name, createdAt) VALUES (1, NULL, 'Seri', 10)",
            )
            execSQL(
                "INSERT INTO chapters " +
                    "(id, folderId, title, sourceUrl, pageCount, status, createdAt) " +
                    "VALUES (1, 1, 'Bolum 1', 'https://ornek.test/1', 2, 'ANALYZED', 20)",
            )
            execSQL(
                "INSERT INTO pages " +
                    "(id, chapterId, `index`, originalPath, width, height, hash) VALUES " +
                    "(1, 1, 1, '/data/p1.jpg', 800, 1200, 'pagehash1'), " +
                    "(2, 1, 2, '/data/p2.jpg', 800, 1200, 'pagehash2')",
            )
            execSQL(
                "INSERT INTO detected_bubbles " +
                    "(id, chapterId, pagePath, pageIndex, `left`, `top`, `right`, `bottom`, " +
                    "type, manualType, detectionSource, score, ocrText, ocrRawText, ocrConfidence, " +
                    "lowConfidence, readingOrder, touchesTop, touchesBottom, touchesInternalEdge, " +
                    "hasBubbleRegion, isIgnored, isManual, translateOverride, translatedText, " +
                    "isTranslationManual, manualFontSizeSp, manualCleanMethod) VALUES " +
                    "('b1', 1, '/data/p1.jpg', 1, 10, 20, 110, 120, 'BUBBLE', NULL, " +
                    "'ONNX', 0.9, 'merhaba', 'merhaba', 0.95, 0, 1, 0, 0, 0, 1, 0, 0, NULL, " +
                    "'cevrilmis', 1, 18.5, 'TELEA')",
            )
            execSQL(
                "INSERT INTO stitched_bubbles " +
                    "(groupId, chapterId, partsJson, combinedOcrText, ocrRawText, isApproved, isManual) " +
                    "VALUES ('g1', 1, '[]', 'birlesik', 'birlesik ham', 1, 0)",
            )
            execSQL(
                "INSERT INTO render_patches " +
                    "(patchKey, chapterId, pagePath, pageIndex, `left`, `top`, `right`, `bottom`, " +
                    "innerLeft, innerTop, innerRight, innerBottom, patchFilePath, inputHash, " +
                    "fontSizeSp, isOverflow, cleanMethod, updatedAt) VALUES " +
                    "('bubble:b1', 1, '/data/p1.jpg', 1, 10, 20, 110, 120, 20, 30, 100, 110, " +
                    "'/cache/render_patches/x.webp', 'hash1', 14.0, 0, 'AUTO', 100)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            10,
            true,
            FukivoDatabase.MIGRATION_9_10,
        )

        // v9 verileri korunur.
        db.query("SELECT title, status FROM chapters WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Bolum 1", cursor.getString(0))
            assertEquals("ANALYZED", cursor.getString(1))
        }
        db.query(
            "SELECT translatedText, isTranslationManual, manualFontSizeSp, manualCleanMethod " +
                "FROM detected_bubbles WHERE id = 'b1'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("cevrilmis", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
            assertEquals(18.5, cursor.getDouble(2), 0.001)
            assertEquals("TELEA", cursor.getString(3))
        }
        db.query("SELECT inputHash, fontSizeSp, cleanMethod FROM render_patches WHERE patchKey = 'bubble:b1'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("hash1", cursor.getString(0))
                assertEquals(14.0, cursor.getDouble(1), 0.001)
                assertEquals("AUTO", cursor.getString(2))
            }

        // Yeni stitched kolonları: mevcut kayıt çevirisiz ve otomatik başlar.
        db.query(
            "SELECT combinedOcrText, isApproved, translatedText, isTranslationManual " +
                "FROM stitched_bubbles WHERE groupId = 'g1'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("birlesik", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
            assertNull(cursor.getString(2))
            assertEquals(0, cursor.getInt(3))
        }
        db.execSQL(
            "UPDATE stitched_bubbles SET translatedText = 'birlesik ceviri', " +
                "isTranslationManual = 1 WHERE groupId = 'g1'",
        )
        db.query("SELECT translatedText, isTranslationManual FROM stitched_bubbles WHERE groupId = 'g1'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("birlesik ceviri", cursor.getString(0))
                assertEquals(1, cursor.getInt(1))
            }

        // Çeviri önbelleği boş ve yazılabilir.
        db.query("SELECT COUNT(*) FROM translation_cache").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.execSQL(
            "INSERT INTO translation_cache " +
                "(cacheKey, pageHash, targetLang, modelKey, translatedJson, createdAt, updatedAt) " +
                "VALUES ('key1', 'pagehash1', 'tr', 'OPENAI:model:profile', '{}', 10, 20)",
        )
        db.query("SELECT pageHash, targetLang, updatedAt FROM translation_cache WHERE cacheKey = 'key1'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("pagehash1", cursor.getString(0))
                assertEquals("tr", cursor.getString(1))
                assertEquals(20L, cursor.getLong(2))
            }

        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-9-10.db"
    }
}
