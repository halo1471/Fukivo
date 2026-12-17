package com.example.panelceviri.ml.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADIM A1: LaMa ön/son işleme saf mantığı (JVM). */
class LamaInpaintEngineTest {

    @Test
    fun `mergeMasked yalniz maskeli pikselleri degistirir`() {
        val original = intArrayOf(1, 2, 3, 4)
        val lama = intArrayOf(10, 20, 30, 40)
        val mask = booleanArrayOf(false, true, false, true)
        val merged = LamaInpaintEngine.mergeMasked(original, lama, mask)
        assertEquals(1, merged[0])
        assertEquals(20, merged[1])
        assertEquals(3, merged[2])
        assertEquals(40, merged[3])
    }

    @Test
    fun `dilateMaskKeepWall maskeyi genisletir ama duvar piksellerini korur`() {
        val width = 5
        val height = 5
        val mask = BooleanArray(width * height).apply { this[2 * width + 2] = true }
        val wall = BooleanArray(width * height).apply { this[2 * width + 3] = true }
        val out = LamaInpaintEngine.dilateMaskKeepWall(mask, wall, width, height, radius = 1)
        assertTrue("merkez maskeli", out[2 * width + 2])
        assertTrue("sol komsu genisledi", out[2 * width + 1])
        assertTrue("ust komsu genisledi", out[1 * width + 2])
        assertFalse("duvar asla maskelenmez", out[2 * width + 3])
    }

    @Test
    fun `dilateMaskKeepWall radius sifirda maskeyi daraltir`() {
        val mask = BooleanArray(4).apply { this[1] = true; this[2] = true }
        val wall = BooleanArray(4).apply { this[2] = true }
        val out = LamaInpaintEngine.dilateMaskKeepWall(mask, wall, 2, 2, radius = 0)
        assertTrue(out[1])
        assertFalse(out[2])
    }
}
