package com.example.panelceviri.domain.capture

/**
 * Adım 3'te indirilecek yakalama oturumu. Her [CaptureImage] kendi
 * `noReferrer` bilgisini taşır; indirme sırasında bu değer `Referer`
 * başlığının gönderilip gönderilmeyeceğini belirler.
 */
data class CaptureSession(
    val chapterName: String,
    val folderId: Long?,
    val folderName: String?,
    val pageUrl: String,
    val pageTitle: String,
    val images: List<CaptureImage>,
    val createdAt: Long = System.currentTimeMillis(),
)
