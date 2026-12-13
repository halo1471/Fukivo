package com.example.panelceviri.ml.ocr

import android.graphics.Bitmap
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MlKitRecognizersTest {

    @Test
    fun `kucuk boyutlar en az 32x32 yeni bitmap olur`() {
        val sizes = listOf(10 to 12, 100 to 18, 20 to 80)
        for ((width, height) in sizes) {
            val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            var prepared: Bitmap? = null
            try {
                prepared = MlKitRecognizers.ensureMlKitMinSize(source)
                assertNotNull("hazir bitmap null olmamali ($width x $height)", prepared)
                assertTrue("genislik >= 32 olmali", prepared!!.width >= 32)
                assertTrue("yukseklik >= 32 olmali", prepared.height >= 32)
                assertNotSame(source, prepared)
            } finally {
                if (prepared != null && prepared !== source) prepared.recycle()
                source.recycle()
            }
        }
    }

    @Test
    fun `yeterli buyuklukte bitmap kopyalanmadan aynen doner`() {
        val source = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        try {
            val prepared = MlKitRecognizers.ensureMlKitMinSize(source)
            assertSame(source, prepared)
        } finally {
            source.recycle()
        }
    }

    @Test
    fun `recycle edilmis bitmap null doner`() {
        val source = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        source.recycle()
        assertNull(MlKitRecognizers.ensureMlKitMinSize(source))
    }
}
