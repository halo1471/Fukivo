package com.example.panelceviri.data.translation

import androidx.room.Room
import com.example.panelceviri.data.local.PanelCeviriDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class TranslationCacheFingerprintTest {

    @Test
    fun `ayni girdiler ayni anahtari uretir, parmak izi farki anahtari degistirir`() {
        val base = RoomTranslationCacheStore.cacheKey("hash1", "tr", "OPENAI:model:id")
        val again = RoomTranslationCacheStore.cacheKey("hash1", "tr", "OPENAI:model:id")
        assertEquals(base, again)

        val changedTemp = RoomTranslationCacheStore.cacheKey(
            "hash1", "tr", "OPENAI:model:id", fingerprint = "fp-temp",
        )
        val changedPrompt = RoomTranslationCacheStore.cacheKey(
            "hash1", "tr", "OPENAI:model:id", fingerprint = "fp-prompt",
        )
        assertNotEquals(base, changedTemp)
        assertNotEquals(base, changedPrompt)
        assertNotEquals(changedTemp, changedPrompt)
    }

    @Test
    fun `surum v5 olarak guncellendi`() {
        assertEquals("translate=v5", RoomTranslationCacheStore.CACHE_VERSION)
    }

    @Test
    fun `bellek ici depo sayfa hashine gore siler`() = runBlocking {
        val store = InMemoryTranslationCacheStore()
        store.put("k1", "hashA", "tr", "m", mapOf("1" to "bir"))
        store.put("k2", "hashB", "tr", "m", mapOf("1" to "iki"))
        store.deleteByPageHashes(listOf("hashA", "bos-hash"))
        assertNull(store.get("k1"))
        assertEquals("iki", store.get("k2")?.translations?.get("1"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomTranslationCacheDeleteTest {

    @Test
    fun `room depo bolum sayfalarinin onbellegini siler`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val store = RoomTranslationCacheStore(db.translationCacheDao())
            store.put("k1", "hashA", "tr", "m", mapOf("1" to "bir"))
            store.put("k2", "hashA", "tr", "m2", mapOf("1" to "bir2"))
            store.put("k3", "hashB", "tr", "m", mapOf("1" to "iki"))
            assertTrue(store.get("k1") != null)

            store.deleteByPageHashes(listOf("hashA"))

            assertNull(store.get("k1"))
            assertNull(store.get("k2"))
            assertEquals("iki", store.get("k3")?.translations?.get("1"))
        } finally {
            db.close()
        }
    }
}
