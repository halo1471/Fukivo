package com.example.panelceviri.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Aşama 13.2: istenen modun kurulu modele göre düşüşü (saf).
 * Eksik modelde uygulama engellenmez; en yakın çalışabilir hat seçilir.
 * Eski ONNX modu yalnız APK asset'i varsa kalır (Baş Mimar şartı 4).
 */
class DetectionModeResolverTest {

    @Test
    fun `ml kit modu her kosulda korunur`() {
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            DetectionModeResolver.resolve(DetectionPipelineMode.MLKIT_FALLBACK, false, false),
        )
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            DetectionModeResolver.resolve(DetectionPipelineMode.MLKIT_FALLBACK, true, true),
        )
    }

    @Test
    fun `eski onnx modu asset varsa kalir yoksa ml kite duser`() {
        assertEquals(
            DetectionPipelineMode.ONNX_MLKIT,
            DetectionModeResolver.resolve(DetectionPipelineMode.ONNX_MLKIT, false, false, true),
        )
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            DetectionModeResolver.resolve(DetectionPipelineMode.ONNX_MLKIT, true, true, false),
        )
    }

    @Test
    fun `ascon yoksa ascon arti ml kit ml kite duser`() {
        assertEquals(
            DetectionPipelineMode.ASCON_MLKIT,
            DetectionModeResolver.resolve(DetectionPipelineMode.ASCON_MLKIT, true, false),
        )
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            DetectionModeResolver.resolve(DetectionPipelineMode.ASCON_MLKIT, false, true),
        )
    }

    @Test
    fun `paddle yoksa paddle modu ml kite duser`() {
        assertEquals(
            DetectionPipelineMode.PADDLE_GROUPED,
            DetectionModeResolver.resolve(DetectionPipelineMode.PADDLE_GROUPED, false, true),
        )
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            DetectionModeResolver.resolve(DetectionPipelineMode.PADDLE_GROUPED, true, false),
        )
    }

    @Test
    fun `ascon arti paddle eksikte en yakin hatta duser`() {
        assertEquals(
            DetectionPipelineMode.BUBBLE_PLUS_PADDLE,
            DetectionModeResolver.resolve(DetectionPipelineMode.BUBBLE_PLUS_PADDLE, true, true),
        )
        assertEquals(
            DetectionPipelineMode.PADDLE_GROUPED,
            DetectionModeResolver.resolve(DetectionPipelineMode.BUBBLE_PLUS_PADDLE, false, true),
        )
        assertEquals(
            DetectionPipelineMode.ASCON_MLKIT,
            DetectionModeResolver.resolve(DetectionPipelineMode.BUBBLE_PLUS_PADDLE, true, false),
        )
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            DetectionModeResolver.resolve(DetectionPipelineMode.BUBBLE_PLUS_PADDLE, false, false),
        )
    }
}
