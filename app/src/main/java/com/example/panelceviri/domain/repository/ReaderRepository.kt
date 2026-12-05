package com.example.panelceviri.domain.repository

import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Page

/** Okuyucu ekranı için bölüm, sayfa ve komşu bölüm erişimi. */
interface ReaderRepository {

    suspend fun getChapter(chapterId: Long): Chapter?

    /** Bölümün sayfaları, `index` sırasına göre. */
    suspend fun getPages(chapterId: Long): List<Page>

    /** Aynı klasördeki bölümler; kütüphanedeki sıralama korunur. */
    suspend fun getSiblingChapters(chapterId: Long): List<Chapter>
}
