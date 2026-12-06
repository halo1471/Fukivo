package com.example.panelceviri.extension

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibVersionTest {

    @Test
    fun `parses dotted text version`() {
        assertEquals(LibVersion(1, 6), LibVersion.parse("1.6"))
    }

    @Test
    fun `parses float metadata through toString`() {
        // Bundle.getFloat -> Float; metne cevrilip tam sayi olarak ayristirilir.
        assertEquals(LibVersion(1, 6), LibVersion.parse(1.6f))
    }

    @Test
    fun `minor is parsed as an integer not a float`() {
        // Metin "1.60" ise minor 60'tir; Float gibi 1.6'ya indirgenmez ve desteklenmez.
        assertEquals(LibVersion(1, 60), LibVersion.parse("1.60"))
        assertFalse(LibVersion.parse("1.60")!! in LibVersion.SUPPORTED)

        // Float metadata 1.60f -> "1.6" metnine cevrilir; dogru okuma budur.
        assertEquals(LibVersion(1, 6), LibVersion.parse(1.60f))

        assertEquals(LibVersion(1, 0), LibVersion.parse("1"))
    }

    @Test
    fun `only lib 1_6 is supported`() {
        assertEquals(setOf(LibVersion(1, 6)), LibVersion.SUPPORTED)

        assertTrue(LibVersion.parse("1.6")!! in LibVersion.SUPPORTED)
        assertFalse(LibVersion.parse("1.4")!! in LibVersion.SUPPORTED)
        assertFalse(LibVersion.parse("1.5")!! in LibVersion.SUPPORTED)
        assertFalse(LibVersion.parse("1.7")!! in LibVersion.SUPPORTED)
        assertFalse(LibVersion.parse("2.0")!! in LibVersion.SUPPORTED)
    }

    @Test
    fun `invalid values are rejected`() {
        assertNull(LibVersion.parse(null))
        assertNull(LibVersion.parse(""))
        assertNull(LibVersion.parse("   "))
        assertNull(LibVersion.parse("abc"))
        assertNull(LibVersion.parse("x1.6"))
    }

    @Test
    fun `comparison is integer based not float based`() {
        // Float karsilastirmasi 1.10 < 1.9 verirdi; tam sayi karsilastirmasi dogru sonucu verir.
        val minorTen = LibVersion.parse("1.10")!!
        val minorNine = LibVersion.parse("1.9")!!

        assertTrue(minorTen > minorNine)
        assertEquals(1, minorTen.major)
        assertEquals(10, minorTen.minor)
    }
}
