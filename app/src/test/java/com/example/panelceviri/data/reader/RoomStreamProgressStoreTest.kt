package com.example.panelceviri.data.reader

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.domain.reader.StreamProgress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomStreamProgressStoreTest {

    private lateinit var db: PanelCeviriDatabase
    private lateinit var store: RoomStreamProgressStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java).build()
        store = RoomStreamProgressStore(db.streamProgressDao())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `sourceId chapterUrl key progress read write observe completed updatedAt`() = runBlocking {
        val progress = StreamProgress(
            sourceId = "pkg.test",
            chapterUrl = "https://x.test/chapter",
            mangaUrl = "https://x.test/manga",
            lastPageIndex = 4,
            pageCount = 10,
            completed = false,
            updatedAt = 1234L,
        )

        store.save(progress)

        assertEquals(progress, store.get(progress.sourceId, progress.chapterUrl))
        assertEquals(listOf(progress), store.observeAll().first())
        assertEquals(null, store.get(progress.sourceId, progress.chapterUrl + "x"))

        val updated = progress.copy(lastPageIndex = 9, completed = true, updatedAt = 5678L)
        store.save(updated)
        assertEquals(updated, store.get(progress.sourceId, progress.chapterUrl))
        assertEquals(1, store.observeAll().first().size)
    }
}
