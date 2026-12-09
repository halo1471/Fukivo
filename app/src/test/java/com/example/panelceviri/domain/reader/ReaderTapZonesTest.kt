package com.example.panelceviri.domain.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTapZonesTest {

    private fun act(
        zone: ReaderTapZone = ReaderTapZone.KINDLE,
        invert: Boolean = false,
        rtl: Boolean = false,
        x: Float = 0.5f,
        y: Float = 0.5f,
        first: Boolean = false,
        last: Boolean = false,
        hasPrev: Boolean = true,
        hasNext: Boolean = true,
        warn: Boolean = false,
    ) = resolveReaderTapAction(
        zone = zone,
        invertTapZones = invert,
        isRtl = rtl,
        normalizedX = x,
        normalizedY = y,
        isFirstPage = first,
        isLastPage = last,
        hasPreviousChapter = hasPrev,
        hasNextChapter = hasNext,
        warnOnChapterTransition = warn,
    )

    @Test
    fun `Kapali her yerde arac cubugunu degistirir`() {
        assertEquals(ReaderTapAction.TOGGLE_CHROME, act(zone = ReaderTapZone.OFF, x = 0.05f))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, act(zone = ReaderTapZone.OFF, x = 0.95f, first = true, last = true))
    }

    @Test
    fun `Kindle sol orta sag ucleri ayirir`() {
        assertEquals(ReaderTapAction.PREVIOUS, act(x = 0.1f))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, act(x = 0.5f))
        assertEquals(ReaderTapAction.NEXT, act(x = 0.9f))
        // Y konumundan bagimsiz.
        assertEquals(ReaderTapAction.NEXT, act(x = 0.9f, y = 0.05f))
    }

    @Test
    fun `L bolgesi sol ve alti geri merkezi arac cubugu yapar`() {
        assertEquals(ReaderTapAction.PREVIOUS, act(zone = ReaderTapZone.L, x = 0.1f, y = 0.5f))
        assertEquals(ReaderTapAction.PREVIOUS, act(zone = ReaderTapZone.L, x = 0.9f, y = 0.9f))
        assertEquals(ReaderTapAction.NEXT, act(zone = ReaderTapZone.L, x = 0.9f, y = 0.1f))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, act(zone = ReaderTapZone.L, x = 0.5f, y = 0.5f))
    }

    @Test
    fun `Kenar yalnizca dis bantlari kullanir orta arac cubugudur`() {
        assertEquals(ReaderTapAction.PREVIOUS, act(zone = ReaderTapZone.EDGE, x = 0.05f))
        assertEquals(ReaderTapAction.NEXT, act(zone = ReaderTapZone.EDGE, x = 0.95f))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, act(zone = ReaderTapZone.EDGE, x = 0.5f, y = 0.1f))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, act(zone = ReaderTapZone.EDGE, x = 0.2f))
    }

    @Test
    fun `tersine cevirme ileri geriyi takas eder merkezi korur`() {
        assertEquals(ReaderTapAction.NEXT, act(x = 0.1f, invert = true))
        assertEquals(ReaderTapAction.PREVIOUS, act(x = 0.9f, invert = true))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, act(x = 0.5f, invert = true))
        assertEquals(
            ReaderTapAction.NEXT,
            act(zone = ReaderTapZone.EDGE, x = 0.05f, invert = true),
        )
    }

    @Test
    fun `RTL modu ileri geriyi ayna gibi takas eder`() {
        assertEquals(ReaderTapAction.NEXT, act(x = 0.1f, rtl = true))
        assertEquals(ReaderTapAction.PREVIOUS, act(x = 0.9f, rtl = true))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, act(x = 0.5f, rtl = true))
    }

    @Test
    fun `ilk ve son sayfa bolum eylemine donusur uyari onay ister`() {
        assertEquals(
            ReaderTapAction.PREVIOUS_CHAPTER,
            act(x = 0.1f, first = true, hasPrev = true, warn = false),
        )
        assertEquals(
            ReaderTapAction.CONFIRM_PREVIOUS_CHAPTER,
            act(x = 0.1f, first = true, hasPrev = true, warn = true),
        )
        assertEquals(ReaderTapAction.NONE, act(x = 0.1f, first = true, hasPrev = false))

        assertEquals(
            ReaderTapAction.NEXT_CHAPTER,
            act(x = 0.9f, last = true, hasNext = true, warn = false),
        )
        assertEquals(
            ReaderTapAction.CONFIRM_NEXT_CHAPTER,
            act(x = 0.9f, last = true, hasNext = true, warn = true),
        )
        assertEquals(ReaderTapAction.NONE, act(x = 0.9f, last = true, hasNext = false))
    }

    @Test
    fun `ses tusu yonu ve bolum siniri`() {
        assertEquals(ReaderVolumeDirection.PREVIOUS, readerVolumeDirection(isVolumeUp = true))
        assertEquals(ReaderVolumeDirection.NEXT, readerVolumeDirection(isVolumeUp = false))
        assertEquals(
            ReaderTapAction.PREVIOUS,
            resolveReaderVolumeAction(ReaderVolumeDirection.PREVIOUS, false, false, true, true, false),
        )
        assertEquals(
            ReaderTapAction.CONFIRM_NEXT_CHAPTER,
            resolveReaderVolumeAction(ReaderVolumeDirection.NEXT, false, true, true, true, true),
        )
        assertEquals(
            ReaderTapAction.NONE,
            resolveReaderVolumeAction(ReaderVolumeDirection.NEXT, false, true, true, false, false),
        )
    }

    @Test
    fun `koordinatlar araliga kisitlanir`() {
        assertEquals(ReaderTapAction.PREVIOUS, act(x = -1f))
        assertEquals(ReaderTapAction.NEXT, act(x = 2f))
    }
}
