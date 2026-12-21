package com.example.panelceviri.data.analysis

/** Bir bölümde ilerleme çubuğu çizen motor. */
enum class ChapterWorkEngine { LOCAL, KOHARU }

/** Aynı bölümde aktif tek iş: motor + bölüm kimliği. */
data class ChapterWorkSlot(val chapterId: Long, val engine: ChapterWorkEngine)

data class ChapterWorkSwitch(
    val slot: ChapterWorkSlot,
    val engineToCancel: ChapterWorkEngine?,
)

/**
 * Yeni iş başlarken aynı bölümdeki diğer motorun iptal edilmesini kararlaştırır.
 * Farklı bölümdeki iş etkilenmez; aynı motorun devamı da iptal üretmez.
 */
fun switchChapterWork(current: ChapterWorkSlot?, incoming: ChapterWorkSlot): ChapterWorkSwitch {
    val other = current?.takeIf {
        it.chapterId == incoming.chapterId && it.engine != incoming.engine
    }
    return ChapterWorkSwitch(slot = incoming, engineToCancel = other?.engine)
}
