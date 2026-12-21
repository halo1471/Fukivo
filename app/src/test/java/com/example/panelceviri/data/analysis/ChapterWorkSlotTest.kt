package com.example.panelceviri.data.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterWorkSlotTest {

    @Test
    fun `yerel is baslarken ayni bolumdeki koharu iptal edilir`() {
        val decision = switchChapterWork(
            current = ChapterWorkSlot(7L, ChapterWorkEngine.KOHARU),
            incoming = ChapterWorkSlot(7L, ChapterWorkEngine.LOCAL),
        )
        assertEquals(ChapterWorkSlot(7L, ChapterWorkEngine.LOCAL), decision.slot)
        assertEquals(ChapterWorkEngine.KOHARU, decision.engineToCancel)
    }

    @Test
    fun `koharu baslarken ayni bolumdeki yerel is iptal edilir`() {
        val decision = switchChapterWork(
            current = ChapterWorkSlot(7L, ChapterWorkEngine.LOCAL),
            incoming = ChapterWorkSlot(7L, ChapterWorkEngine.KOHARU),
        )
        assertEquals(ChapterWorkEngine.LOCAL, decision.engineToCancel)
    }

    @Test
    fun `farkli bolum veya ayni motor iptal uretmez`() {
        assertNull(
            switchChapterWork(
                current = ChapterWorkSlot(7L, ChapterWorkEngine.KOHARU),
                incoming = ChapterWorkSlot(8L, ChapterWorkEngine.LOCAL),
            ).engineToCancel,
        )
        assertNull(
            switchChapterWork(
                current = ChapterWorkSlot(7L, ChapterWorkEngine.KOHARU),
                incoming = ChapterWorkSlot(7L, ChapterWorkEngine.KOHARU),
            ).engineToCancel,
        )
        assertNull(
            switchChapterWork(
                current = null,
                incoming = ChapterWorkSlot(7L, ChapterWorkEngine.LOCAL),
            ).engineToCancel,
        )
    }
}
