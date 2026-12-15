package com.example.panelceviri.domain.detection

import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Aşama 13.1: model kurulum planı ve silme sonrası güvenli düşüş.
 *
 * Ekran görüntüsündeki hata: "Modelleri indir" yalnız aktif modun (Ascon)
 * modelini indiriyordu; Paddle modelleri hiç inmiyor ve Paddle modları
 * kalıcı olarak kilitli kalıyordu. Bu testler eksik listesinin tüm kayıt
 * defterini dolaştığını ve "hazır" mesajının yalnız tam kurulumda çıktığını
 * kilitler.
 */
class ModelInstallPlanTest {

    private val all = DetectionModelKind.entries.toSet()
    private val paddle = setOf(
        DetectionModelKind.PADDLE_DET,
        DetectionModelKind.PADDLE_REC,
        DetectionModelKind.PADDLE_DICT,
    )

    @Test
    fun `eksik listesi kayit defteri sirasina gore`() {
        assertEquals(
            listOf(
                DetectionModelKind.ASCON_BUBBLE,
                DetectionModelKind.PADDLE_DET,
                DetectionModelKind.PADDLE_REC,
                DetectionModelKind.PADDLE_DICT,
            ),
            ModelInstallPlan.missingKinds(emptySet()),
        )
        assertEquals(
            listOf(DetectionModelKind.PADDLE_DET, DetectionModelKind.PADDLE_REC),
            ModelInstallPlan.missingKinds(
                setOf(DetectionModelKind.ASCON_BUBBLE, DetectionModelKind.PADDLE_DICT),
            ),
        )
        assertTrue(ModelInstallPlan.missingKinds(all).isEmpty())
    }

    @Test
    fun `mod memnuniyeti model setine gore`() {
        assertTrue(ModelInstallPlan.isSatisfied(DetectionPipelineMode.MLKIT_FALLBACK, emptySet()))
        assertTrue(
            ModelInstallPlan.isSatisfied(
                DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
                setOf(DetectionModelKind.ASCON_BUBBLE),
            ),
        )
        assertFalse(
            ModelInstallPlan.isSatisfied(
                DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
                emptySet(),
            ),
        )
        assertTrue(ModelInstallPlan.isSatisfied(DetectionPipelineMode.PADDLE_GROUPED, paddle))
        assertFalse(
            ModelInstallPlan.isSatisfied(
                DetectionPipelineMode.PADDLE_GROUPED,
                setOf(DetectionModelKind.PADDLE_DET),
            ),
        )
        assertTrue(ModelInstallPlan.isSatisfied(DetectionPipelineMode.BUBBLE_PLUS_PADDLE, all))
    }

    @Test
    fun `all ready yalniz dort dosya dogrulaninca`() {
        assertFalse(ModelInstallPlan.allReady(setOf(DetectionModelKind.ASCON_BUBBLE)))
        assertFalse(ModelInstallPlan.allReady(paddle))
        assertTrue(ModelInstallPlan.allReady(all))
    }

    @Test
    fun `ascon silinince ascon arti ml kit moduna duser`() {
        assertEquals(
            DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
            ModelInstallPlan.fallbackAfterDelete(
                DetectionPipelineMode.BUBBLE_PLUS_PADDLE,
                setOf(DetectionModelKind.ASCON_BUBBLE),
            ),
        )
    }

    @Test
    fun `ascon yoksa paddle tek basina ml kit yedegine duser`() {
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            ModelInstallPlan.fallbackAfterDelete(
                DetectionPipelineMode.BUBBLE_PLUS_PADDLE,
                paddle,
            ),
        )
    }

    @Test
    fun `ascon ve paddle yoksa ml kit yedegine duser`() {
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            ModelInstallPlan.fallbackAfterDelete(
                DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
                emptySet(),
            ),
        )
        assertEquals(
            DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
            ModelInstallPlan.fallbackAfterDelete(
                DetectionPipelineMode.PADDLE_GROUPED,
                setOf(DetectionModelKind.ASCON_BUBBLE),
            ),
        )
    }

    @Test
    fun `ilgisiz silme aktif modu degistirmez`() {
        assertEquals(
            DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
            ModelInstallPlan.fallbackAfterDelete(
                DetectionPipelineMode.BUBBLE_PLUS_MLKIT,
                setOf(DetectionModelKind.ASCON_BUBBLE),
            ),
        )
        assertEquals(
            DetectionPipelineMode.PADDLE_GROUPED,
            ModelInstallPlan.fallbackAfterDelete(DetectionPipelineMode.PADDLE_GROUPED, paddle),
        )
        assertEquals(
            DetectionPipelineMode.MLKIT_FALLBACK,
            ModelInstallPlan.fallbackAfterDelete(DetectionPipelineMode.MLKIT_FALLBACK, emptySet()),
        )
    }

    @Test
    fun `hazir mesaji yalniz tam kurulumda`() {
        assertEquals(
            "Tüm modeller hazır. Mod seçimini değiştirebilirsiniz.",
            ModelInstallPlan.statusMessage(all),
        )
    }

    @Test
    fun `yalniz ascon indirildiginde durust mesaj`() {
        assertEquals(
            "Ascon indirildi (Paddle modelleri eksik).",
            ModelInstallPlan.statusMessage(setOf(DetectionModelKind.ASCON_BUBBLE)),
        )
    }

    @Test
    fun `yalniz paddle indirildiginde durust mesaj`() {
        assertEquals(
            "Paddle modelleri indirildi (Ascon eksik).",
            ModelInstallPlan.statusMessage(paddle),
        )
    }

    @Test
    fun `kismi kurulumda eksik listesi yazilir`() {
        val message = ModelInstallPlan.statusMessage(
            setOf(DetectionModelKind.ASCON_BUBBLE, DetectionModelKind.PADDLE_DET),
        )
        assertEquals("Eksik modeller: PaddleOCR Rec, PaddleOCR Sözlük", message)
        assertFalse(message.contains("hazır"))
    }

    @Test
    fun `hic model yoksa indirme cagrisi`() {
        assertEquals(
            "Model kurulu değil; en az bir model indirin.",
            ModelInstallPlan.statusMessage(emptySet()),
        )
    }

    @Test
    fun `gorunen adlar benzersiz`() {
        val names = DetectionModelKind.entries.map { ModelInstallPlan.displayName(it) }
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.none { it.isBlank() })
    }
}
