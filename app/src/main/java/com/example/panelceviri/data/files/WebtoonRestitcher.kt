package com.example.panelceviri.data.files

import com.example.panelceviri.data.analysis.DetectionSettingsStore
import com.example.panelceviri.ml.stitch.StitchResult
import com.example.panelceviri.ml.stitch.WebtoonSmartStitcher
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Webtoon akıllı dilimlemeyi (SmartStitch) ayara bağlı çalıştıran veri katmanı
 * köprüsü. Ayar kapalıysa veya sayfalar dikey şerit karakterinde değilse
 * ([WebtoonSmartStitcher.isWebtoonSeries]) hiçbir şeye dokunmaz; klasik manga
 * sayfaları asla yeniden dilimlenmez.
 */
@Singleton
class WebtoonRestitcher @Inject constructor(
    private val detectionSettings: DetectionSettingsStore,
) {

    suspend fun isEnabled(): Boolean = detectionSettings.smartStitchWebtoonEnabledNow()

    /**
     * Hazırlanmış bölüm klasöründeki sıralı görselleri yerinde güvenli
     * dilimlere böler. Dilimler `smart-0001.png` olarak kök klasöre taşınır,
     * orijinal sayfalar silinir.
     */
    suspend fun restitchDirectory(
        directory: File,
        dimensions: List<Pair<Int, Int>>,
    ): StitchResult? = withContext(Dispatchers.Default) {
        if (!isEnabled()) return@withContext null
        if (!WebtoonSmartStitcher.isWebtoonSeries(dimensions)) return@withContext null
        val pages = directory.listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
            .sortedBy { it.name }
        if (pages.isEmpty()) return@withContext null
        val sliceDir = File(directory, ".smart_stitch")
        sliceDir.deleteRecursively()
        try {
            val result = WebtoonSmartStitcher.restitchFiles(pages, sliceDir)
            pages.forEach { it.delete() }
            result.outputFiles.forEachIndexed { index, slice ->
                slice.renameTo(File(directory, "smart-%04d.png".format(index + 1)))
            }
            result.copy(
                outputFiles = directory.listFiles().orEmpty()
                    .filter { it.isFile }
                    .sortedBy { it.name },
            )
        } finally {
            sliceDir.deleteRecursively()
        }
    }

    /**
     * İndirme geçici klasöründeki başarılı sayfaları gerekirse yeniden
     * dilimler; gerçek (width, height, sha256) değerleriyle yeni
     * [StagedPage] listesi döndürür. Uygulanmadıysa null (çağıran orijinali kullanır).
     */
    suspend fun restitchStaged(
        tempDirectory: File,
        successes: List<StagedPage>,
    ): List<StagedPage>? = withContext(Dispatchers.Default) {
        if (successes.size < 2) return@withContext null
        if (!isEnabled()) return@withContext null
        val ordered = successes.sortedBy { it.index }
        if (!WebtoonSmartStitcher.isWebtoonSeries(ordered.map { it.width to it.height })) {
            return@withContext null
        }
        val sliceDir = File(tempDirectory, ".smart_stitch")
        sliceDir.deleteRecursively()
        try {
            val result = WebtoonSmartStitcher.restitchFiles(ordered.map { it.file }, sliceDir)
            ordered.forEach { it.file.delete() }
            result.outputFiles.mapIndexed { index, slice ->
                val target = File(tempDirectory, "smart-%04d.png".format(index + 1))
                slice.renameTo(target)
                val bytes = target.readBytes()
                val (width, height) = ImageDimensions.read(target)
                StagedPage(
                    index = index + 1,
                    file = target,
                    format = ImageFormat.PNG,
                    width = width,
                    height = height,
                    hash = Hashing.sha256(bytes),
                )
            }
        } finally {
            sliceDir.deleteRecursively()
        }
    }

    private companion object {
        val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
    }
}
