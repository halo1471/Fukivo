package com.example.panelceviri.domain.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterAvailabilityTest {

    @Test
    fun `eklentisiz indirilmis bolum okunur ama indirilemez`() {
        val availability = ChapterAvailability.of(pageCount = 12, sourceInstalled = false)

        assertTrue("Indirilmis sayfalar eklenti olmadan okunmali", availability.canRead)
        assertFalse("Kaynak yokken yeniden indirilemez", availability.canDownload)
    }

    @Test
    fun `kaynak kuruluyken indirilebilir`() {
        val availability = ChapterAvailability.of(pageCount = 12, sourceInstalled = true)

        assertTrue(availability.canRead)
        assertTrue(availability.canDownload)
    }

    @Test
    fun `sayfasi olmayan bolum okunamaz`() {
        val availability = ChapterAvailability.of(pageCount = 0, sourceInstalled = true)

        assertFalse(availability.canRead)
        assertTrue(availability.canDownload)
    }
}
