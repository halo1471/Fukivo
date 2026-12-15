package com.example.panelceviri.domain.analysis

import com.example.panelceviri.data.analysis.DetectionSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Aşama 13: 4 modlu algılama hattı sözleşmesi.
 *
 * Kurallar:
 * - Varsayılan mod model ister (Ascon + ML Kit) ama model yoksa çalışma anında
 *   ML Kit yedeğine düşülür (uygulama engellenmez).
 * - Eski `use_fallback_detector` anahtarı bozulmadan eşlenir.
 * - Paddle modları model ister; model yokken UI seçimine izin vermez.
 */
class DetectionPipelineModeTest {

    @Test
    fun `varsayilan mod ascon arti ml kit ve yedek zorlamasi kapali`() {
        assertEquals(DetectionPipelineMode.BUBBLE_PLUS_MLKIT, DetectionSettingsStore.DEFAULT_MODE)
        assertFalse(DetectionSettingsStore.DEFAULT_USE_FALLBACK)
    }

    @Test
    fun `eski yedek anahtari modlara eslenir`() {
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            DetectionPipelineMode.fromLegacyFallback(true),
        )
        assertEquals(
            DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
            DetectionPipelineMode.fromLegacyFallback(false),
        )
    }

    @Test
    fun `stored mod adi okunur bilinmeyen ve bos deger null`() {
        DetectionPipelineMode.entries.forEach { mode ->
            assertEquals(mode, DetectionPipelineMode.fromStored(mode.name))
            assertEquals(mode, DetectionPipelineMode.fromStored("  ${mode.name}  "))
        }
        assertNull(DetectionPipelineMode.fromStored(null))
        assertNull(DetectionPipelineMode.fromStored(""))
        assertNull(DetectionPipelineMode.fromStored("PP_OCR_V7"))
    }

    @Test
    fun `model gereksinimi moda gore dogru`() {
        assertFalse(DetectionPipelineMode.MLKIT_FALLBACK.needsAnyModel)
        assertFalse(DetectionPipelineMode.MLKIT_FALLBACK.requiresPaddle)
        assertFalse(DetectionPipelineMode.MLKIT_FALLBACK.requiresBubbleModel)

        assertTrue(DetectionPipelineMode.BUBBLE_PLUS_MLKIT.requiresBubbleModel)
        assertFalse(DetectionPipelineMode.BUBBLE_PLUS_MLKIT.requiresPaddle)

        assertTrue(DetectionPipelineMode.PADDLE_GROUPED.requiresPaddle)
        assertFalse(DetectionPipelineMode.PADDLE_GROUPED.requiresBubbleModel)

        assertTrue(DetectionPipelineMode.BUBBLE_PLUS_PADDLE.requiresBubbleModel)
        assertTrue(DetectionPipelineMode.BUBBLE_PLUS_PADDLE.requiresPaddle)
    }

    @Test
    fun `her modun gorunen adi benzersiz`() {
        val names = DetectionPipelineMode.entries.map { it.displayName }
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.none { it.isBlank() })
    }

    @Test
    fun `parmak izi mod ve model damgasini birlikte tasir`() {
        val fingerprint = DetectionCacheFingerprint.of(
            DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
            "d73e0058b7a8",
        )
        assertEquals("mode=BUBBLE_PLUS_MLKIT|model=d73e0058b7a8", fingerprint)
        assertEquals(
            "mode=MLKIT_FALLBACK|model=none",
            DetectionCacheFingerprint.of(DetectionPipelineMode.MLKIT_FALLBACK, "  "),
        )
    }
}
