package com.example.panelceviri.ml.ocr

import com.example.panelceviri.domain.analysis.SourceLang
import org.junit.Assert.assertEquals
import org.junit.Test

class DelegatingOcrEngineTest {

    @Test
    fun `varsayilan OCR modu ml kit`() {
        assertEquals(
            OcrRoute.ML_KIT,
            DelegatingOcrEngine.decideRoute(
                SourceLang.AUTO,
                paddleAvailable = true,
                mode = com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_OCR_MODE,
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
}
