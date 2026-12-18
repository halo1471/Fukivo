package com.example.panelceviri.ml.ocr

import com.example.panelceviri.domain.analysis.SourceLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DelegatingOcrEngineTest {

    @Test
    fun `varsayilan OCR modu baberu ama model yoksa ml kit`() {
        assertEquals(
            com.example.panelceviri.data.analysis.DetectionSettingsStore.OCR_MODE_BABERU,
            com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_OCR_MODE,
        )
        assertEquals(
            OcrRoute.ML_KIT,
            DelegatingOcrEngine.decideRoute(
                SourceLang.AUTO,
                paddleAvailable = true,
                mode = com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_OCR_MODE,
            ),
        )
        assertEquals(
            OcrRoute.BABERU,
            DelegatingOcrEngine.decideRoute(
                SourceLang.AUTO,
                paddleAvailable = true,
                mode = com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_OCR_MODE,
                baberuAvailable = true,
            ),
        )
    }

    @Test
    fun `paddle ayari ve model varsa paddle secilir`() {
        assertEquals(
            OcrRoute.PADDLE,
            DelegatingOcrEngine.decideRoute(SourceLang.AUTO, paddleAvailable = true, mode = "PADDLE_ONNX"),
        )
        assertEquals(
            OcrRoute.PADDLE,
            DelegatingOcrEngine.decideRoute(SourceLang.LATIN, paddleAvailable = true, mode = "PADDLE_ONNX"),
        )
    }

    @Test
    fun `ml kit ayari ml kit secilir`() {
        assertEquals(
            OcrRoute.ML_KIT,
            DelegatingOcrEngine.decideRoute(SourceLang.AUTO, paddleAvailable = true, mode = "ML_KIT"),
        )
    }

    @Test
    fun `paddle modeli yoksa ml kite dusulur`() {
        assertEquals(
            OcrRoute.ML_KIT,
            DelegatingOcrEngine.decideRoute(SourceLang.AUTO, paddleAvailable = false, mode = "PADDLE_ONNX"),
        )
    }

    @Test
    fun `korece japonca cinca ml kite dusulur`() {
        for (lang in listOf(SourceLang.KOREAN, SourceLang.JAPANESE, SourceLang.CHINESE)) {
            assertEquals(
                OcrRoute.ML_KIT,
                DelegatingOcrEngine.decideRoute(lang, paddleAvailable = true, mode = "PADDLE_ONNX"),
            )
        }
    }

    @Test
    fun `baberu ayari ve model varsa baberu secilir`() {
        for (lang in listOf(SourceLang.AUTO, SourceLang.LATIN, SourceLang.JAPANESE, SourceLang.CHINESE)) {
            assertEquals(
                OcrRoute.BABERU,
                DelegatingOcrEngine.decideRoute(
                    lang,
                    paddleAvailable = true,
                    mode = "BABERU_ONNX",
                    baberuAvailable = true,
                ),
            )
        }
    }

    @Test
    fun `baberu modeli yoksa ml kite dusulur`() {
        assertEquals(
            OcrRoute.ML_KIT,
            DelegatingOcrEngine.decideRoute(
                SourceLang.AUTO,
                paddleAvailable = true,
                mode = "BABERU_ONNX",
                baberuAvailable = false,
            ),
        )
    }

    @Test
    fun `baberu korece secilince ml kite duser`() {
        assertEquals(
            OcrRoute.ML_KIT,
            DelegatingOcrEngine.decideRoute(
                SourceLang.KOREAN,
                paddleAvailable = true,
                mode = "BABERU_ONNX",
                baberuAvailable = true,
            ),
        )
    }

    @Test
    fun `latin modunda baberu japonca halusinasyonu ml kit yedegine duser`() {
        for (text in listOf("ン", "そういえば、")) {
            val baberu = OcrResult(text = text, confidence = null, engine = "BABERU_ONNX")
            assertTrue(text, DelegatingOcrEngine.needsMlKitFallback(baberu, SourceLang.LATIN))
            val mlKit = OcrResult(text = "", confidence = null)
            assertEquals(
                "",
                DelegatingOcrEngine.chooseBaberuResult(baberu, mlKit, SourceLang.LATIN).text,
            )
        }
    }

    @Test
    fun `baberu sadece noktalama donerse ml kit gercek metni kurtarir`() {
        val baberu = OcrResult(text = ". . .", confidence = null, engine = "BABERU_ONNX")
        val mlKit = OcrResult(text = "Ji Seon-Wu CEO WS Building", confidence = 0.9f)
        assertTrue(DelegatingOcrEngine.needsMlKitFallback(baberu, SourceLang.LATIN))
        assertEquals(
            mlKit,
            DelegatingOcrEngine.chooseBaberuResult(baberu, mlKit, SourceLang.LATIN),
        )
        // ML Kit de copse Baberu sonucu korunur.
        val garbage = OcrResult(text = "3]\" 二I ▲hIA-I", confidence = null)
        assertEquals(
            baberu,
            DelegatingOcrEngine.chooseBaberuResult(baberu, garbage, SourceLang.LATIN),
        )
    }

    @Test
    fun `pil tasarrufu modu agir ONNX OCR yerine ml kit secer`() {
        assertEquals(
            OcrRoute.ML_KIT,
            DelegatingOcrEngine.decideRoute(
                SourceLang.AUTO,
                paddleAvailable = true,
                mode = "BABERU_ONNX",
                baberuAvailable = true,
                batterySaver = true,
            ),
        )
        assertEquals(
            OcrRoute.ML_KIT,
            DelegatingOcrEngine.decideRoute(
                SourceLang.AUTO,
                paddleAvailable = true,
                mode = "PADDLE_ONNX",
                batterySaver = true,
            ),
        )
    }

    @Test
    fun `performans modu varsayilani dengeli`() {
        assertEquals(
            "BALANCED",
            com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_PERFORMANCE_MODE,
        )
    }

    @Test
    fun `baberu temiz metin donerse ml kit cagrilmaz`() {
        val baberu = OcrResult(
            text = "I DON'T THINK THAT DAY WILL COME!",
            confidence = null,
            engine = "BABERU_ONNX",
        )
        assertFalse(DelegatingOcrEngine.needsMlKitFallback(baberu, SourceLang.LATIN))
        assertFalse(DelegatingOcrEngine.needsMlKitFallback(baberu, SourceLang.AUTO))
    }

    @Test
    fun `parcalanmis cop baberu sonucu ml kit yedegine duser`() {
        val garbage = OcrResult(
            text = "3]\" 二I ▲hIA-I",
            confidence = null,
            engine = "BABERU_ONNX",
            chunked = true,
        )
        assertTrue(DelegatingOcrEngine.needsMlKitFallback(garbage, SourceLang.AUTO))
        // Parçalanmamış çöp eski davranışı korur (yalnız boş/noktalama yedek tetikler).
        assertFalse(
            DelegatingOcrEngine.needsMlKitFallback(garbage.copy(chunked = false), SourceLang.AUTO),
        )
        // Parçalanmış ama anlamlı metin yedeğe düşmez.
        val clean = OcrResult(
            text = "LIVING ORGANISMS.\nCATEGORY: MAIN",
            confidence = null,
            engine = "BABERU_ONNX",
            chunked = true,
        )
        assertFalse(DelegatingOcrEngine.needsMlKitFallback(clean, SourceLang.AUTO))
    }

    @Test
    fun `auto modda kisa kana ml kit bos ise bastirilir latin ise latin alinir`() {
        val baberu = OcrResult(text = "ン", confidence = null, engine = "BABERU_ONNX")
        assertTrue(DelegatingOcrEngine.needsMlKitFallback(baberu, SourceLang.AUTO))
        assertEquals(
            "",
            DelegatingOcrEngine.chooseBaberuResult(
                baberu,
                OcrResult(text = "", confidence = null),
                SourceLang.AUTO,
            ).text,
        )
        val latin = OcrResult(text = "SO SWEET!", confidence = 0.9f)
        assertEquals(
            latin,
            DelegatingOcrEngine.chooseBaberuResult(baberu, latin, SourceLang.AUTO),
        )
        // Uzun gercek Japonca cumle bastirilmaz.
        val realJapanese = OcrResult(text = "これは日本語の長い文章です", confidence = null)
        assertFalse(DelegatingOcrEngine.needsMlKitFallback(realJapanese, SourceLang.AUTO))
    }
}
