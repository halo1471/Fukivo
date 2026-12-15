package com.example.panelceviri.data.analysis

import com.example.panelceviri.data.model.ModelStore
import com.example.panelceviri.domain.analysis.DetectionCacheFingerprint
import com.example.panelceviri.domain.analysis.DetectionFingerprintProvider
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gerçek parmak izi sağlayıcısı: seçili mod + kurulu model SHA'ları.
 *
 * Değer 2 saniye bellekte tutulur (sayfa başına onlarca yama üretiminde
 * DataStore'a gitmemek için). Ayar/model değişikliğinde [invalidate] çağrılır.
 */
@Singleton
class DataDetectionFingerprintProvider @Inject constructor(
    private val detectionSettings: DetectionSettingsStore,
    private val modelStore: ModelStore,
    private val chapterFingerprints: ChapterDetectionFingerprintStore,
) : DetectionFingerprintProvider {

    @Volatile
    private var cached: String? = null

    @Volatile
    private var cachedAt = 0L

    override suspend fun current(): String {
        val now = System.currentTimeMillis()
        cached?.let { value ->
            if (now - cachedAt <= CACHE_TTL_MS) return value
        }
        val mode = detectionSettings.pipelineModeNow()
        val value = DetectionCacheFingerprint.of(mode, modelStore.fingerprintFor(mode))
        cached = value
        cachedAt = now
        return value
    }

    override suspend fun recordChapter(chapterId: Long) {
        if (chapterId <= 0L) return
        chapterFingerprints.put(chapterId, current())
    }

    override fun invalidate() {
        cached = null
        cachedAt = 0L
    }

    companion object {
        const val CACHE_TTL_MS = 2_000L
    }
}
