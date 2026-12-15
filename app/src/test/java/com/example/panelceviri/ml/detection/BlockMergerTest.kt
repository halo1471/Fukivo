package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockMergerTest {

    private fun line(text: String, top: Int, height: Int = 20, left: Int = 100, right: Int = 400) =
        TextLineBox(text, BubbleBox(left, top, right, top + height))

    @Test
    fun `birlestirme esigi 1_45 avgLineHeight kullanir`() {
        // avgH = 20; garantili yol eşiği 2.2*20=44. dy=20 ve dy=30 zincirlenir,
        // dy=50 (210-160) eşiği aştığı için ayrı blok olur.
        val blocks = BlockMerger.merge(
            listOf(
                line("ilk", top = 100),
                line("ikinci", top = 140),
                line("ucuncu", top = 210),
            ),
        )
        assertEquals(2, blocks.size)
        assertEquals("ilk\nikinci", blocks[0].text)
        assertEquals("ucuncu", blocks[1].text)
    }

    @Test
    fun `bes satirli baloncuk dar ilk ve son satirla zincirlenerek birlesir`() {
        // Ortak merkez 250; dar satırlar (80px) geniş satırların ortasında.
        fun centered(text: String, top: Int, left: Int, right: Int) =
            TextLineBox(text, BubbleBox(left, top, right, top + 20))
        val blocks = BlockMerger.merge(
            listOf(
                centered("SORI...", 100, 210, 290),
                centered("DID YOU FORGET", 156, 100, 400),
                centered("THAT YOU PROMISED", 212, 100, 400),
                centered("TO STAY WITH", 268, 120, 380),
                centered("ME?", 324, 225, 275),
            ),
        )
        assertEquals(1, blocks.size)
        assertEquals(5, blocks[0].lines.size)
    }

    @Test
    fun `cift bazli bariyer birlestirmeyi keser`() {
        val blocks = BlockMerger.merge(
            listOf(line("ust", top = 100), line("alt", top = 140)),
            barrierBetween = { _, _ -> true },
        )
        assertEquals(2, blocks.size)
    }

    @Test
    fun `uyumsuz zeminler asla birlesmez`() {
        val flat = TextLineBox(
            "baloncuk", BubbleBox(100, 100, 400, 120),
            bgLum = 240f, bgVariance = 5f, bgSaturation = 0f,
        )
        val overArt = TextLineBox(
            "CHATTER", BubbleBox(120, 140, 380, 160),
            bgLum = 60f, bgVariance = 90f, bgSaturation = 0.5f,
        )
        assertTrue(BlockMerger.hasIncompatibleBackgrounds(flat, overArt))
        assertEquals(2, BlockMerger.merge(listOf(flat, overArt)).size)

        val flat2 = TextLineBox(
            "alt satir", BubbleBox(100, 140, 400, 160),
            bgLum = 245f, bgVariance = 4f, bgSaturation = 0f,
        )
        assertFalse(BlockMerger.hasIncompatibleBackgrounds(flat, flat2))
        assertEquals(1, BlockMerger.merge(listOf(flat, flat2)).size)
    }

    @Test
    fun `dokuz isin bariyeri tam bantta keser boslukta kesmez`() {
        val upper = BubbleBox(0, 10, 100, 20)
        val lower = BubbleBox(0, 40, 100, 50)
        // Koridor 21..39; orta bant ~25..35. Tam bant orta bandı boyuyor.
        val banded = MlKitBlockDetector.raysFormBarrier(
            sampleLum = { _, y -> if (y in 25..35) 0f else 240f },
            width = 100, height = 60, upper = upper, lower = lower, bgLum = 240f,
        )
        assertTrue(banded)
        // Bariyersiz açık boşluk.
        val open = MlKitBlockDetector.raysFormBarrier(
            sampleLum = { _, _ -> 240f },
            width = 100, height = 60, upper = upper, lower = lower, bgLum = 240f,
        )
        assertFalse(open)
        // Yarım bant: yalnızca sol yarıda siyah -> ışınların çoğunluğu açık.
        val partial = MlKitBlockDetector.raysFormBarrier(
            sampleLum = { x, y -> if (y in 25..35 && x < 35) 0f else 240f },
            width = 100, height = 60, upper = upper, lower = lower, bgLum = 240f,
        )
        assertFalse(partial)
        // Harf uçları: koyu pikseller yalnızca kutu kenarlarına yakınsa
        // (ascender/descender) orta bant temiz kalır -> sahte bariyer yok.
        val glyphTips = MlKitBlockDetector.raysFormBarrier(
            sampleLum = { x, y -> if ((y in 21..24 || y in 36..39) && x % 7 < 3) 0f else 240f },
            width = 100, height = 60, upper = upper, lower = lower, bgLum = 240f,
        )
        assertFalse(glyphTips)
    }

    @Test
    fun `tek satir baglam penceresi tabani max(h60, 90)`() {
        assertEquals(90, BubbleRegionExpander.contextPadYFloor(20))
        assertEquals(120, BubbleRegionExpander.contextPadYFloor(200))
    }

    @Test
    fun `surekli cizgi bariyeri birlestirmeyi keser`() {
        val blocks = BlockMerger.merge(
            listOf(line("ust", top = 100), line("alt", top = 140)),
            barrierY = listOf(130),
        )
        assertEquals(2, blocks.size)
    }

    @Test
    fun `ayri sutunlar birlestirilmez`() {
        val blocks = BlockMerger.merge(
            listOf(
                line("sol", top = 100, left = 0, right = 200),
                line("sag", top = 110, left = 600, right = 900),
            ),
        )
        assertEquals(2, blocks.size)
    }

    @Test
    fun `ayni ML Kit blogundan satirlar bariyer yoksa tek kutuda birlesir`() {
        // Merkezleri kaymış olsa bile aynı blok kimliği, dy tek satır yüksekliğinin
        // 2.2 katını aşmadıkça birleştirir (Aşama 13: aynı blok sınırsız değildir).
        val blocks = BlockMerger.merge(
            listOf(
                TextLineBox("BUT", BubbleBox(100, 100, 160, 120), blockIndex = 3),
                TextLineBox("WHERE IS", BubbleBox(300, 140, 520, 162), blockIndex = 3),
                TextLineBox("SHE...?", BubbleBox(180, 180, 360, 202), blockIndex = 3),
            ),
        )
        assertEquals(1, blocks.size)
        assertEquals(3, blocks[0].lines.size)
    }

    @Test
    fun `ayni blokta cok buyuk dikey bosluk birlesmez`() {
        val blocks = BlockMerger.merge(
            listOf(
                TextLineBox("UST", BubbleBox(100, 100, 160, 120), blockIndex = 4),
                TextLineBox("ALT", BubbleBox(100, 400, 160, 420), blockIndex = 4),
            ),
        )
        assertEquals(2, blocks.size)
    }

    @Test
    fun `ayni blokta zeminler uyumsuzsa birlesmez`() {
        val blocks = BlockMerger.merge(
            listOf(
                TextLineBox(
                    "beyaz baloncuk", BubbleBox(100, 100, 400, 120),
                    bgLum = 240f, bgVariance = 5f, bgSaturation = 0f, blockIndex = 5,
                ),
                TextLineBox(
                    "neon tabela", BubbleBox(100, 140, 400, 160),
                    bgLum = 40f, bgVariance = 90f, bgSaturation = 0.8f, blockIndex = 5,
                ),
            ),
        )
        assertEquals(2, blocks.size)
    }

    @Test
    fun `farkli blokta kisa satir merkezi genis satirin araligindaysa birlesir`() {
        val blocks = BlockMerger.merge(
            listOf(
                TextLineBox(
                    "genis cumle satiri", BubbleBox(100, 100, 400, 120),
                    bgLum = 240f, bgVariance = 5f, bgSaturation = 0f, blockIndex = 1,
                ),
                TextLineBox(
                    "O", BubbleBox(240, 145, 258, 163),
                    bgLum = 245f, bgVariance = 4f, bgSaturation = 0f, blockIndex = 2,
                ),
            ),
        )
        assertEquals(1, blocks.size)
    }

    @Test
    fun `yedek aktifken kurtarma calismaz`() {
        assertFalse(DetectionPolicy.shouldRunMlKitRescue(fallbackActive = true))
        assertTrue(DetectionPolicy.shouldRunMlKitRescue(fallbackActive = false))
    }

    // ---- Tur 1 senaryoları (Baş Mimar şartı 1) ----

    @Test
    fun `tur1 ayni beyaz baloncuk satirlari kontur kirli istatistige ragmen birlesir`() {
        // Üst satırın halkası siyah kontura değmiş (lum dusuk, varyans yuksek);
        // aynı MLKit bloğunda oldukları için zincir kopmaz.
        val contaminated = TextLineBox(
            "I'M", BubbleBox(210, 100, 290, 124),
            bgLum = 120f, bgVariance = 90f, bgSaturation = 0f, blockIndex = 0,
        )
        val middle = TextLineBox(
            "GOOD AT READING", BubbleBox(100, 150, 400, 178),
            bgLum = 248f, bgVariance = 5f, bgSaturation = 0f, blockIndex = 0,
        )
        val bottom = TextLineBox(
            "PEOPLE", BubbleBox(175, 204, 325, 232),
            bgLum = 110f, bgVariance = 85f, bgSaturation = 0f, blockIndex = 0,
        )
        assertTrue(BlockMerger.hasIncompatibleBackgrounds(contaminated, middle))
        val blocks = BlockMerger.merge(listOf(contaminated, middle, bottom))
        assertEquals(1, blocks.size)
        assertEquals(3, blocks[0].lines.size)
    }

    @Test
    fun `tur1 genis aralıklı ayni blok duz acik zeminde 2_8 toleransla birlesir`() {
        // dy = 64, minH = 24 -> 2.2x=52.8 yetmez; 2.8x=67.2 birleştirir.
        fun flat(text: String, top: Int) = TextLineBox(
            text, BubbleBox(100, top, 400, top + 24),
            bgLum = 250f, bgVariance = 5f, bgSaturation = 0f, blockIndex = 0,
        )
        val blocks = BlockMerger.merge(
            listOf(flat("I'M", 100), flat("GOOD AT READING", 188), flat("PEOPLE", 276)),
        )
        assertEquals(1, blocks.size)
        assertEquals(3, blocks[0].lines.size)

        // dy = 80 > 67.2: yine de ayrı bloklar (sınır korunur).
        val far = BlockMerger.merge(
            listOf(flat("I'M", 100), flat("GOOD AT READING", 204)),
        )
        assertEquals(2, far.size)
    }

    @Test
    fun `tur1 mor CHATTER ve neon tabela baloncukla birlesmez`() {
        val bubbleTop = TextLineBox(
            "OH, YOU'RE HER", BubbleBox(120, 200, 380, 224),
            bgLum = 250f, bgVariance = 4f, bgSaturation = 0f, blockIndex = 2,
        )
        val bubbleNext = TextLineBox(
            "NEW SISTER-IN-LAW!", BubbleBox(110, 250, 390, 274),
            bgLum = 252f, bgVariance = 4f, bgSaturation = 0f, blockIndex = 2,
        )
        // Mor SFX: farklı blok; halkası koyu+renkli (uyumsuz taraf).
        val chatter = TextLineBox(
            "CHATTER", BubbleBox(140, 150, 360, 174),
            bgLum = 105f, bgVariance = 70f, bgSaturation = 0.55f, blockIndex = 1,
        )
        // Neon tabela: farklı blok, lum 170 altında ve doygunluğu yüksek.
        val neon = TextLineBox(
            "Music POP", BubbleBox(130, 300, 370, 322),
            bgLum = 150f, bgVariance = 80f, bgSaturation = 0.6f, blockIndex = 3,
        )
        // Baloncuk konturu Y=190'da (rays bariyeri temsili barrierY) ve
        // alt kontur Y=287'de: bariyerler gevşetilmez, karışma olmaz.
        val blocks = BlockMerger.merge(
            lines = listOf(chatter, bubbleTop, bubbleNext, neon),
            barrierY = listOf(190, 287),
        )
        assertEquals(3, blocks.size)
        assertEquals("CHATTER", blocks[0].text)
        assertEquals(2, blocks[1].lines.size)
        assertEquals("Music POP", blocks[2].text)
    }
}
