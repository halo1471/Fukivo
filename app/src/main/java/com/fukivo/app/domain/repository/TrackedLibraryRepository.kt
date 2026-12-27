package com.fukivo.app.domain.repository

import com.fukivo.app.domain.model.LibraryCategory
import com.fukivo.app.domain.model.LibraryMangaCard
import com.fukivo.app.domain.model.LibraryUpdate
import com.fukivo.app.domain.model.SourceChapter
import com.fukivo.app.domain.model.SourceChapterDraft
import com.fukivo.app.domain.model.TrackedManga
import com.fukivo.app.domain.model.TrackedMangaDraft
import kotlinx.coroutines.flow.Flow

/** Takip edilen kutuphane, kategori ve kaynak bolumleri. */
interface TrackedLibraryRepository {

    fun observeCategories(): Flow<List<LibraryCategory>>

    fun observeCards(): Flow<List<LibraryMangaCard>>

    fun observeByKey(sourceId: String, mangaUrl: String): Flow<TrackedManga?>

    fun observeChapters(mangaId: Long): Flow<List<SourceChapter>>

    fun observeUpdates(): Flow<List<LibraryUpdate>>

    suspend fun findCached(sourceRuntimeId: Long, mangaUrl: String): TrackedManga?

    suspend fun findTracked(sourceId: String, mangaUrl: String): TrackedManga?

    /** `"Varsayılan"` kategorisini garanti eder; yoksa olusturur. */
    suspend fun ensureDefaultCategory(): LibraryCategory

    suspend fun createCategory(name: String): LibraryCategory

    suspend fun renameCategory(id: Long, name: String)

    /**
     * Kategoriyi siler. `"Varsayılan"` silinemez. Kategorisiz kalan seriler
     * ayni islem icinde varsayilan kategoriye baglanir.
     */
    suspend fun deleteCategory(id: Long)

    suspend fun addManga(draft: TrackedMangaDraft, categoryIds: Set<Long>): Long

    suspend fun removeManga(mangaId: Long)

    suspend fun setCategories(mangaId: Long, categoryIds: Set<Long>)

    suspend fun setRead(chapterIds: Set<Long>, read: Boolean)

    suspend fun setReadByUrls(mangaId: Long, chapterUrls: Set<String>, read: Boolean)

    suspend fun setReadForManga(mangaId: Long, read: Boolean)

    /**
     * Kaynak bolumlerini senkronize eder. Var olan okundu durumu ve indirme
     * bagi korunur; yalnizca yeni URL'ler eklenir. Yeni eklenen sayisini doner.
     */
    suspend fun syncChapters(
        mangaId: Long,
        chapters: List<SourceChapterDraft>,
        discoveredAt: Long,
    ): Int

    suspend fun attachDownloaded(mangaId: Long, chapterUrl: String, downloadedChapterId: Long?)

    suspend fun getChaptersOnce(mangaId: Long): List<SourceChapter>

    suspend fun getCardOnce(mangaId: Long): LibraryMangaCard?

    /** Eklentisi eksik olan kaynagin serilerini isaretler. */
    suspend fun setSourceMissing(sourceId: String, missing: Boolean)
}
