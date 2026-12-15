package com.example.panelceviri.ml.render

import com.example.panelceviri.domain.analysis.BubbleBox
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Aşama 13: `expandWithinFlatBg` sınır ve komşu kapıları.
 *
 * Şikâyetler: baloncuk hedefi kendi kutusunun çok dışına taşıp komşu baloncuğa
 * veya saça/kenara giriyor, inpainting orada iz bırakıyordu. Kurallar:
 * - Genişletme kendi kutusu + [InpaintPixelCore.EXPAND_BOUNDARY_PAD_PX] dışına çıkamaz.
 * - Genişletme adayın [InpaintPixelCore.EXPAND_MAX_FACTOR] katını aşamaz.
 * - Komşu kutuya [InpaintPixelCore.SIBLING_GAP_PX]'ten fazla yaklaşamaz.
 */
class InpaintEdgeBoundsTest {

    private val candidate = BubbleBox(100, 100, 200, 200)

    @Test
    fun `genisletme kendi kutusu arti ped disina tasmaz`() {
        val expanded = BubbleBox(40, 40, 320, 300)
        val clamped = InpaintPixelCore.clampToBoundary(
            expanded = expanded,
            candidate = candidate,
            boundaryRect = candidate,
            width = 1000,
            height = 1000,
        )
        val pad = InpaintPixelCore.EXPAND_BOUNDARY_PAD_PX
        assertEquals(candidate.left - pad, clamped.left)
        assertEquals(candidate.top - pad, clamped.top)
        assertEquals(candidate.right + pad, clamped.right)
        assertEquals(candidate.bottom + pad, clamped.bottom)
    }

    @Test
    fun `sinir adaydan kucukse kutu korunur`() {
        val tinyBoundary = BubbleBox(120, 120, 160, 160)
        val clamped = InpaintPixelCore.clampToBoundary(
            expanded = BubbleBox(0, 0, 500, 500),
            candidate = candidate,
            boundaryRect = tinyBoundary,
            width = 1000,
            height = 1000,
        )
        assertEquals(candidate, clamped)
    }

    @Test
    fun `genisletme boyutu adayin yuzde15ini asmaz ve merkez korunur`() {
        val expanded = BubbleBox(80, 80, 260, 260) // %60 büyük
        val clamped = InpaintPixelCore.clampExpansionSize(
            expanded = expanded,
            candidate = candidate,
            width = 1000,
            height = 1000,
        )
        assertEquals((candidate.width * InpaintPixelCore.EXPAND_MAX_FACTOR).toInt(), clamped.width)
        assertEquals((candidate.height * InpaintPixelCore.EXPAND_MAX_FACTOR).toInt(), clamped.height)
        // Kırpma genişletmenin merkezini korur (tek taraflı büyüme yazıyı kaydırmaz).
        assertEquals(expanded.centerX, clamped.centerX, 1.5f)
        assertEquals(expanded.centerY, clamped.centerY, 1.5f)
    }

    @Test
    fun `sinir icinde kalan genisletme degismez`() {
        val expanded = BubbleBox(95, 95, 208, 208)
        val clamped = InpaintPixelCore.clampExpansionSize(expanded, candidate, 1000, 1000)
        assertEquals(expanded, clamped)
    }

    @Test
    fun `sag komsuya yaklasan kenar geri cekilir`() {
        // Sağdaki komşu 260'ta başlıyor: genişletme 258'de durmalı (2px boşluk).
        val sibling = BubbleBox(260, 90, 360, 210)
        val trimmed = InpaintPixelCore.trimAtSiblings(
            expanded = BubbleBox(90, 90, 300, 210),
            candidate = candidate,
            siblings = listOf(sibling),
        )
        assertEquals(260 - InpaintPixelCore.SIBLING_GAP_PX, trimmed.right)
        assertEquals(90, trimmed.left)
    }

    @Test
    fun `ust komsuya yaklasan kenar geri cekilir`() {
        val sibling = BubbleBox(90, 40, 210, 60)
        val trimmed = InpaintPixelCore.trimAtSiblings(
            expanded = BubbleBox(90, 20, 210, 210),
            candidate = candidate,
            siblings = listOf(sibling),
        )
        assertEquals(60 + InpaintPixelCore.SIBLING_GAP_PX, trimmed.top)
    }

    @Test
    fun `uzak komsu genisletmeyi degistirmez`() {
        val expanded = BubbleBox(90, 90, 210, 210)
        val trimmed = InpaintPixelCore.trimAtSiblings(
            expanded = expanded,
            candidate = candidate,
            siblings = listOf(BubbleBox(600, 600, 700, 700)),
        )
        assertEquals(expanded, trimmed)
    }

    @Test
    fun `komsu listesi bosken genisletme aynen doner`() {
        val expanded = BubbleBox(80, 80, 260, 260)
        assertEquals(expanded, InpaintPixelCore.trimAtSiblings(expanded, candidate, emptyList()))
    }

    @Test
    fun `komsu adayla ayni hizada baslasa da bosluk korunur`() {
        // Komşu adayın hemen sağında (250): genişletme 248'de durur.
        val sibling = BubbleBox(250, 150, 300, 250)
        val trimmed = InpaintPixelCore.trimAtSiblings(
            expanded = BubbleBox(95, 95, 260, 220),
            candidate = candidate,
            siblings = listOf(sibling),
        )
        assertEquals(sibling.left - InpaintPixelCore.SIBLING_GAP_PX, trimmed.right)
    }
}
