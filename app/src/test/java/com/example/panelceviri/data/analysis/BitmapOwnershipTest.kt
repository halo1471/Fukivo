package com.example.panelceviri.data.analysis

import android.graphics.Bitmap
import com.example.panelceviri.ml.detection.BubbleRegionExpander
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ADIM 3A regresyonu: immutable bitmap tuzağı.
 *
 * `Bitmap.createBitmap(immutableSource)` kaynağın kendisini döndürebilir;
 * bu yüzden kopya her zaman bağımsız + mutable olmalı ve türetilmiş kırpım
 * temizliği çağıranın bitmap'ine asla dokunmamalı.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BitmapOwnershipTest {

    private fun immutableSource(): Bitmap =
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            .copy(Bitmap.Config.ARGB_8888, false)
            .also { assertFalse("kaynak immutable olmalı", it.isMutable) }

    @Test
    fun `copyBitmapSafe immutable kaynakta farkli ve mutable kopya dondurur`() {
        val source = immutableSource()
        val copy = ChapterAnalysisRepository.copyBitmapSafe(source)
        assertNotSame("kopya kaynakla aynı örnek olmamalı", source, copy)
        assertTrue("kopya mutable olmalı", copy.isMutable)
        copy.recycle()
        assertFalse("kopya recycle edilince kaynak yaşamalı", source.isRecycled)
        source.recycle()
    }

    @Test
    fun `copyBitmapSafe recycle edilmis kaynakta kullanilabilir bos kopya dondurur`() {
        val source = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        source.recycle()
        val copy = ChapterAnalysisRepository.copyBitmapSafe(source)
        assertFalse(copy.isRecycled)
        assertTrue(copy.isMutable)
        copy.recycle()
    }

    @Test
    fun `recycleDerivedCrop cagiranin bitmapini asla recycle etmez`() {
        val expander = BubbleRegionExpander()
        val source = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        // Android tam bölgede kaynağın kendisini döndürebilir: aynı örnek korunmalı.
        expander.recycleDerivedCrop(source, source)
        assertFalse(source.isRecycled)

        val derived = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        expander.recycleDerivedCrop(derived, source)
        assertTrue("türetilmiş kırpım sahibi tarafından bırakılır", derived.isRecycled)
        assertFalse("çağıranın bitmap'i yaşamalı", source.isRecycled)
        source.recycle()
    }
}
