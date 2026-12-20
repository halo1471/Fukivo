package com.example.panelceviri.ml.render

import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.domain.render.CleanMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Inpaint LRU'su: tahliye teslim edilen bitmap'leri asla geri dönüştürmez. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpenCvInpainterTest {

    private fun result(): InpaintResult = InpaintResult(
        patchBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888),
        maskBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888),
        method = CleanMethod.SOLID,
        cropRect = BubbleBox(0, 0, 2, 2),
        targetRect = BubbleBox(0, 0, 2, 2),
        shape = BubbleShapeKind.RECTANGLE,
        carvedCorner = false,
    )

    @Test
    fun `lru tahliyesi teslim edilen bitmapleri geri donusturmez`() {
        val cache = InpaintResultCache(maxSize = 8)
        val delivered = mutableListOf<Bitmap>()
        repeat(12) { index ->
            val item = result()
            delivered += item.patchBitmap
            delivered += item.maskBitmap
            cache.put("k$index", item)
        }
        assertEquals(8, cache.size())
        assertTrue(
            "tahliye edilen bitmap recycle edilmemeli",
            delivered.none { it.isRecycled },
        )
    }

    @Test
    fun `take ogeyi onbellekten cikarir`() {
        val cache = InpaintResultCache(maxSize = 2)
        val first = result()
        cache.put("a", first)
        assertEquals(first, cache.take("a"))
        assertNull(cache.take("a"))
        assertEquals(0, cache.size())
    }
}
