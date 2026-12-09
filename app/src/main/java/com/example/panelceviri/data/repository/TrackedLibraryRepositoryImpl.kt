package com.example.panelceviri.data.repository

import androidx.room.withTransaction
import com.example.panelceviri.data.local.LibraryCategoryDao
import com.example.panelceviri.data.local.LibraryMangaDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.ReadingHistoryDao
import com.example.panelceviri.data.local.SourceChapterDao
import com.example.panelceviri.data.local.entity.LibraryCategoryEntity
import com.example.panelceviri.data.local.entity.LibraryMangaCategoryEntity
import com.example.panelceviri.data.local.entity.LibraryMangaEntity
import com.example.panelceviri.data.local.entity.SourceChapterEntity
import com.example.panelceviri.domain.model.LibraryCategory
import com.example.panelceviri.domain.model.LibraryMangaCard
import com.example.panelceviri.domain.model.LibraryUpdate
import com.example.panelceviri.domain.model.SourceChapter
import com.example.panelceviri.domain.model.SourceChapterDraft
import com.example.panelceviri.domain.model.TrackedManga
import com.example.panelceviri.domain.model.TrackedMangaDraft
import com.example.panelceviri.domain.repository.TrackedLibraryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

class TrackedLibraryRepositoryImpl(
    private val database: PanelCeviriDatabase,
    private val mangaDao: LibraryMangaDao,
    private val categoryDao: LibraryCategoryDao,
    private val chapterDao: SourceChapterDao,
    private val historyDao: ReadingHistoryDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : TrackedLibraryRepository {

    private val defaultCategoryMutex = Mutex()

    override fun observeCategories(): Flow<List<LibraryCategory>> =
        categoryDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeCards(): Flow<List<LibraryMangaCard>> = combine(
        mangaDao.observeAll(),
        categoryDao.observeLinks(),
        chapterDao.observeUnreadCounts(),
        historyDao.observeAll(),
    ) { mangas, links, unread, history ->
        val categoriesByManga = links.groupBy { it.mangaId }
            .mapValues { (_, values) -> values.mapTo(linkedSetOf()) { it.categoryId } }
        val unreadByManga = unread.associate { it.mangaId to it.unread }
        val lastReadByManga = buildMap<Long, Long> {
            val byKey = mangas.associateBy { it.id }
            history.forEach { entry ->
                val match = byKey.values.firstOrNull {
                    it.sourceId == entry.sourceId && it.mangaUrl == entry.mangaUrl
                } ?: return@forEach
                val previous = this[match.id]
                if (previous == null || entry.readAt > previous) this[match.id] = entry.readAt
            }
        }
        mangas.map { manga ->
            LibraryMangaCard(
                manga = manga.toDomain(),
                categoryIds = categoriesByManga[manga.id].orEmpty(),
                unreadCount = unreadByManga[manga.id] ?: 0,
                lastReadAt = lastReadByManga[manga.id],
            )
        }
    }

    override fun observeByKey(sourceId: String, mangaUrl: String): Flow<TrackedManga?> =
        mangaDao.observeByKey(sourceId, mangaUrl).map { it?.toDomain() }

    override fun observeChapters(mangaId: Long): Flow<List<SourceChapter>> =
        chapterDao.observeByManga(mangaId).map { list -> list.map { it.toDomain() } }

    override fun observeUpdates(): Flow<List<LibraryUpdate>> = combine(
        mangaDao.observeAll(),
        chapterDao.observeAll(),
    ) { mangas, chapters ->
        val mangaById = mangas.associateBy { it.id }
        chapters.mapNotNull { chapter ->
            val manga = mangaById[chapter.mangaId] ?: return@mapNotNull null
            if (chapter.discoveredAt <= manga.addedAt) return@mapNotNull null
            LibraryUpdate(chapter = chapter.toDomain(), manga = manga.toDomain())
        }
    }

    override suspend fun findCached(sourceRuntimeId: Long, mangaUrl: String): TrackedManga? =
        withContext(ioDispatcher) {
            mangaDao.getByRuntimeKey(sourceRuntimeId, mangaUrl)?.toDomain()
        }

    override suspend fun findTracked(sourceId: String, mangaUrl: String): TrackedManga? =
        withContext(ioDispatcher) {
            mangaDao.getByKey(sourceId, mangaUrl)?.toDomain()
        }

    override suspend fun ensureDefaultCategory(): LibraryCategory = withContext(ioDispatcher) {
        defaultCategoryMutex.withLock {
            categoryDao.getDefault()?.toDomain()
                ?: categoryDao.getByName(PanelCeviriDatabase.DEFAULT_CATEGORY_NAME)?.toDomain()
                ?: run {
                    val id = categoryDao.insert(
                        LibraryCategoryEntity(
                            name = PanelCeviriDatabase.DEFAULT_CATEGORY_NAME,
                            sortOrder = 0,
                            isDefault = true,
                        ),
                    )
                    categoryDao.getById(id)!!.toDomain()
                }
        }
    }

    override suspend fun createCategory(name: String): LibraryCategory = withContext(ioDispatcher) {
        val clean = cleanCategoryName(name)
        require(!clean.equals(PanelCeviriDatabase.DEFAULT_CATEGORY_NAME, ignoreCase = true)) {
            "Varsayılan kategori adı kullanılamaz"
        }
        require(categoryDao.getByName(clean) == null) { "Bu ada sahip kategori var" }
        val maxOrder = categoryDao.getAll().maxOfOrNull { it.sortOrder } ?: 0
        val id = categoryDao.insert(
            LibraryCategoryEntity(name = clean, sortOrder = maxOrder + 1, isDefault = false),
        )
        categoryDao.getById(id)!!.toDomain()
    }

    override suspend fun renameCategory(id: Long, name: String) = withContext(ioDispatcher) {
        val category = categoryDao.getById(id) ?: throw IllegalArgumentException("Kategori bulunamadı")
        require(!category.isDefault) { "Varsayılan kategori yeniden adlandırılamaz" }
        val clean = cleanCategoryName(name)
        require(!clean.equals(PanelCeviriDatabase.DEFAULT_CATEGORY_NAME, ignoreCase = true)) {
            "Varsayılan kategori adı kullanılamaz"
        }
        val existing = categoryDao.getByName(clean)
        require(existing == null || existing.id == id) { "Bu ada sahip kategori var" }
        categoryDao.update(category.copy(name = clean))
    }

    override suspend fun deleteCategory(id: Long) = withContext(ioDispatcher) {
        database.withTransaction {
            val category = categoryDao.getById(id) ?: return@withTransaction
            require(!category.isDefault) { "Varsayılan kategori silinemez" }
            categoryDao.deleteLinksForCategory(id)
            categoryDao.deleteById(id)
            val default = categoryDao.getDefault()
                ?: categoryDao.getByName(PanelCeviriDatabase.DEFAULT_CATEGORY_NAME)
                ?: run {
                    val newId = categoryDao.insert(
                        LibraryCategoryEntity(
                            name = PanelCeviriDatabase.DEFAULT_CATEGORY_NAME,
                            sortOrder = 0,
                            isDefault = true,
                        ),
                    )
                    categoryDao.getById(newId)!!
                }
            val orphans = categoryDao.getMangaIdsWithoutCategory()
            if (orphans.isNotEmpty()) {
                categoryDao.insertLinks(orphans.map { LibraryMangaCategoryEntity(it, default.id) })
            }
        }
    }

    override suspend fun addManga(draft: TrackedMangaDraft, categoryIds: Set<Long>): Long =
        withContext(ioDispatcher) {
            database.withTransaction {
                val existing = mangaDao.getByKey(draft.sourceId, draft.mangaUrl)
                val id = if (existing != null) {
                    mangaDao.update(
                        existing.copy(
                            sourceRuntimeId = draft.sourceRuntimeId,
                            relativeUrl = draft.relativeUrl,
                            title = draft.title,
                            coverUrl = draft.coverUrl ?: existing.coverUrl,
                            author = draft.author ?: existing.author,
                            description = draft.description ?: existing.description,
                            status = draft.status,
                            genresJson = genresToJson(draft.genres),
                            sourceMissing = false,
                        ),
                    )
                    existing.id
                } else {
                    val timestamp = now()
                    mangaDao.insert(
                        LibraryMangaEntity(
                            sourceId = draft.sourceId,
                            sourceRuntimeId = draft.sourceRuntimeId,
                            mangaUrl = draft.mangaUrl,
                            relativeUrl = draft.relativeUrl,
                            title = draft.title,
                            coverUrl = draft.coverUrl,
                            author = draft.author,
                            description = draft.description,
                            status = draft.status,
                            genresJson = genresToJson(draft.genres),
                            addedAt = timestamp,
                            lastUpdatedAt = timestamp,
                        ),
                    )
                }
                setCategoriesInternal(id, categoryIds)
                id
            }
        }

    override suspend fun removeManga(mangaId: Long) = withContext(ioDispatcher) {
        mangaDao.deleteById(mangaId)
    }

    override suspend fun setCategories(mangaId: Long, categoryIds: Set<Long>) =
        withContext(ioDispatcher) {
            database.withTransaction { setCategoriesInternal(mangaId, categoryIds) }
        }

    override suspend fun setRead(chapterIds: Set<Long>, read: Boolean) = withContext(ioDispatcher) {
        chapterIds.forEach { chapterDao.setRead(it, read) }
    }

    override suspend fun setReadForManga(mangaId: Long, read: Boolean) = withContext(ioDispatcher) {
        chapterDao.setReadForManga(mangaId, read)
    }

    override suspend fun setReadByUrls(
        mangaId: Long,
        chapterUrls: Set<String>,
        read: Boolean,
    ) = withContext(ioDispatcher) {
        if (chapterUrls.isEmpty()) return@withContext
        chapterDao.setReadByUrls(mangaId, chapterUrls.toList(), read)
    }

    override suspend fun syncChapters(
        mangaId: Long,
        chapters: List<SourceChapterDraft>,
        discoveredAt: Long,
    ): Int = withContext(ioDispatcher) {
        if (chapters.isEmpty()) return@withContext 0
        val existingUrls = chapterDao.getByManga(mangaId).mapTo(mutableSetOf()) { it.chapterUrl }
        val newChapters = chapters
            .filter { it.chapterUrl.isNotBlank() && it.chapterUrl !in existingUrls }
            .distinctBy { it.chapterUrl }
            .map { draft ->
                SourceChapterEntity(
                    mangaId = mangaId,
                    chapterUrl = draft.chapterUrl,
                    relativeUrl = draft.relativeUrl,
                    name = draft.name,
                    chapterNumber = draft.chapterNumber,
                    dateUpload = draft.dateUpload,
                    scanlator = draft.scanlator,
                    read = false,
                    lastPageRead = 0,
                    discoveredAt = discoveredAt,
                    chapterMemo = draft.chapterMemo,
                )
            }
        if (newChapters.isEmpty()) return@withContext 0
        chapterDao.insertAll(newChapters)
        newChapters.size
    }

    override suspend fun attachDownloaded(
        mangaId: Long,
        chapterUrl: String,
        downloadedChapterId: Long?,
    ) = withContext(ioDispatcher) {
        chapterDao.attachDownloaded(mangaId, chapterUrl, downloadedChapterId)
    }

    override suspend fun getChaptersOnce(mangaId: Long): List<SourceChapter> =
        withContext(ioDispatcher) { chapterDao.getByManga(mangaId).map { it.toDomain() } }

    override suspend fun getCardOnce(mangaId: Long): LibraryMangaCard? = withContext(ioDispatcher) {
        val manga = mangaDao.getById(mangaId) ?: return@withContext null
        val categories = categoryDao.getLinksForManga(mangaId).mapTo(linkedSetOf()) { it.categoryId }
        val chapters = chapterDao.getByManga(mangaId)
        LibraryMangaCard(
            manga = manga.toDomain(),
            categoryIds = categories,
            unreadCount = chapters.count { !it.read },
            lastReadAt = historyDao.getByChapterId(chapters.firstOrNull()?.id ?: -1L)?.readAt,
        )
    }

    override suspend fun setSourceMissing(sourceId: String, missing: Boolean) =
        withContext(ioDispatcher) {
            mangaDao.setSourceMissing(sourceId, missing)
        }

    private suspend fun setCategoriesInternal(mangaId: Long, requested: Set<Long>) {
        val available = categoryDao.getAll().mapTo(mutableSetOf()) { it.id }
        val selected = requested.filterTo(linkedSetOf()) { it in available }
        val effective = if (selected.isEmpty()) {
            linkedSetOf(ensureDefaultCategoryInternal())
        } else {
            selected
        }
        categoryDao.deleteLinksForManga(mangaId)
        categoryDao.insertLinks(effective.map { LibraryMangaCategoryEntity(mangaId, it) })
    }

    private suspend fun ensureDefaultCategoryInternal(): Long {
        categoryDao.getDefault()?.let { return it.id }
        categoryDao.getByName(PanelCeviriDatabase.DEFAULT_CATEGORY_NAME)?.let { return it.id }
        return categoryDao.insert(
            LibraryCategoryEntity(
                name = PanelCeviriDatabase.DEFAULT_CATEGORY_NAME,
                sortOrder = 0,
                isDefault = true,
            ),
        )
    }

    private fun cleanCategoryName(name: String): String {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Kategori adı boş olamaz" }
        return clean
    }

    private fun LibraryMangaEntity.toDomain(): TrackedManga = TrackedManga(
        id = id,
        sourceId = sourceId,
        sourceRuntimeId = sourceRuntimeId,
        mangaUrl = mangaUrl,
        relativeUrl = relativeUrl,
        title = title,
        coverUrl = coverUrl,
        author = author,
        description = description,
        status = status,
        genres = genresFromJson(genresJson),
        addedAt = addedAt,
        lastUpdatedAt = lastUpdatedAt,
        lastCheckedAt = lastCheckedAt,
        updateFailCount = updateFailCount,
        sourceMissing = sourceMissing,
    )

    private fun LibraryCategoryEntity.toDomain(): LibraryCategory = LibraryCategory(
        id = id,
        name = name,
        sortOrder = sortOrder,
        isDefault = isDefault,
    )

    private fun SourceChapterEntity.toDomain(): SourceChapter = SourceChapter(
        id = id,
        mangaId = mangaId,
        chapterUrl = chapterUrl,
        relativeUrl = relativeUrl,
        name = name,
        chapterNumber = chapterNumber,
        dateUpload = dateUpload,
        scanlator = scanlator,
        read = read,
        lastPageRead = lastPageRead,
        discoveredAt = discoveredAt,
        downloadedChapterId = downloadedChapterId,
        chapterMemo = chapterMemo,
    )

    private fun genresToJson(genres: List<String>): String = JSONArray(genres).toString()

    private fun genresFromJson(raw: String): List<String> = runCatching {
        val array = JSONArray(raw)
        List(array.length()) { index -> array.optString(index) }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())
}
