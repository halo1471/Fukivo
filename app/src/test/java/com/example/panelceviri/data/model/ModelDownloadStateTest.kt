package com.example.panelceviri.data.model

import com.example.panelceviri.domain.detection.DetectionModelKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * İndirme durum makinesi (Aşama 13.1): yüzde sınırları ve kısmi indirme.
 * "Modeller hazır" yalnız [ModelDownloadState.Done] ile değil, aynı zamanda
 * tüm dosyaların kurulu olmasıyla gösterilir; kısmi durumda hatalar görünür.
 */
class ModelDownloadStateTest {

    @Test
    fun `yuzde toplam uzerinden hesaplanir ve kirpilir`() {
        val running = ModelDownloadState.Running(
            kind = DetectionModelKind.PADDLE_REC,
            fileName = "ppocr_v6_rec.onnx",
            bytesDownloaded = 0L,
            totalBytesForAll = 200L,
            bytesDownloadedForAll = 50L,
        )
        assertEquals(25, running.percent)

        val zeroTotal = running.copy(totalBytesForAll = 0L)
        assertEquals(0, zeroTotal.percent)

        val overflow = running.copy(bytesDownloadedForAll = 500L)
        assertEquals(100, overflow.percent)
    }

    @Test
    fun `kismi indirme basarili ve hatali modelleri ayirir`() {
        val partial = ModelDownloadState.Partial(
            installed = listOf(DetectionModelKind.ASCON_BUBBLE),
            failed = listOf(
                ModelFailure(
                    kind = DetectionModelKind.PADDLE_DET,
                    fileName = "ppocr_v6_det.onnx",
                    message = "HTTP 503",
                ),
            ),
        )
        assertEquals(1, partial.installed.size)
        assertEquals("ppocr_v6_det.onnx", partial.failed.single().fileName)
        assertTrue(partial.failed.single().message.isNotBlank())
    }

    @Test
    fun `done yalniz dogrulanan modelleri tasir`() {
        val done = ModelDownloadState.Done(listOf(DetectionModelKind.ASCON_BUBBLE))
        assertEquals(listOf(DetectionModelKind.ASCON_BUBBLE), done.installed)
    }
}
