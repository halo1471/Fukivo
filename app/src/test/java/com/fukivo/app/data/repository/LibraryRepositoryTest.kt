package com.fukivo.app.data.repository

import com.fukivo.app.data.files.LibraryFileStore
import com.fukivo.app.data.local.ChapterDao
import com.fukivo.app.data.local.FolderDao
import com.fukivo.app.data.local.entity.ChapterEntity
import com.fukivo.app.data.local.entity.FolderEntity
import com.fukivo.app.domain.library.InvalidMoveException
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LibraryRepositoryTest {

    private lateinit var tempRoot: File
    private lateinit var libraryRoot: File
    private lateinit var folderDao: FakeFolderDao
    private lateinit var chapterDao: FakeChapterDao
    private lateinit var repository: LibraryRepositoryImpl

    @Before
    fun setUp() {
        tempRoot = File("build/tmp/library-tests/${UUID.randomUUID()}").apply { mkdirs() }
        libraryRoot = File(tempRoot, "library")
        folderDao = FakeFolderDao()
        chapterDao = FakeChapterDao()
        repository = LibraryRepositoryImpl(
            folderDao = folderDao,
            chapterDao = chapterDao,
            fileStore = LibraryFileStore(libraryRoot),
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun `renameFolder renames database record and physical directory`() = runBlocking {
        val folder = repository.createFolder(parentId = null, name = "Eski:Ad")
        assertEquals("EskiAd", folder.name)

        val page = File(libraryRoot, "EskiAd/bolum/01.jpg")
        page.parentFile?.mkdirs()
        page.writeText("page")

        val renamed = repository.renameFolder(folder.id, "Yeni/Ad")

        assertEquals("YeniAd", renamed.name)
        assertEquals("YeniAd", repository.getFolder(folder.id)?.name)
        assertFalse(File(libraryRoot, "EskiAd").exists())
        assertTrue(File(libraryRoot, "YeniAd/bolum/01.jpg").isFile)
    }

    @Test
    fun `renameFolder appends suffix when sibling name exists`() = runBlocking {
        repository.createFolder(parentId = null, name = "Seri")
        val other = repository.createFolder(parentId = null, name = "Diğer")

        val renamed = repository.renameFolder(other.id, "Seri")

        assertEquals("Seri (2)", renamed.name)
        assertTrue(File(libraryRoot, "Seri").isDirectory)
        assertTrue(File(libraryRoot, "Seri (2)").isDirectory)
        assertFalse(File(libraryRoot, "Diğer").exists())
    }

    @Test
    fun `createFolder appends suffix on name conflict`() = runBlocking {
        val first = repository.createFolder(parentId = null, name = "Seri")
        val second = repository.createFolder(parentId = null, name = "Seri")
        val third = repository.createFolder(parentId = null, name = "Seri")

        assertEquals("Seri", first.name)
        assertEquals("Seri (2)", second.name)
        assertEquals("Seri (3)", third.name)
        assertTrue(File(libraryRoot, "Seri (2)").isDirectory)
        assertTrue(File(libraryRoot, "Seri (3)").isDirectory)
    }

    @Test
    fun `moveFolders moves folder and its files under target folder`() = runBlocking {
        val source = repository.createFolder(parentId = null, name = "A")
        val target = repository.createFolder(parentId = null, name = "B")
        val child = repository.createFolder(parentId = source.id, name = "C")

        val page = File(libraryRoot, "A/C/bolum/01.jpg")
        page.parentFile?.mkdirs()
        page.writeText("page")

        repository.moveFolders(setOf(child.id), target.id)

        val moved = repository.getFolder(child.id)
        assertEquals(target.id, moved?.parentId)
        assertTrue(File(libraryRoot, "B/C/bolum/01.jpg").isFile)
        assertFalse(File(libraryRoot, "A/C").exists())
    }

    @Test
    fun `moveFolders rejects moving folder into its own descendant`() = runBlocking {
        val root = repository.createFolder(parentId = null, name = "A")
        val child = repository.createFolder(parentId = root.id, name = "B")
        val grandChild = repository.createFolder(parentId = child.id, name = "C")

        val error = runCatching {
            repository.moveFolders(setOf(root.id), grandChild.id)
        }.exceptionOrNull()

        assertTrue(error is InvalidMoveException)
        assertNull(repository.getFolder(root.id)?.parentId)
        assertTrue(File(libraryRoot, "A/B/C").isDirectory)
    }

    @Test
    fun `moveFolders rejects moving folder into itself`() = runBlocking {
        val folder = repository.createFolder(parentId = null, name = "A")

        val error = runCatching {
            repository.moveFolders(setOf(folder.id), folder.id)
        }.exceptionOrNull()

        assertTrue(error is InvalidMoveException)
    }

    @Test
    fun `moveFolders appends suffix when target already has same name`() = runBlocking {
        val first = repository.createFolder(parentId = null, name = "A")
        val second = repository.createFolder(parentId = null, name = "B")
        repository.createFolder(parentId = first.id, name = "Seri")
        val moving = repository.createFolder(parentId = second.id, name = "Seri")

        repository.moveFolders(setOf(moving.id), first.id)

        val moved = repository.getFolder(moving.id)
        assertEquals(first.id, moved?.parentId)
        assertEquals("Seri (2)", moved?.name)
        assertTrue(File(libraryRoot, "A/Seri (2)").isDirectory)
        assertTrue(File(libraryRoot, "A/Seri").isDirectory)
    }

    @Test
    fun `deleteFolders removes folder and contents from disk`() = runBlocking {
        val folder = repository.createFolder(parentId = null, name = "Silinecek")
        val child = repository.createFolder(parentId = folder.id, name = "Bolum")
        val page = File(libraryRoot, "Silinecek/Bolum/01.jpg")
        page.parentFile?.mkdirs()
        page.writeText("page")

        repository.deleteFolders(setOf(folder.id))

        assertNull(repository.getFolder(folder.id))
        assertNull(repository.getFolder(child.id))
        assertFalse(File(libraryRoot, "Silinecek").exists())
    }

    private class FakeFolderDao : FolderDao {
        private val folders = linkedMapOf<Long, FolderEntity>()
        private val revision = MutableStateFlow(0)
        private var nextId = 1L

        override fun observeChildren(parentId: Long?): Flow<List<FolderEntity>> =
            revision.map {
                folders.values
                    .filter { it.parentId == parentId }
                    .sortedBy { it.name.lowercase() }
            }

        override fun observeAll(): Flow<List<FolderEntity>> =
            revision.map { folders.values.toList() }

        override suspend fun getById(id: Long): FolderEntity? = folders[id]

        override suspend fun getRootByName(name: String): FolderEntity? =
            folders.values.firstOrNull { it.parentId == null && it.name == name }

        override suspend fun getChildren(parentId: Long?): List<FolderEntity> =
            folders.values.filter { it.parentId == parentId }

        override suspend fun getAllOnce(): List<FolderEntity> = folders.values.toList()

        override suspend fun insert(folder: FolderEntity): Long {
            val id = nextId++
            folders[id] = folder.copy(id = id)
            revision.value++
            return id
        }

        override suspend fun update(folder: FolderEntity) {
            folders[folder.id] = folder
            revision.value++
        }

        override suspend fun deleteById(id: Long) {
            val toRemove = mutableSetOf(id)
            var changed = true
            while (changed) {
                changed = false
                folders.values.forEach { folder ->
                    if (folder.parentId in toRemove && toRemove.add(folder.id)) {
                        changed = true
                    }
                }
            }
            toRemove.forEach(folders::remove)
            revision.value++
        }
    }

    private class FakeChapterDao : ChapterDao {
        private val chapters = linkedMapOf<Long, ChapterEntity>()
        private val revision = MutableStateFlow(0)
        private var nextId = 1L

        override fun observeByFolder(folderId: Long): Flow<List<ChapterEntity>> =
            revision.map {
                chapters.values
                    .filter { it.folderId == folderId }
                    .sortedBy { it.title.lowercase() }
            }

        override suspend fun getByFolder(folderId: Long): List<ChapterEntity> =
            chapters.values.filter { it.folderId == folderId }

        override suspend fun getById(id: Long): ChapterEntity? = chapters[id]

        override suspend fun getByStatuses(statuses: List<String>): List<ChapterEntity> =
            chapters.values.filter { it.status in statuses }

        override suspend fun getBySourceUrl(sourceUrl: String): ChapterEntity? =
            chapters.values.firstOrNull { it.sourceUrl == sourceUrl }

        override suspend fun getByChapterUrl(chapterUrl: String): ChapterEntity? =
            chapters.values.firstOrNull { it.chapterUrl == chapterUrl }

        override fun observeChapterUrlsByManga(mangaUrl: String): Flow<List<String>> =
            revision.map {
                chapters.values
                    .filter { it.mangaUrl == mangaUrl }
                    .mapNotNull { it.chapterUrl }
            }

        override fun observeByMangaUrl(mangaUrl: String): Flow<List<ChapterEntity>> =
            revision.map {
                chapters.values.filter { it.mangaUrl == mangaUrl && it.chapterUrl != null }
            }

        override suspend fun insert(chapter: ChapterEntity): Long {
            val id = nextId++
            chapters[id] = chapter.copy(id = id)
            revision.value++
            return id
        }

        override suspend fun insertAll(chapters: List<ChapterEntity>): List<Long> =
            chapters.map { insert(it) }

        override suspend fun update(chapter: ChapterEntity) {
            chapters[chapter.id] = chapter
            revision.value++
        }

        override suspend fun delete(chapter: ChapterEntity) {
            chapters.remove(chapter.id)
            revision.value++
        }

        override suspend fun deleteById(id: Long) {
            chapters.remove(id)
            revision.value++
        }

        override suspend fun deleteByFolder(folderId: Long) {
            chapters.values.removeAll { it.folderId == folderId }
            revision.value++
        }

        override fun observeById(id: Long): Flow<ChapterEntity?> =
            revision.map { chapters[id] }

        override suspend fun updateStatus(id: Long, status: String) {
            chapters[id]?.let { chapters[id] = it.copy(status = status) }
            revision.value++
        }
    }
}
