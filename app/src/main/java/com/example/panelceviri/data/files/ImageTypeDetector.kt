package com.example.panelceviri.data.files

/**
 * Desteklenen görsel biçimleri. Uzantı gerçek içerikten (magic number) türetilir;
 * sunucunun Content-Type başlığına güvenilmez.
 */
enum class ImageFormat(val extension: String, val mimeType: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp"),
    AVIF("avif", "image/avif"),
    GIF("gif", "image/gif"),
    ;

    companion object {
        fun fromContentType(contentType: String?): ImageFormat? {
            val value = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.mimeType == value }
        }
    }
}

/**
 * İlk baytlardan görsel türünü belirler. HTML veya bozuk yanıtlar `null` döner.
 */
object ImageTypeDetector {

    fun detect(bytes: ByteArray): ImageFormat? {
        if (bytes.size < 12) return null
        return when {
            isJpeg(bytes) -> ImageFormat.JPEG
            isPng(bytes) -> ImageFormat.PNG
            isGif(bytes) -> ImageFormat.GIF
            isWebp(bytes) -> ImageFormat.WEBP
            isAvif(bytes) -> ImageFormat.AVIF
            else -> null
        }
    }

    private fun isJpeg(bytes: ByteArray): Boolean =
        bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()

    private fun isPng(bytes: ByteArray): Boolean =
        bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()

    private fun isGif(bytes: ByteArray): Boolean =
        bytes[0] == 0x47.toByte() &&
            bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() &&
            bytes[3] == 0x38.toByte()

    private fun isWebp(bytes: ByteArray): Boolean =
        ascii(bytes, 0, 4) == "RIFF" && ascii(bytes, 8, 4) == "WEBP"

    private fun isAvif(bytes: ByteArray): Boolean {
        if (ascii(bytes, 4, 4) != "ftyp") return false
        val brand = ascii(bytes, 8, 4)
        if (brand == "avif" || brand == "avis") return true
        // Uyumlu marka listesinde "avif" geçen HEIF/AVIF varyantları.
        val limit = minOf(bytes.size, 64) - 4
        var offset = 16
        while (offset <= limit) {
            if (ascii(bytes, offset, 4) == "avif" || ascii(bytes, offset, 4) == "avis") {
                return true
            }
            offset += 4
        }
        return false
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String {
        if (offset < 0 || offset + length > bytes.size) return ""
        return buildString(length) {
            for (index in offset until offset + length) {
                append(bytes[index].toInt().toChar())
            }
        }
    }
}
