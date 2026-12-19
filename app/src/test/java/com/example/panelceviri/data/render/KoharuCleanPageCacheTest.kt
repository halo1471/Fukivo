package com.example.panelceviri.data.render

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.analysis.DetectionSettingsStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Koharu temiz sayfa önbelleği + köprü varsayılanları (Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KoharuCleanPageCacheTest {

    private lateinit var context: Context
    private lateinit var cache: KoharuCleanPageCache
    private lateinit var page: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cache = KoharuCleanPageCache(context)
        cache.clearAll()
        page = File(context.cacheDir, "page.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    }

    @Test
    fun `kaydedilen temiz sayfa okunur`() {
        val stored = cache.put(page.absolutePath, byteArrayOf(9, 9, 9))
        assertNotNull(stored)
        assertTrue(stored!!.isFile)
        assertEquals(stored, cache.get(page.absolutePath))
    }

    @Test
    fun `kaynak sayfa degisince onbellek gecersiz olur`() {
        assertNotNull(cache.put(page.absolutePath, byteArrayOf(9)))
        page.writeBytes(byteArrayOf(4, 5, 6, 7))
        assertNull(cache.get(page.absolutePath))
    }

    @Test
    fun `sayfa silme ve toplu temizleme`() {
        val other = File(context.cacheDir, "other.png").apply { writeBytes(byteArrayOf(1)) }
        val first = cache.put(page.absolutePath, byteArrayOf(1))!!
        val firstFull = cache.putFullRendered(page.absolutePath, byteArrayOf(3))!!
        val second = cache.put(other.absolutePath, byteArrayOf(2))!!
        cache.deleteForPages(listOf(page.absolutePath))
        assertFalse(first.exists())
        assertFalse(firstFull.exists())
        assertTrue(second.exists())
        cache.clearAll()
        assertFalse(second.exists())
    }

    @Test
    fun `bitmis render katmani ayri onbellekte tutulur ve birlikte silinir`() {
        val clean = cache.put(page.absolutePath, byteArrayOf(1))!!
        val full = cache.putFullRendered(page.absolutePath, byteArrayOf(2))!!
        assertTrue(full.isFile)
        assertEquals(full, cache.getFullRendered(page.absolutePath))
        assertEquals(clean, cache.get(page.absolutePath))
        // Temiz katman kaynak değişince geçersiz; render katmanı da aynı anahtarı kullanır.
        page.writeBytes(byteArrayOf(9, 9))
        assertNull(cache.get(page.absolutePath))
        assertNull(cache.getFullRendered(page.absolutePath))
    }

    @Test
    fun `koharu koprusu varsayilan kapali`() = runBlocking {
        val store = DetectionSettingsStore(context)
        assertFalse(store.koharuBridgeEnabledNow())
        assertEquals(DetectionSettingsStore.KOHARU_DEFAULT_URL, store.koharuBridgeUrlNow())
        assertEquals("", store.koharuBridgeTokenNow())
        // Tam mod ve okurken otomatik işleme varsayılan açık.
        assertTrue(store.koharuBridgeFullPipelineNow())
        assertTrue(store.koharuBridgeAutoOnReadNow())
    }
}
