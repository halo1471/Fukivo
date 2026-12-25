package com.example.panelceviri.data.files

import com.example.panelceviri.data.analysis.DetectionSettingsStore
import com.example.panelceviri.ml.stitch.StitchResult
import com.example.panelceviri.ml.stitch.WebtoonSmartStitcher
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Dosyayı hedefe güvenle taşır: hedef varsa silinir, önce `renameTo`, olmazsa
 * `copyTo` + kaynak silme. Hedefin gerçekten yazıldığını doğrular.
 */
internal fun moveFileSafely(source: File, target: File): Boolean {
    if (!source.isFile) return false
    if (target.exists() && target.absolutePath != source.absolutePath && !deleteFileSafely(target)) {
        return false
    }
    if (source.renameTo(target)) return target.isFile && target.length() > 0
    return runCatching {
        source.copyTo(target, overwrite = true)
        source.delete()
        target.isFile && target.length() > 0
    }.getOrDefault(false)
}

/**
 * Dosyayı siler; Windows'ta decode edilmiş bitmap tutamacı bırakınca silme
 * başarısız olabileceği için bir kez GC sonrası yeniden dener. Android'de
 * normal delete yeterlidir.
 */
internal fun deleteFileSafely(file: File): Boolean {
    if (!file.exists()) return true
    repeat(5) { attempt ->
        if (file.delete() || !file.exists()) return true
        if (attempt < 4) {
            System.gc()
            try {
                Thread.sleep(20)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return !file.exists()
            }
        }
    }
    return !file.exists()
}

private val smartStitchRunSequence = AtomicLong(0L)

/** Çakışmasız SmartStitch çalışma kimliği; aynı milisaniyedeki ardışık turlar farklı ad alır. */
internal fun nextSmartStitchRunId(): String {
    val now = System.currentTimeMillis()
    return smartStitchRunSequence.updateAndGet { previous -> maxOf(previous + 1, now) }.toString()
}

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
     * dilimlere böler. Dilimler benzersiz `smart-<runId>-%04d.png` adlarıyla
     * kök klasöre taşınır; eski sayfalar ancak tüm yeni dilimler yazıldıktan
     * sonra silinir.
     */
    suspend fun restitchDirectory(
        directory: File,
        dimensions: List<Pair<Int, Int>>,
        runId: String = nextSmartStitchRunId(),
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
            val published = publishSlices(directory, result.outputFiles, pages, runId)
            result.copy(outputFiles = published)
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
        runId: String = nextSmartStitchRunId(),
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
            val targets = publishSlices(tempDirectory, result.outputFiles, ordered.map { it.file }, runId)
            targets.mapIndexed { index, target ->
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

    /**
     * Yeni dilimleri benzersiz hedeflere taşır; tüm taşıma ve doğrulama
     * bitmeden eski dosyalara dokunmaz. Hata halinde bu turda yazılan yeni
     * hedefleri temizler, orijinalleri olduğu gibi bırakır.
     */
    private fun publishSlices(
        directory: File,
        slices: List<File>,
        oldFiles: List<File>,
        runId: String,
    ): List<File> {
        val targets = slices.mapIndexed { index, _ ->
            File(directory, "smart-$runId-%04d.png".format(index + 1))
        }
        val created = mutableListOf<File>()
        var currentIndex = 0
        try {
            slices.forEachIndexed { index, slice ->
                currentIndex = index
                val target = targets[index]
                if (!moveFileSafely(slice, target)) {
                    error(
                        "dilim taşınamadı: ${target.name} srcExists=${slice.exists()} " +
                            "srcLen=${slice.length()} targetExists=${target.exists()}",
                    )
                }
                created += target
            }
            currentIndex = targets.size
            val targetPaths = targets.map { it.absolutePath }.toSet()
            oldFiles
                .filter { it.absolutePath !in targetPaths }
                .forEach { deleteFileSafely(it) }
            return targets
        } catch (error: Throwable) {
            created.forEach { deleteFileSafely(it) }
            if (currentIndex < targets.size) {
                val partial = targets[currentIndex]
                // Engel klasör gibi önceden var olan hedeflere dokunma; yalnız yarım dosyayı temizle.
                if (!partial.isDirectory) deleteFileSafely(partial)
            }
            throw error
        }
    }

    private companion object {
        val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
    }
}
