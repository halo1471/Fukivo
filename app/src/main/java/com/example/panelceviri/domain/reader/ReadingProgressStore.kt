package com.example.panelceviri.domain.reader

/** Bölüm başına son okunan sayfa index'ini saklar. */
interface ReadingProgressStore {

    /** [chapterId] için son sayfa index'i (0 tabanlı); kayıt yoksa null. */
    suspend fun lastIndex(chapterId: Long): Int?

    /** [chapterId] için [lastIndex] kaydeder/üzerine yazar. */
    suspend fun saveLastIndex(chapterId: Long, lastIndex: Int)
}

/** Birim testler için bellek içi uygulama. */
class InMemoryReadingProgressStore : ReadingProgressStore {
    private val data = mutableMapOf<Long, Int>()

    override suspend fun lastIndex(chapterId: Long): Int? = data[chapterId]

    override suspend fun saveLastIndex(chapterId: Long, lastIndex: Int) {
        data[chapterId] = lastIndex.coerceAtLeast(0)
    }
}
