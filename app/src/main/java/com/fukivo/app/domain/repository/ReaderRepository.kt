package com.fukivo.app.domain.repository

import com.fukivo.app.domain.model.Chapter
import com.fukivo.app.domain.model.Page

/** Okuyucu ekranı için bölüm, sayfa ve komşu bölüm erişimi. */
interface ReaderRepository {

    suspend fun getChapter(chapterId: Long): Chapter?

    /** Bölümün sayfaları, `index` sırasına göre. */
    suspend fun getPages(chapterId: Long): List<Page>

    /** Aynı klasördeki bölümler; kütüphanedeki sıralama korunur. */
    suspend fun getSiblingChapters(chapterId: Long): List<Chapter>
}
