package com.example.panelceviri.data.archive

import java.io.IOException

/**
 * Arşiv güvenlik sınırları. Birim testlerinde küçük değerler enjekte edilerek
 * gerçek büyük dosyalar üretmeden sınır davranışı doğrulanabilir.
 */
data class ArchiveLimits(
    val maxEntryBytes: Long = 256L * 1024 * 1024,
    val maxTotalBytes: Long = 4L * 1024 * 1024 * 1024,
    val maxEntryCount: Int = 20_000,
    val maxJsonBytes: Long = 16L * 1024 * 1024,
    val maxPathDepth: Int = 64,
) {
    companion object {
        val DEFAULT = ArchiveLimits()
    }
}

/** Zip-Slip, çöp yol veya desteklenmeyen arşiv yapısı. */
class ArchiveSecurityException(message: String) : IOException(message)

/** Entry başına/toplam boyut ya da entry sayısı sınırı aşıldı. */
class ArchiveLimitExceededException(message: String) : IOException(message)

/** Arşiv biçimi, JSON şeması veya görsel içerik geçersiz. */
class ArchiveFormatException(message: String) : IOException(message)
