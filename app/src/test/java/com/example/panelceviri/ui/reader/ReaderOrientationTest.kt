package com.example.panelceviri.ui.reader

import android.content.pm.ActivityInfo
import com.example.panelceviri.domain.reader.ReaderScreenOrientation
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReaderOrientationTest {

    @Test
    fun `yon enumlari ActivityInfo sabitlerine dogru eslenir`() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            ReaderScreenOrientation.DEFAULT.toActivityInfo(),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
            ReaderScreenOrientation.FREE.toActivityInfo(),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            ReaderScreenOrientation.PORTRAIT.toActivityInfo(),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            ReaderScreenOrientation.LANDSCAPE.toActivityInfo(),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            ReaderScreenOrientation.LOCKED_PORTRAIT.toActivityInfo(),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ReaderScreenOrientation.LOCKED_LANDSCAPE.toActivityInfo(),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT,
            ReaderScreenOrientation.REVERSE_PORTRAIT.toActivityInfo(),
        )
    }
}
