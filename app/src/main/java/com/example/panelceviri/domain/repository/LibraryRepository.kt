package com.example.panelceviri.domain.repository

import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Folder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Kütüphane kartlarında gösterilen bölüm kapağı (ilk sayfa yolu). */
data class ChapterCover(
    val chapterId: Long,
    val folderId: Long,
    val path: String,
)

/**
 * Kütüphane klasörleri ve bölümleri için veri erişim sözleşmesi.
 */
interface LibraryRepository {

    fun observeFolders(parentId: Long?): Flow<List<Folder>>

    fun observeAllFolders(): Flow<List<Folder>>

    fun observeChapters(folderId: Long): Flow<List<Chapter>>

    /** Her bölümün ilk sayfa yolu; desteklemeyen uygulamalar boş döner. */
    fun observeChapterCovers(): Flow<List<ChapterCover>> = flowOf(emptyList())

    /**
     * Belirli bir seri adresine ait indirilmis bolumleri izler. Eslesme
     * `(sourceId + chapterUrl)` ikilisiyle yapilir; ayni URL farkli
     * kaynaklarda karismaz.
     */
    fun observeDownloadedChapters(mangaUrl: String): Flow<List<Chapter>>

    suspend fun getFolder(folderId: Long): Folder?

    /** Bir klasörün kökten kendisine kadar ad zincirini döndürür. */
    suspend fun getFolderPathNames(folderId: Long?): List<String>

    /** Aynı kaynak URL ile kayıtlı bölümü bulur (yinelenen indirme uyarısı için). */
    suspend fun findChapterBySourceUrl(sourceUrl: String): Chapter?

    /** Kök seviyede [name] klasörünü bulur, yoksa oluşturur. */
    suspend fun ensureRootFolder(name: String): Folder

    suspend fun createFolder(parentId: Long?, name: String): Folder

    /**
     * Klasörü diskte ve veritabanında yeniden adlandırır. İsim çakışırsa "(2)" gibi ek alır.
     */
    suspend fun renameFolder(folderId: Long, newName: String): Folder

    /**
     * Klasörleri fiziksel olarak taşır. Kendi altına taşıma [IllegalArgumentException] ile engellenir.
     */
    suspend fun moveFolders(folderIds: Set<Long>, targetParentId: Long?)

    /**
     * Klasörleri içerikleriyle birlikte diskten ve veritabanından siler.
     */
    suspend fun deleteFolders(folderIds: Set<Long>)

    /** Bölümü diskte ve veritabanında yeniden adlandırır. Çakışma "(2)" ek alır. */
    suspend fun renameChapter(chapterId: Long, newName: String): Chapter

    /** Bölümü içerikleriyle birlikte diskten ve veritabanından siler. */
    suspend fun deleteChapter(chapterId: Long)

    /** Birden çok bölümü içerikleriyle birlikte diskten ve veritabanından siler. */
    suspend fun deleteChapters(chapterIds: Set<Long>)

    /** Bölüm(leri) başka klasöre taşır; disk + DB `folderId` + sayfa yolları güncellenir. */
    suspend fun moveChapters(chapterIds: Set<Long>, targetParentId: Long?)
}
