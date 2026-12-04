package com.example.panelceviri.domain.reader

import com.example.panelceviri.domain.model.Chapter

/**
 * Aynı klasördeki bölümler arasında gezinme. Bölümler verilen sırada
 * (kütüphanedeki sıralama) tutulur; sonraki/önceki saf hesaplanır ve
 * yalnızca aynı klasördeki bölümler dikkate alınır.
 */
object ChapterNavigator {

    fun findNext(chapters: List<Chapter>, currentChapterId: Long): Chapter? {
        val ordered = siblings(chapters, currentChapterId)
        val currentIndex = ordered.indexOfFirst { it.id == currentChapterId }
        if (currentIndex < 0) return null
        return ordered.getOrNull(currentIndex + 1)
    }

    fun findPrevious(chapters: List<Chapter>, currentChapterId: Long): Chapter? {
        val ordered = siblings(chapters, currentChapterId)
        val currentIndex = ordered.indexOfFirst { it.id == currentChapterId }
        if (currentIndex <= 0) return null
        return ordered.getOrNull(currentIndex - 1)
    }

    /** Aynı klasördeki bölümleri seçer; [currentChapterId] içermeyebilir. */
    fun siblings(chapters: List<Chapter>, currentChapterId: Long): List<Chapter> {
        val current = chapters.firstOrNull { it.id == currentChapterId } ?: return emptyList()
        return chapters.filter { it.folderId == current.folderId }
    }
}
