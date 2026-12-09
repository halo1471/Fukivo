package com.example.panelceviri.domain.reader

import com.example.panelceviri.domain.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderSettingsResolveTest {

    private val global = ReaderSettings(
        readingMode = ReaderReadingMode.LONG_STRIP,
        minWidthPercent = 80,
        disableZoom = true,
        brightness = 0.2f,
        grayscale = true,
    )

    @Test
    fun `override yokken tam global cozulur bos override da globali korur`() {
        assertEquals(global.normalized(), resolveReaderSettings(global, null))
        assertEquals(global.normalized(), resolveReaderSettings(global, ReaderSettingsOverride()))
        assertTrue(ReaderSettingsOverride().isEmpty())
    }

    @Test
    fun `veri override edilen alanlar genelden secer digerleri mirasi korur`() {
        val resolved = resolveReaderSettings(
            global,
            ReaderSettingsOverride(
                readingMode = ReaderReadingMode.PAGED_RTL,
                brightness = -0.4f,
                grayscale = false,
            ),
        )
        assertEquals(ReaderReadingMode.PAGED_RTL, resolved.readingMode)
        assertEquals(-0.4f, resolved.brightness, 0.0001f)
        assertEquals(false, resolved.grayscale)
        // Dokunulmayan alanlar globalden gelir.
        assertEquals(80, resolved.minWidthPercent)
        assertEquals(true, resolved.disableZoom)
    }

    @Test
    fun `sayisal alanlar clampnir`() {
        val resolved = resolveReaderSettings(
            global.copy(minWidthPercent = 10, brightness = 2f, overlayRed = 2f, overlayAlpha = -1f),
            ReaderSettingsOverride(minWidthPercent = 140, overlayBlue = -3f),
        )
        assertEquals(100, resolved.minWidthPercent)
        assertEquals(1f, resolved.brightness, 0.0001f)
        assertEquals(1f, resolved.overlayRed, 0.0001f)
        assertEquals(0f, resolved.overlayAlpha, 0.0001f)
        assertEquals(0f, resolved.overlayBlue, 0.0001f)
        assertEquals(50, resolved.normalized().minWidthPercent.let { global.copy(minWidthPercent = 1).normalized().minWidthPercent })
    }

    @Test
    fun `patch yalnizca degisen alani override yapar`() {
        val previous = global.normalized()
        val patched = previous.copy(brightness = 0.7f, cropBorders = true)
        val merged = ReaderSettingsOverride(grayscale = false).mergedPatch(previous, patched)
        assertEquals(0.7f, merged.brightness ?: -1f, 0.0001f)
        assertTrue(merged.cropBorders == true)
        // Degismeyen alanlar override'a yazilmaz; mevcut deger korunur.
        assertEquals(false, merged.grayscale)
        assertNull(merged.readingMode)
        assertNull(merged.minWidthPercent)
    }

    @Test
    fun `patch fark olusturmazsa mevcut override korunur`() {
        val previous = global.normalized()
        val existing = ReaderSettingsOverride(brightness = 0.9f)
        val merged = existing.mergedPatch(previous, previous.copy())
        assertEquals(0.9f, merged.brightness ?: -1f, 0.0001f)
    }

    private fun chapter(
        sourceId: String? = null,
        mangaUrl: String? = null,
        folderId: Long = 5L,
    ) = Chapter(
        id = 1L,
        folderId = folderId,
        title = "Bolum 1",
        sourceUrl = null,
        pageCount = 1,
        status = "RAW",
        createdAt = 0L,
        sourceId = sourceId,
        mangaUrl = mangaUrl,
    )

    @Test
    fun `yerel bolumde Source anahtari LocalFoldera onceliklidir`() {
        val withSource = chapter(sourceId = "pkg.test", mangaUrl = "https://x.test/manga")
        assertEquals(
            ReaderSeriesKey.Source("pkg.test", "https://x.test/manga"),
            readerSeriesKeyForLocalChapter(withSource),
        )
        val withoutSource = chapter()
        assertEquals(ReaderSeriesKey.LocalFolder(5L), readerSeriesKeyForLocalChapter(withoutSource))
        // Yalnizca kaynak adi yetmez; manga adresi de gerekli.
        assertEquals(
            ReaderSeriesKey.LocalFolder(5L),
            readerSeriesKeyForLocalChapter(chapter(sourceId = "pkg.test")),
        )
    }

    @Test
    fun `seri anahtarlari sinir carpismasi olmadan ayrisir ve stream anahtari kurulur`() {
        val a = ReaderSeriesKey.Source("a|b", "c")
        val b = ReaderSeriesKey.Source("a", "b|c")
        assertNotEquals(a.storageKey, b.storageKey)
        assertEquals(a, readerSeriesKeyForSource("a|b", "c"))
        assertNull(readerSeriesKeyForSource(" ", "https://x.test"))
        assertNull(readerSeriesKeyForSource("pkg.test", ""))
    }
}
