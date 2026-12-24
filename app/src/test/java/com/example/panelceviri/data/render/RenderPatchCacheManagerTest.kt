package com.example.panelceviri.data.render

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderPatchCacheManagerTest {

    private fun tempDir(): File = Files.createTempDirectory("render-cache-test").toFile()

    @Test
    fun `hash ayni girdide kararli farkli girdide farkli surum damgali`() {
        val a = RenderPatchCacheManager.inputHash("/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null)
        val b = RenderPatchCacheManager.inputHash("/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null)
        val c = RenderPatchCacheManager.inputHash("/p/1.jpg", 1, 0, 0, 10, 10, "baska", "AUTO", null)
        val d = RenderPatchCacheManager.inputHash("/p/1.jpg", 1, 0, 0, 10, 10, "metin", "TELEA", null)
        val e = RenderPatchCacheManager.inputHash("/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null, fontName = "SERIF")
        val f = RenderPatchCacheManager.inputHash(
            "/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null, minFontSizeSp = 8f, maxFontSizeSp = 18f,
        )
        assertEquals(a, b)
        assertFalse(a == c)
        assertFalse(a == d)
        assertFalse(a == e)
        assertFalse(a == f)
        // layout=v13 disk yaması layout=v14 ile yenilenmelidir.
        val previousLayout = RenderPatchCacheManager.inputHash(
            "/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null,
            version = "clean=v31|layout=v13|fallbackClean=v8",
        )
        assertFalse(a == previousLayout)
        assertEquals(64, a.length) // SHA-256 hex
    }

    @Test
    fun `yeni font adlari farkli inputHash uretir`() {
        val names = listOf("PATRICK_HAND", "COMIC_RELIEF", "BALSAMIQ_SANS", "ITIM")
        val hashes = names.map { name ->
            RenderPatchCacheManager.inputHash(
                "/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null, fontName = name,
            )
        }
        assertEquals(names.size, hashes.toSet().size)
    }

    @Test
    fun `custom font kimligi sadece aktifken hash degistirir`() {
        val builtIn = RenderPatchCacheManager.inputHash(
            "/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null,
            fontName = "PATRICK_HAND",
            fontIdentity = "",
        )
        val customActive = RenderPatchCacheManager.inputHash(
            "/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null,
            fontName = "CUSTOM",
            fontIdentity = "custom:custom_font.ttf:10:20",
        )
        val customActiveSamePath = RenderPatchCacheManager.inputHash(
            "/p/1.jpg", 1, 0, 0, 10, 10, "metin", "AUTO", null,
            fontName = "PATRICK_HAND",
            fontIdentity = "",
        )
        assertTrue(builtIn != customActive)
        assertEquals(builtIn, customActiveSamePath)
    }

    @Test
    fun `style yan dosyasi yazilip okunur stroke null korunur`() = runBlocking {
        val manager = RenderPatchCacheManager(tempDir())
        manager.putTextStyle("h1", 0xFFE55050.toInt(), 0xFFFFFFFF.toInt())
        manager.putTextStyle("h2", 0xFF111111.toInt(), null)
        assertEquals(
            0xFFE55050.toInt() to 0xFFFFFFFF.toInt(),
            manager.readTextStyle("h1"),
        )
        assertEquals(0xFF111111.toInt() to null, manager.readTextStyle("h2"))
        assertEquals(null, manager.readTextStyle("yok"))
        Unit
    }

    @Test
    fun `LRU 200MB sinirinda en eski dosyalari tahliye eder`() = runBlocking {
        val dir = tempDir()
        val manager = RenderPatchCacheManager(dir, maxBytes = 300)
        val payload = ByteArray(100) { 1 }
        manager.putBytes("h1", payload)
        Thread.sleep(5)
        manager.putBytes("h2", payload)
        Thread.sleep(5)
        manager.putBytes("h3", payload)
        // Toplam 300 = sınırda; 4. dosya h1'i tahliye etmeli.
        manager.putBytes("h4", payload)
        assertFalse("en eski h1 tahliye edilmeli", manager.fileFor("h1").exists())
        assertTrue(manager.fileFor("h2").exists())
        assertTrue(manager.fileFor("h4").exists())
        assertTrue(manager.totalBytes() <= 300)
        Unit
    }

    @Test
    fun `dosya silme yalnizca onbellek dizini ile sinirli`() = runBlocking {
        val dir = tempDir()
        val manager = RenderPatchCacheManager(dir)
        val inside = manager.putBytes("inx", ByteArray(4))
        val outside = File(tempDir(), "dis.webp").apply { writeBytes(byteArrayOf(1)) }

        manager.deleteFiles(listOf(inside.absolutePath, outside.absolutePath))

        assertFalse(inside.exists())
        assertTrue("dizin disindaki dosya silinmemeli", outside.exists())
        Unit
    }
}
