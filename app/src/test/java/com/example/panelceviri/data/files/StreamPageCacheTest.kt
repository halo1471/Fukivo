package com.example.panelceviri.data.files

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StreamPageCacheTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val key = ChapterCacheKey("eu.kanade.tachiyomi.extension.en.comix", "https://x.test/chapter/1")

    @Test
    fun `chapter key safe sourceId chapterUrl sha256 ve page index`() {
        val cache = newCache()
        val name = cache.chapterDirectoryName(key.sourceId, key.chapterUrl)

        assertEquals(64, name.length)
        assertTrue(name.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(name, cache.chapterDirectoryName(key.sourceId, key.chapterUrl))
        assertFalse(name == cache.chapterDirectoryName(key.sourceId + "x", key.chapterUrl))
        assertFalse(name == cache.chapterDirectoryName(key.sourceId, key.chapterUrl + "x"))
        assertFalse(name.contains("/"))
        assertFalse(name.contains(".."))
        assertEquals("page-0.jpg", cache.pageFileName(0, ImageFormat.JPEG))
        assertEquals("page-12.png", cache.pageFileName(12, ImageFormat.PNG))
    }

    @Test
    fun `store once temp sonra atomic final ve magic extension`() = runBlocking {
        val cache = newCache()
        val file = cache.store(key, pageIndex = 3, bytes = PNG_BYTES, format = ImageFormat.PNG)

        assertEquals("page-3.png", file.name)
        assertTrue(file.isFile)
        assertTrue(file.readBytes().contentEquals(PNG_BYTES))
        assertTrue(cache.findCachedPage(key, 3)?.isFile == true)
        assertNull(cache.findCachedPage(key, 4))
        assertTrue(file.parentFile!!.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `cache hit touch chapter timestamp`() = runBlocking {
        val cache = newCache()
        val directory = cache.chapterDirectory(key).apply { mkdirs() }
        val file = File(directory, cache.pageFileName(0, ImageFormat.PNG)).apply { writeBytes(PNG_BYTES) }
        val oldTime = System.currentTimeMillis() - 60_000
        directory.setLastModified(oldTime)

        val found = cache.findCachedPage(key, 0)

        assertEquals(file.absolutePath, found?.absolutePath)
        assertTrue(directory.lastModified() > oldTime)
    }

    @Test
    fun `invalid magic rejected`() = runBlocking {
        val cache = newCache()
        val result = runCatching { cache.store(key, 0, "not image".toByteArray(), ImageFormat.PNG) }
        assertTrue(result.isFailure)
    }

    @Test
    fun `hasCompleteCache 0 until pageCount ve partial`() = runBlocking {
        val cache = newCache()
        cache.store(key, 0, PNG_BYTES, ImageFormat.PNG)
        cache.store(key, 1, PNG_BYTES, ImageFormat.PNG)
        cache.store(key, 3, PNG_BYTES, ImageFormat.PNG)

        assertFalse(cache.hasCompleteCache(key, 4))
        cache.store(key, 2, PNG_BYTES, ImageFormat.PNG)
        assertTrue(cache.hasCompleteCache(key, 4))
        assertEquals(setOf(0, 1, 2, 3), cache.cachedPageIndices(key))
    }

    @Test
    fun `500MB constant`() {
        assertEquals(500L * 1024L * 1024L, StreamPageCache.MAX_STREAM_CACHE_BYTES)
    }

    @Test
    fun `LRU max asildiginda protected disi en eski silinir protected kalir total duser`() = runBlocking {
        val cache = newCache(maxBytes = 10_000L)
        val oldKey = key.copy(chapterUrl = "old")
        val recentKey = key.copy(chapterUrl = "recent")
        val protectedKey = key.copy(chapterUrl = "protected")
        val oldFile = createPaddedChapter(cache, oldKey, padding = 4_000)
        val recentFile = createPaddedChapter(cache, recentKey, padding = 4_000)
        val protectedFile = createPaddedChapter(cache, protectedKey, padding = 4_000)

        val now = System.currentTimeMillis()
        cache.chapterDirectory(oldKey).setLastModified(now - 30_000)
        cache.chapterDirectory(recentKey).setLastModified(now - 20_000)
        cache.chapterDirectory(protectedKey).setLastModified(now - 10_000)

        cache.trim(protectedKey = protectedKey)

        assertFalse(oldFile.parentFile!!.exists())
        assertTrue(recentFile.parentFile!!.exists())
        assertTrue(protectedFile.parentFile!!.exists())
    }

    @Test
    fun `trim protected aktif chapter silmez`() = runBlocking {
        val cache = newCache(maxBytes = 5_000L)
        val oldest = key.copy(chapterUrl = "oldest")
        val protectedKey = key.copy(chapterUrl = "protected")
        val newest = key.copy(chapterUrl = "newest")
        createPaddedChapter(cache, oldest, padding = 3_000)
        createPaddedChapter(cache, protectedKey, padding = 3_000)
        createPaddedChapter(cache, newest, padding = 3_000)

        val now = System.currentTimeMillis()
        cache.chapterDirectory(oldest).setLastModified(now - 30_000)
        cache.chapterDirectory(protectedKey).setLastModified(now - 20_000)
        cache.chapterDirectory(newest).setLastModified(now - 10_000)

        cache.trim(protectedKey = protectedKey)

        assertFalse(cache.chapterDirectory(oldest).exists())
        assertTrue(cache.chapterDirectory(protectedKey).exists())
    }

    @Test
    fun `cache hit timestamp update changes eviction order`() = runBlocking {
        val cache = newCache()
        val a = key.copy(chapterUrl = "a")
        val b = key.copy(chapterUrl = "b")
        createPaddedChapter(cache, a, padding = 3_000)
        createPaddedChapter(cache, b, padding = 3_000)

        val now = System.currentTimeMillis()
        cache.chapterDirectory(a).setLastModified(now - 30_000)
        cache.chapterDirectory(b).setLastModified(now - 20_000)

        val cached = cache.findCachedPage(a, 0)
        check(cached != null)
        assertTrue(cache.chapterDirectory(a).lastModified() > cache.chapterDirectory(b).lastModified())
    }

    @Test
    fun `clear stream root sadece cache silinir library file korunur`() = runBlocking {
        val cache = newCache()
        val streamFile = cache.store(key, 0, PNG_BYTES, ImageFormat.PNG)
        val libraryRoot = temporaryFolder.newFolder("library")
        val libraryFile = File(libraryRoot, "001.png").apply { writeBytes(PNG_BYTES) }

        cache.clear()

        assertFalse(streamFile.exists())
        assertTrue(libraryFile.isFile)
        assertEquals(0L, cache.sizeBytes())
    }

    private fun createPaddedChapter(cache: StreamPageCache, key: ChapterCacheKey, padding: Int): File {
        val directory = cache.chapterDirectory(key).apply { mkdirs() }
        val file = File(directory, cache.pageFileName(0, ImageFormat.PNG))
        file.writeBytes(PNG_BYTES + ByteArray(padding))
        return file
    }

    private fun newCache(maxBytes: Long = StreamPageCache.MAX_STREAM_CACHE_BYTES): StreamPageCache =
        StreamPageCache(temporaryFolder.newFolder("cache-${System.nanoTime()}"), maxBytes = maxBytes)

    private companion object {
        val PNG_BYTES = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 0,
        )
    }
}
