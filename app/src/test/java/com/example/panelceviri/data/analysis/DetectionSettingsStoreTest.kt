package com.example.panelceviri.data.analysis

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DetectionSettingsStore.resolve: Aşama 12.2 -> 13 göçü ve yeni text_free anahtarı.
 *
 * Anahtar adları üretim koduyla aynıdır; DataStore serbest metin okuması
 * sayesinde Android Context gerekmeden saf olarak test edilir.
 */
class DetectionSettingsStoreTest {

    private val legacyKey = booleanPreferencesKey("use_fallback_detector")
    private val modeKey = stringPreferencesKey("detection_pipeline_mode")
    private val textFreeKey = booleanPreferencesKey("include_text_free")

    @Test
    fun `anahtar yoksa varsayilan mod ve text_free kapali`() {
        val resolved = DetectionSettingsStore.resolve(mutablePreferencesOf())
        assertEquals(DetectionPipelineMode.ASCON_MLKIT, resolved.pipelineMode)
        assertEquals(DetectionSettingsStore.DEFAULT_MODE, resolved.pipelineMode)
        assertFalse(resolved.includeTextFree)
    }

    @Test
    fun `eski true degeri ml kit yedegine eslenir`() {
        val resolved = DetectionSettingsStore.resolve(mutablePreferencesOf(legacyKey to true))
        assertEquals(DetectionPipelineMode.MLKIT_FALLBACK, resolved.pipelineMode)
    }

    @Test
    fun `eski false degeri ascon arti ml kit moduna eslenir`() {
        val resolved = DetectionSettingsStore.resolve(mutablePreferencesOf(legacyKey to false))
        assertEquals(DetectionPipelineMode.ASCON_MLKIT, resolved.pipelineMode)
    }

    @Test
    fun `yeni mod anahtari eski anahtardan onceliklidir`() {
        val resolved = DetectionSettingsStore.resolve(
            mutablePreferencesOf(
                modeKey to DetectionPipelineMode.PADDLE_GROUPED.name,
                legacyKey to true,
            ),
        )
        assertEquals(DetectionPipelineMode.PADDLE_GROUPED, resolved.pipelineMode)
    }

    @Test
    fun `bilinmeyen mod degeri eski anahtara duser`() {
        val resolved = DetectionSettingsStore.resolve(
            mutablePreferencesOf(
                modeKey to "BOZUK",
                legacyKey to true,
            ),
        )
        assertEquals(DetectionPipelineMode.MLKIT_FALLBACK, resolved.pipelineMode)
    }

    @Test
    fun `text_free anahtari okunur`() {
        assertTrue(
            DetectionSettingsStore.resolve(mutablePreferencesOf(textFreeKey to true)).includeTextFree,
        )
        assertFalse(
            DetectionSettingsStore.resolve(mutablePreferencesOf(textFreeKey to false)).includeTextFree,
        )
    }

    @Test
    fun `eski 132 kaydi ascon moduna eslenir`() {
        // Aşama 13.1/13.2'de depolanan "BUBBLE_PLUS_MLKIT" kaydı Ascon moduna taşınır.
        val resolved = DetectionSettingsStore.resolve(
            mutablePreferencesOf(modeKey to DetectionPipelineMode.LEGACY_BUBBLE_PLUS_MLKIT),
        )
        assertEquals(DetectionPipelineMode.ASCON_MLKIT, resolved.pipelineMode)
    }

    @Test
    fun `bes mod tanimli`() {
        assertEquals(5, DetectionPipelineMode.entries.size)
        assertTrue(DetectionPipelineMode.ONNX_MLKIT.requiresLegacyOnnxAsset)
        assertTrue(
            DetectionPipelineMode.entries.filter { it.requiresPaddle }.size == 2,
        )
    }
}
