package com.example.panelceviri.domain.reader

import com.example.panelceviri.data.local.ReadingProgressDao
import com.example.panelceviri.data.local.entity.ReadingProgressEntity
import com.example.panelceviri.data.reader.RoomReadingProgressStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingProgressStoreTest {

    @Test
    fun `saveLastIndex then lastIndex returns saved value`() = runBlocking {
        val store = RoomReadingProgressStore(FakeReadingProgressDao())

        assertNull(store.lastIndex(chapterId = 1))
        store.saveLastIndex(chapterId = 1, lastIndex = 12)
        assertEquals(12, store.lastIndex(chapterId = 1))

        store.saveLastIndex(chapterId = 1, lastIndex = 34)
        assertEquals(34, store.lastIndex(chapterId = 1))
    }

    @Test
    fun `progress is per chapter`() = runBlocking {
        val store = RoomReadingProgressStore(FakeReadingProgressDao())

        store.saveLastIndex(chapterId = 1, lastIndex = 5)
        store.saveLastIndex(chapterId = 2, lastIndex = 7)

        assertEquals(5, store.lastIndex(1))
        assertEquals(7, store.lastIndex(2))
    }

    @Test
    fun `negative index is clamped to zero`() = runBlocking {
        val store = RoomReadingProgressStore(FakeReadingProgressDao())
        store.saveLastIndex(chapterId = 1, lastIndex = -3)
        assertEquals(0, store.lastIndex(1))
    }

    @Test
    fun `inMemory store saves and restores`() = runBlocking {
        val store = InMemoryReadingProgressStore()
        store.saveLastIndex(9, 4)
        assertEquals(4, store.lastIndex(9))
        assertNull(store.lastIndex(8))
    }

    private class FakeReadingProgressDao : ReadingProgressDao {
        private val data = mutableMapOf<Long, Int>()

        override suspend fun getLastIndex(chapterId: Long): Int? = data[chapterId]

        override suspend fun upsert(progress: ReadingProgressEntity) {
            data[progress.chapterId] = progress.lastIndex
        }
    }
}
