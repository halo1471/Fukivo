package com.example.panelceviri.ml.typeset

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.domain.translation.TranslationFont
import com.example.panelceviri.domain.translation.TranslationSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PatrickHandAssetTest {

    @Test
    fun `patrick hand gercek TTF ve Turkce glifleri kapsar`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bytes = context.assets.open(AndroidTypesetter.PATRICK_HAND_ASSET).use { it.readBytes() }
        // Gerçek geçerli TTF: TrueType imzası (00 01 00 00) ve 20 KB üzeri boyut.
        assertTrue("font boyutu >20KB olmalı: ${bytes.size}", bytes.size > 20_000)
        assertTrue(
            "TTF magic bytes beklenir",
            bytes[0] == 0x00.toByte() && bytes[1] == 0x01.toByte() &&
                bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte(),
        )
        // Typeface yüklenebilmeli (çökmesiz).
        Typeface.createFromAsset(context.assets, AndroidTypesetter.PATRICK_HAND_ASSET)
        // Glif kapsaması: TTF cmap (format 4) ayrıştırılarak kanıtlanır
        // (Robolectric Paint.hasGlyph gerçek fontu yüklemez).
        val covered = coveredCodepoints(bytes)
        val missing = TurkishGlyphValidator.TEST_CHARS.filter { ch ->
            !ch.isWhitespace() && ch.code !in covered
        }
        assertTrue("Eksik glifler: $missing", missing.isEmpty())
        assertTrue(
            "Türkçe harfler eksiksiz olmalı",
            TurkishGlyphValidator.TURKISH_CHARS.all { it.code in covered },
        )
    }

    @Test
    fun `yeni comic fontlari gercek TTF ve tam Turkce glifleri kapsar`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bundled = mapOf(
            TranslationFont.COMIC_RELIEF to AndroidTypesetter.COMIC_RELIEF_ASSET,
            TranslationFont.BALSAMIQ_SANS to AndroidTypesetter.BALSAMIQ_SANS_ASSET,
            TranslationFont.ITIM to AndroidTypesetter.ITIM_ASSET,
        )
        bundled.forEach { (font, assetPath) ->
            assertEquals(assetPath, AndroidTypesetter.assetPathFor(font))
            val bytes = context.assets.open(assetPath).use { it.readBytes() }
            assertTrue("$assetPath boyutu >20KB olmalı: ${bytes.size}", bytes.size > 20_000)
            assertTrue(
                "$assetPath TTF magic bytes beklenir",
                bytes[0] == 0x00.toByte() && bytes[1] == 0x01.toByte() &&
                    bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte(),
            )
            Typeface.createFromAsset(context.assets, assetPath)
            val covered = coveredCodepoints(bytes)
            val missing = TurkishGlyphValidator.TEST_CHARS.filter { ch ->
                !ch.isWhitespace() && ch.code !in covered
            }
            assertTrue("$assetPath eksik glifler: $missing", missing.isEmpty())
            assertTrue(
                "$assetPath Türkçe harfler eksiksiz olmalı",
                TurkishGlyphValidator.TURKISH_CHARS.all { it.code in covered },
            )
        }
    }

    @Test
    fun `font enum eslemesi ve varsayilan secim korunur`() {
        assertEquals("Comic Relief", TranslationFont.COMIC_RELIEF.label)
        assertEquals("Balsamiq Sans", TranslationFont.BALSAMIQ_SANS.label)
        assertEquals("Itim", TranslationFont.ITIM.label)
        assertEquals(AndroidTypesetter.PATRICK_HAND_ASSET, AndroidTypesetter.assetPathFor(TranslationFont.PATRICK_HAND))
        assertNull(AndroidTypesetter.assetPathFor(TranslationFont.DEFAULT))
        assertNull(AndroidTypesetter.assetPathFor(TranslationFont.SANS_SERIF))
        assertEquals(TranslationFont.PATRICK_HAND, TranslationSettings.DEFAULTS.overlayFont)
    }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun u32(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun i16(bytes: ByteArray, offset: Int): Int {
        val v = u16(bytes, offset)
        return if (v >= 0x8000) v - 0x10000 else v
    }

    /** cmap format 4 alt tablolarındaki tüm eşlenmiş BMP kod noktaları. */
    private fun coveredCodepoints(bytes: ByteArray): Set<Int> {
        val numTables = u16(bytes, 4)
        var cmapOffset = -1
        for (i in 0 until numTables) {
            val record = 12 + i * 16
            val tag = String(bytes, record, 4, Charsets.US_ASCII)
            if (tag == "cmap") {
                cmapOffset = u32(bytes, record + 8)
                break
            }
        }
        check(cmapOffset >= 0) { "cmap tablosu yok" }
        val numSubtables = u16(bytes, cmapOffset + 2)
        val covered = mutableSetOf<Int>()
        for (i in 0 until numSubtables) {
            val record = cmapOffset + 4 + i * 8
            val subOffset = cmapOffset + u32(bytes, record + 4)
            if (u16(bytes, subOffset) != 4) continue
            val segCount = u16(bytes, subOffset + 6) / 2
            val endCodeStart = subOffset + 14
            val startCodeStart = endCodeStart + segCount * 2 + 2
            val idDeltaStart = startCodeStart + segCount * 2
            val idRangeOffsetStart = idDeltaStart + segCount * 2
            for (seg in 0 until segCount) {
                val endCode = u16(bytes, endCodeStart + seg * 2)
                val startCode = u16(bytes, startCodeStart + seg * 2)
                val idDelta = i16(bytes, idDeltaStart + seg * 2)
                val idRangeOffset = u16(bytes, idRangeOffsetStart + seg * 2)
                for (cp in startCode..endCode) {
                    if (cp == 0xFFFF) continue
                    val glyphId = if (idRangeOffset == 0) {
                        (cp + idDelta) and 0xFFFF
                    } else {
                        val glyphIndexOffset = idRangeOffsetStart + seg * 2 + idRangeOffset +
                            (cp - startCode) * 2
                        if (glyphIndexOffset + 1 >= bytes.size) continue
                        val gid = u16(bytes, glyphIndexOffset)
                        if (gid == 0) 0 else (gid + idDelta) and 0xFFFF
                    }
                    if (glyphId != 0) covered += cp
                }
            }
        }
        return covered
    }
}
