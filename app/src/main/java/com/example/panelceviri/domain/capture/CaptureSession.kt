package com.example.panelceviri.domain.capture

/**
 * Adım 3'te indirilecek yakalama oturumu. Şimdilik yalnızca oluşturulup log'lanır.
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
