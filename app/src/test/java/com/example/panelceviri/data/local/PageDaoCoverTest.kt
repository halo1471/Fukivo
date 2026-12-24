package com.example.panelceviri.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PageDaoCoverTest {

    private lateinit var db: PanelCeviriDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java).build()
    }

    @After
    fun tearDown() = db.close()

    private fun page(chapterId: Long, index: Int, path: String) = PageEntity(
        chapterId = chapterId,
        index = index,
        originalPath = path,
        width = 100,
        height = 200,
        hash = "hash-$chapterId-$index",
    )

    @Test
    fun `ilk sayfa kapak sorgusu her bolum icin en kucuk indexli yolu ve klasoru doner`() = runBlocking {
        val folderA = db.folderDao().insert(FolderEntity(parentId = null, name = "A", createdAt = 1))
        val folderB = db.folderDao().insert(FolderEntity(parentId = null, name = "B", createdAt = 2))
        val chapterOne = db.chapterDao().insert(
            ChapterEntity(folderId = folderA, title = "Bolum 2", status = "RAW", createdAt = 1),
        )
        val chapterTwo = db.chapterDao().insert(
            ChapterEntity(folderId = folderA, title = "Bolum 1", status = "RAW", createdAt = 2),
        )
        val chapterEmpty = db.chapterDao().insert(
            ChapterEntity(folderId = folderB, title = "Bos", status = "RAW", createdAt = 3),
        )

        db.pageDao().insertAll(
            listOf(
                page(chapterOne, 2, "/a/c1-2.jpg"),
                page(chapterOne, 0, "/a/c1-0.jpg"),
                page(chapterOne, 1, "/a/c1-1.jpg"),
                page(chapterTwo, 5, "/a/c2-5.jpg"),
            ),
        )

        val covers = db.pageDao().observeFirstPageCovers().first()

        assertEquals(
            listOf(
                ChapterCoverPath(chapterTwo, folderA, "/a/c2-5.jpg"),
                ChapterCoverPath(chapterOne, folderA, "/a/c1-0.jpg"),
            ),
            covers,
        )
        assertTrue(covers.none { it.chapterId == chapterEmpty })
    }

    @Test
    fun `sayfa eklenince kapak akisi guncellenir`() = runBlocking {
        val folder = db.folderDao().insert(FolderEntity(parentId = null, name = "A", createdAt = 1))
        val chapter = db.chapterDao().insert(
            ChapterEntity(folderId = folder, title = "Bolum", status = "RAW", createdAt = 1),
        )
        assertTrue(db.pageDao().observeFirstPageCovers().first().isEmpty())

        db.pageDao().insertAll(listOf(page(chapter, 0, "/a/first.jpg")))

        assertEquals(
            listOf(ChapterCoverPath(chapter, folder, "/a/first.jpg")),
            db.pageDao().observeFirstPageCovers().first(),
        )
    }
}
