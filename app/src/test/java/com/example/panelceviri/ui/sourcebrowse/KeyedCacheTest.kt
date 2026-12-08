package com.example.panelceviri.ui.sourcebrowse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class KeyedCacheTest {

    @Test
    fun `ayni anahtar icin tek ornek olusturulur`() {
        var created = 0
        val cache = KeyedCache<String, Any>()

        val first = cache.getOrCreate("kaynak-1") {
            created += 1
            Any()
        }
        val second = cache.getOrCreate("kaynak-1") {
            created += 1
            Any()
        }

        assertSame(first, second)
        assertEquals(1, created)
        assertEquals(1, cache.size())
    }

    @Test
    fun `farkli anahtarlar ayri ornek alir`() {
        var created = 0
        val cache = KeyedCache<String, Any>()

        val first = cache.getOrCreate("a") {
            created += 1
            Any()
        }
        val second = cache.getOrCreate("b") {
            created += 1
            Any()
        }

        assertNotSame(first, second)
        assertEquals(2, created)
        assertEquals(2, cache.size())
    }

    @Test
    fun `remove yalnizca verilen anahtar referanslarini kaldirir`() {
        val cache = KeyedCache<Long, Any>()
        cache.getOrCreate(1L) { Any() }
        val kept = cache.getOrCreate(2L) { Any() }
        cache.getOrCreate(3L) { Any() }

        cache.remove(setOf(1L, 3L))

        assertEquals(1, cache.size())
        assertSame(kept, cache.getOrCreate(2L) { Any() })
    }
}
