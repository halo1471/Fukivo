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
 * Gerçek v8 verisiyle 8 -> 9 migration testi (10-b).
 *
 * v8 verileri (detected_bubbles, stitched_bubbles, page_review_status dahil)
 * korunmalı, yeni manuel kolonlar null başlamalı, `render_patches` boş ve
 * yazılabilir açılmalı. `fallbackToDestructiveMigration` kullanılmaz.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RenderMigration89Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FukivoDatabase::class.java,
    )

    @Test
    fun `8den 9a gecis verileri korur kolonlari acar ve render_patches yazılabilir`() {
        helper.createDatabase(TEST_DB, 8).apply {
            execSQL(
                "INSERT INTO folders (id, parentId, name, createdAt) VALUES (1, NULL, 'Seri', 10)",
            )
            execSQL(
                "INSERT INTO chapters " +
                    "(id, folderId, title, sourceUrl, pageCount, status, createdAt) " +
                    "VALUES (1, 1, 'Bolum 1', 'https://ornek.test/1', 3, 'ANALYZED', 20)",
            )
            execSQL(
                "INSERT INTO detected_bubbles " +
                    "(id, chapterId, pagePath, pageIndex, `left`, `top`, `right`, `bottom`, " +
                    "type, manualType, detectionSource, score, ocrText, ocrRawText, ocrConfidence, " +
                    "lowConfidence, readingOrder, touchesTop, touchesBottom, touchesInternalEdge, " +
                    "hasBubbleRegion, isIgnored, isManual, translateOverride, translatedText, " +
                    "isTranslationManual) VALUES " +
                    "('b1', 1, '/data/p1.jpg', 1, 10, 20, 110, 120, 'BUBBLE', NULL, " +
                    "'ONNX', 0.9, 'merhaba', 'merhaba', 0.95, 0, 1, 0, 0, 0, 1, 0, 0, NULL, " +
                    "'cevrilmis', 0)",
            )
            execSQL(
                "INSERT INTO stitched_bubbles " +
                    "(groupId, chapterId, partsJson, combinedOcrText, ocrRawText, isApproved, isManual) " +
                    "VALUES ('g1', 1, '[]', 'birlesik', 'birlesik ham', 1, 0)",
            )
            execSQL(
                "INSERT INTO page_review_status (pagePath, chapterId, isApproved, updatedAt) " +
                    "VALUES ('/data/p1.jpg', 1, 1, 42)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            9,
            true,
            FukivoDatabase.MIGRATION_8_9,
        )

        // v8 verileri korunur.
        db.query("SELECT title, status FROM chapters WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Bolum 1", cursor.getString(0))
            assertEquals("ANALYZED", cursor.getString(1))
        }
        db.query(
            "SELECT ocrText, translatedText, manualFontSizeSp, manualCleanMethod " +
                "FROM detected_bubbles WHERE id = 'b1'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("merhaba", cursor.getString(0))
            assertEquals("cevrilmis", cursor.getString(1))
            assertNull(cursor.getString(2))
            assertNull(cursor.getString(3))
        }
        db.query("SELECT combinedOcrText, isApproved FROM stitched_bubbles WHERE groupId = 'g1'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("birlesik", cursor.getString(0))
                assertEquals(1, cursor.getInt(1))
            }
        db.query("SELECT isApproved, updatedAt FROM page_review_status WHERE pagePath = '/data/p1.jpg'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
                assertEquals(42L, cursor.getLong(1))
            }

        // render_patches boş başlamalı ve yazılabilir olmalı.
        db.query("SELECT COUNT(*) FROM render_patches").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.execSQL(
            "INSERT INTO render_patches " +
                "(patchKey, chapterId, pagePath, pageIndex, `left`, `top`, `right`, `bottom`, " +
                "innerLeft, innerTop, innerRight, innerBottom, patchFilePath, inputHash, " +
                "fontSizeSp, isOverflow, cleanMethod, updatedAt) VALUES " +
                "('bubble:b1', 1, '/data/p1.jpg', 1, 10, 20, 110, 120, 20, 30, 100, 110, " +
                "'/cache/render_patches/x.webp', 'hash1', 14.0, 0, 'AUTO', 100)",
        )
        db.query("SELECT inputHash, fontSizeSp, cleanMethod FROM render_patches WHERE patchKey = 'bubble:b1'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("hash1", cursor.getString(0))
                assertEquals(14.0, cursor.getDouble(1), 0.001)
                assertEquals("AUTO", cursor.getString(2))
            }

        // Yeni manuel kolonlar yazılabilir.
        db.execSQL(
            "UPDATE detected_bubbles SET manualFontSizeSp = 18.5, manualCleanMethod = 'TELEA' " +
                "WHERE id = 'b1'",
        )
        db.query("SELECT manualFontSizeSp, manualCleanMethod FROM detected_bubbles WHERE id = 'b1'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(18.5, cursor.getDouble(0), 0.001)
                assertEquals("TELEA", cursor.getString(1))
            }

        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-8-9.db"
    }
}
