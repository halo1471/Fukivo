package com.example.panelceviri.domain.detection

import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Model kayıt defteri: URL'ler commit hash'ine sabit, SHA-256 ve boyutlar
 * doğrulanmış, sözlük dosyası 18.708 girişli. Modeller APK'ya gömülmez;
 * indirici bu sabitlere göre doğrular.
 */
class DetectionModelRegistryTest {

    @Test
    fun `tum modeller sha ve boyut tasir`() {
        assertFalse(DetectionModelRegistry.all.isEmpty())
        DetectionModelRegistry.all.forEach { model ->
            assertTrue("${model.fileName} url", model.url.startsWith("https://"))
            assertTrue("${model.fileName} sha", Regex("[0-9a-f]{64}").matches(model.sha256))
            assertTrue("${model.fileName} size", model.sizeBytes > 0L)
            assertTrue("${model.fileName} version", model.version.contains("@"))
            assertEquals("Apache-2.0", model.license)
        }
    }

    @Test
    fun `url ler dal adi degil commit hash i icerir`() {
        DetectionModelRegistry.all.forEach { model ->
            assertTrue("${model.fileName}: ${model.url}", model.url.contains("/resolve/"))
            val commit = model.url.substringAfter("/resolve/").substringBefore("/")
            assertTrue("${model.fileName}: $commit", Regex("[0-9a-f]{40}").matches(commit))
            assertFalse(model.url.contains("/main/"))
            assertFalse(model.url.contains("/master/"))
        }
    }

    @Test
    fun `sozluk modeli yaml ayristirir ve 18708 giris bekler`() {
        val dictionary = DetectionModelRegistry.PADDLE_DICT
        assertTrue(dictionary.extractYamlDictionary)
        assertEquals(18_708, dictionary.expectedDictionaryEntries)
        assertEquals("ppocr_v6_dict.txt", dictionary.fileName)
    }

    @Test
    fun `moda gore gerekli modeller`() {
        assertTrue(DetectionModelRegistry.requiredFor(DetectionPipelineMode.MLKIT_FALLBACK).isEmpty())
        assertEquals(
            listOf(DetectionModelRegistry.ASCON_BUBBLE),
            DetectionModelRegistry.requiredFor(DetectionPipelineMode.BUBBLE_PLUS_MLKIT),
        )
        assertEquals(
            listOf(
                DetectionModelRegistry.PADDLE_DET,
                DetectionModelRegistry.PADDLE_REC,
                DetectionModelRegistry.PADDLE_DICT,
            ),
            DetectionModelRegistry.requiredFor(DetectionPipelineMode.PADDLE_GROUPED),
        )
        assertEquals(4, DetectionModelRegistry.requiredFor(DetectionPipelineMode.BUBBLE_PLUS_PADDLE).size)
    }

    @Test
    fun `toplam boyut yaklasik 36_6 mb`() {
        assertEquals(36_781_564L, DetectionModelRegistry.totalDownloadBytes)
        assertTrue(DetectionModelRegistry.totalDownloadBytes < 40_000_000L)
    }

    @Test
    fun `forKind kayitli modeli doner`() {
        DetectionModelKind.entries.forEach { kind ->
            assertEquals(kind, DetectionModelRegistry.forKind(kind).kind)
        }
    }
}
