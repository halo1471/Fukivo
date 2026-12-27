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
 * Gerçek v7 verisiyle 7 -> 8 migration testi.
 *
 * Tüm v7 verileri korunmalı, bölüm durumları yeni sözlüğe güvenle eşlenmeli
 * (bilinmeyen RAW), yeni analiz tabloları boş ve yazılabilir açılmalı.
 * `fallbackToDestructiveMigration` kullanılmaz; şema doğrulaması yapılır.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnalysisMigration78Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FukivoDatabase::class.java,
    )

    @Test
    fun `7den 8e gecis verileri korur durumlari esler ve tablolari acar`() {
        helper.createDatabase(TEST_DB, 7).apply {
            execSQL(
                "INSERT INTO folders (id, parentId, name, createdAt) VALUES (1, NULL, 'Seri', 10)",
            )
            val chapters = listOf(
                1L to "RAW",
                2L to "pending",
                3L to "captured",
                4L to "translating",
                5L to "translated",
                6L to "failed",
                7L to "merakli-bilinmeyen",
                8L to "ANALYZED",
            )
            for ((id, status) in chapters) {
                execSQL(
                    "INSERT INTO chapters " +
                        "(id, folderId, title, sourceUrl, pageCount, status, createdAt) " +
                        "VALUES ($id, 1, 'Bolum $id', 'https://ornek.test/$id', 3, '$status', 20)",
                )
            }
            execSQL(
                "INSERT INTO pages (id, chapterId, `index`, originalPath, width, height, hash) " +
                    "VALUES (1, 1, 1, '/data/bolum1/sayfa1.jpg', 800, 1200, 'abc'), " +
                    "(2, 1, 2, '/data/bolum1/sayfa2.jpg', 800, 3200, 'def')",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            8,
            true,
            FukivoDatabase.MIGRATION_7_8,
        )

        val expected = mapOf(
            1L to "RAW",
            2L to "RAW",
            3L to "RAW",
            4L to "RAW",
            5L to "TRANSLATED",
            6L to "ERROR",
            7L to "RAW",
            8L to "ANALYZED",
        )
        for ((id, status) in expected) {
            db.query("SELECT title, status FROM chapters WHERE id = $id").use { cursor ->
                assertTrue("Bolum $id bulunmali", cursor.moveToFirst())
                assertEquals("Bolum $id", cursor.getString(0))
                assertEquals("Durum $id", status, cursor.getString(1))
            }
        }

        db.query("SELECT COUNT(*) FROM pages WHERE chapterId = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
        }

        // Yeni tablolar boş başlamalı ve yazılabilir olmalı.
        db.query("SELECT COUNT(*) FROM detected_bubbles").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        db.execSQL(
            "INSERT INTO detected_bubbles " +
                "(id, chapterId, pagePath, pageIndex, `left`, `top`, `right`, `bottom`, " +
                "type, manualType, detectionSource, score, ocrText, ocrRawText, ocrConfidence, " +
                "lowConfidence, readingOrder, touchesTop, touchesBottom, touchesInternalEdge, " +
                "hasBubbleRegion, isIgnored, isManual, translateOverride, translatedText, " +
                "isTranslationManual) VALUES " +
                "('b1', 1, '/data/bolum1/sayfa1.jpg', 1, 10, 20, 110, 120, 'BUBBLE', NULL, " +
                "'ONNX', 0.9, 'merhaba', 'merhaba', 0.95, 0, 1, 0, 0, 0, 1, 0, 0, NULL, NULL, 0)",
        )
        db.execSQL(
            "INSERT INTO stitched_bubbles " +
                "(groupId, chapterId, partsJson, combinedOcrText, ocrRawText, isApproved, isManual) " +
                "VALUES ('g1', 1, '[]', 'birlesik', 'birlesik ham', 0, 0)",
        )
        db.execSQL(
            "INSERT INTO page_review_status (pagePath, chapterId, isApproved, updatedAt) " +
                "VALUES ('/data/bolum1/sayfa1.jpg', 1, 1, 42)",
        )
        db.query("SELECT ocrText FROM detected_bubbles WHERE id = 'b1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("merhaba", cursor.getString(0))
        }

        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-7-8.db"
    }
}
