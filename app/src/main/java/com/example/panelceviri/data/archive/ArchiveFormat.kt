package com.example.panelceviri.data.archive

/** PanelCeviri arşiv biçimleri. Uzantı asla tek başına güvenilmez. */
enum class ArchiveFormat(val extension: String) {
    CBZ("cbz"),
    PTZ("ptz"),
    ;

    companion object {
        fun fromFileName(name: String): ArchiveFormat? {
            val extension = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { it.extension == extension }
        }

        fun fromEntryNames(names: Collection<String>): ArchiveFormat {
            val hasPtzMetadata = names.any { name ->
                val clean = name.trimEnd('/')
                clean == "meta.json" || clean.endsWith("/meta.json") ||
                    clean == "translations.json" || clean.endsWith("/translations.json")
            }
            return if (hasPtzMetadata) PTZ else CBZ
        }
    }
}

/** ZIP magic bytes (`PK\x03\x04`). Uzantıya değil ilk baytlara bakılır. */
object ArchiveMagic {
    private val ZIP_LOCAL_FILE = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    fun isZip(bytes: ByteArray): Boolean {
        if (bytes.size < ZIP_LOCAL_FILE.size) return false
        return ZIP_LOCAL_FILE.indices.all { index -> bytes[index] == ZIP_LOCAL_FILE[index] }
    }

    fun isZip(header: java.io.InputStream): Boolean {
        val bytes = ByteArray(ZIP_LOCAL_FILE.size)
        var read = 0
        while (read < bytes.size) {
            val count = header.read(bytes, read, bytes.size - read)
            if (count <= 0) break
            read += count
        }
        return read == bytes.size && isZip(bytes)
    }
}
