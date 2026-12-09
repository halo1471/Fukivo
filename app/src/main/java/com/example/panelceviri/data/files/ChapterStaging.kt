package com.example.panelceviri.data.files

import com.example.panelceviri.domain.library.LibraryNaming
import java.io.File
import java.io.IOException
import java.util.UUID

/** Geçici klasörde indirilmiş bir sayfa. [index] 1 tabanlı sıra numarasıdır. */
data class StagedPage(
    val index: Int,
    val file: File,
    val format: ImageFormat,
    val width: Int,
    val height: Int,
    val hash: String,
)

/** Bölüm klasörüne taşınmış bir sayfa. */
data class FinalizedPage(
    val index: Int,
    val file: File,
    val format: ImageFormat,
    val width: Int,
    val height: Int,
    val hash: String,
)

data class FinalizedChapter(
    val directory: File,
    val pages: List<FinalizedPage>,
    val missingIndices: List<Int>,
)

/**
 * İndirmeleri önce `library/.tmp` altında toplar, tamamlanınca bölüm klasörüne
 * taşır. İptalde geçici klasör silinir; yarım bölüm kalmaz.
 */
class ChapterStaging(
    private val tempRoot: File,
) {

    fun createTempDirectory(): File {
        if (!tempRoot.isDirectory && !tempRoot.mkdirs() && !tempRoot.isDirectory) {
            throw IOException("Geçici klasör oluşturulamadı: ${tempRoot.absolutePath}")
        }
        val directory = File(tempRoot, "chapter-${UUID.randomUUID()}")
        if (!directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Geçici klasör oluşturulamadı: ${directory.absolutePath}")
        }
        return directory
    }

    /** Kalıcı kuyruk öğesi için deterministik geçici klasör (`queue-<id>`). */
    fun tempDirectoryFor(queueItemId: Long): File {
        if (!tempRoot.isDirectory && !tempRoot.mkdirs() && !tempRoot.isDirectory) {
            throw IOException("Geçici klasör oluşturulamadı: ${tempRoot.absolutePath}")
        }
        val directory = File(tempRoot, "queue-$queueItemId")
        if (!directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Geçici klasör oluşturulamadı: ${directory.absolutePath}")
        }
        return directory
    }

    /**
     * Deterministik klasördeki `raw-####` dosyalarını tarar; bozuk/yarım
     * dosyalar dışarıda bırakılır. Çağıran IO üzerinde çalıştırmalıdır.
     */
    fun scanStagedPages(tempDirectory: File): List<StagedPage> {
        if (!tempDirectory.isDirectory) return emptyList()
        val files = tempDirectory.listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith("raw-") }
            .sortedBy { it.name }
        return files.mapNotNull { file ->
            val format = ImageFormat.entries.firstOrNull { file.name.endsWith(".${it.extension}") }
                ?: return@mapNotNull null
            val indexPart = file.name.removePrefix("raw-").substringBefore('.')
            val index = indexPart.toIntOrNull() ?: return@mapNotNull null
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@mapNotNull null
            val detected = ImageTypeDetector.detect(bytes) ?: return@mapNotNull null
            if (detected != format) return@mapNotNull null
            val (width, height) = runCatching { ImageDimensions.read(file) }.getOrDefault(0 to 0)
            // Boyut okunamasa da sihirli baytlar geçerliyse dosya sağlam sayılır;
            // yarım yazılmış dosya detect aşamasında elenir.
            StagedPage(
                index = index,
                file = file,
                format = detected,
                width = width,
                height = height,
                hash = Hashing.sha256(bytes),
            )
        }.sortedBy { it.index }
    }

    fun delete(tempDirectory: File) {
        if (!tempDirectory.exists()) return
        tempDirectory.deleteRecursively()
    }

    /**
     * Başarılı sayfaları sıralı olarak yeniden numaralandırır (`001`, `002`, ...),
     * ardından hedef klasörde çakışmayan bir bölüm dizini oluşturup dosyaları taşır.
     * [total] beklenen toplam sayfa sayısıdır; eksik sayfa numaraları döndürülür.
     */
    fun finalize(
        tempDirectory: File,
        successes: List<StagedPage>,
        targetParent: File,
        desiredChapterName: String,
        total: Int,
    ): FinalizedChapter {
        val ordered = successes.sortedBy { it.index }
        if (ordered.isEmpty()) {
            delete(tempDirectory)
            throw IOException("Kaydedilecek sayfa yok")
        }

        // Önce geçici klasör içinde sıralı adlara çevir; böylece kısmi kayıtta
        // boşluklu numaralandırma yerine 001, 002... elde edilir.
        val renamed = ordered.mapIndexed { position, page ->
            val target = File(
                tempDirectory,
                PageFileNames.fileName(position + 1, ordered.size, page.format.extension),
            )
            if (page.file.absolutePath != target.absolutePath) {
                moveFile(page.file, target)
            }
            page.copy(file = target)
        }

        if (!targetParent.isDirectory && !targetParent.mkdirs() && !targetParent.isDirectory) {
            delete(tempDirectory)
            throw IOException("Bölüm klasörü oluşturulamadı: ${targetParent.absolutePath}")
        }

        val safeName = LibraryNaming.sanitizeName(desiredChapterName).ifBlank { "Bölüm" }
        val finalName = LibraryNaming.uniqueName(safeName) { candidate ->
            File(targetParent, candidate).exists()
        }
        val finalDirectory = File(targetParent, finalName)

        // Bütün geçici klasörü tek seferde taşı; yarım bölüm kalmaması için
        // taşıma hatası durumunda hedef ve geçici klasörler temizlenir.
        try {
            moveDirectory(tempDirectory, finalDirectory)
        } catch (throwable: Throwable) {
            finalDirectory.deleteRecursively()
            delete(tempDirectory)
            throw throwable
        }

        val finalized = renamed.map { page ->
            FinalizedPage(
                index = page.index,
                file = File(finalDirectory, page.file.name),
                format = page.format,
                width = page.width,
                height = page.height,
                hash = page.hash,
            )
        }

        val successIndices = ordered.mapTo(mutableSetOf()) { it.index }
        val missing = (1..total).filterNot { it in successIndices }
        return FinalizedChapter(
            directory = finalDirectory,
            pages = finalized,
            missingIndices = missing,
        )
    }

    private fun moveDirectory(source: File, target: File) {
        if (source.absolutePath == target.absolutePath) return
        if (source.renameTo(target)) return
        if (!target.isDirectory && !target.mkdirs() && !target.isDirectory) {
            throw IOException("Bölüm klasörü oluşturulamadı: ${target.absolutePath}")
        }
        source.copyRecursively(target, overwrite = true)
        source.deleteRecursively()
        if (source.exists()) {
            throw IOException("Geçici klasör silinemedi: ${source.absolutePath}")
        }
    }

    private fun moveFile(source: File, target: File) {
        if (source.absolutePath == target.absolutePath) return
        if (source.renameTo(target)) return
        source.copyTo(target, overwrite = true)
        if (!source.delete()) {
            throw IOException("Geçici dosya silinemedi: ${source.absolutePath}")
        }
    }
}
