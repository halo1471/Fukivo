package com.example.panelceviri.data.download

import com.example.panelceviri.domain.download.ChapterDownloadRequest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow

/**
 * Geriye uyum facade'i. Yakala / Seri Detayı / Okuyucu ekranları mevcut API'yi
 * kullanmaya devam eder; kalıcılık ve zamanlama [DownloadCoordinator]'dadır.
 */
@Singleton
class ChapterDownloadManager @Inject constructor(
    private val coordinator: DownloadCoordinator,
) {

    val state: StateFlow<com.example.panelceviri.domain.download.DownloadState>
        get() = coordinator.legacyState

    fun enqueue(request: ChapterDownloadRequest, pageSource: PageSource? = null) {
        coordinator.enqueueLegacy(request, pageSource)
    }

    /** Kalıcı kuyruk satırı yazılmasını bekler; satır kimliğini döndürür. */
    suspend fun enqueueAwaiting(request: ChapterDownloadRequest, pageSource: PageSource? = null): Long =
        coordinator.enqueue(request, pageSource)

    fun start() {
        coordinator.scheduleNow()
    }

    fun hasPendingWork(): Boolean = coordinator.hasServiceWork()

    /** Legacy tekil iptal: son eklenen öğeyi, yoksa aktif indirmeleri iptal eder. */
    fun cancel() {
        coordinator.cancelLegacyLaunch()
    }

    fun retryFailed() {
        coordinator.retryLatestPartialLaunch()
    }

    fun saveWithoutFailures() {
        coordinator.saveLatestPartialLaunch()
    }

    fun reset() {
        coordinator.resetLegacy()
    }

    /** Yeni ekranlar için doğrudan koordinatör erişimi. */
    val downloadCoordinator: DownloadCoordinator get() = coordinator
}
