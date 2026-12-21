package com.example.panelceviri.data.render

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Koharu köprüsünden dönen sayfa PNG'lerinin disk önbelleği.
 *
 * İki katman aynı klasörde:
 * - temiz sayfa (`clean`): metinsiz, inpaint edilmiş tam sayfa,
 * - bitmiş render (`full`): Koharu'nun kendi font ve yerleşimiyle çevrilmiş sayfa.
 *
 * Anahtar `sha256("<katman>|$pagePath|${kaynak.length()}|${kaynak.lastModified()}")`:
 * sayfa SmartStitch ile değişirse eski önbellek kendiliğinden geçersiz olur.
 * Toplam boyut [MAX_BYTES]'ı aşınca en eski dosyalar silinir. Room şemasına
 * dokunmaz; yalnız `cacheDir/koharu_clean/` altında çalışır.
 */
@Singleton
class KoharuCleanPageCache @Inject constructor(
    @ApplicationContext context: Context,
) {

    private val root: File = File(context.cacheDir, DIR_NAME)
    private val deleteGenerationCounter = AtomicLong(0L)

    /** Önbellek silindikçe artar; okuyucu oturumluk işaretlerini buna göre tazeler. */
    val deleteGeneration: Long get() = deleteGenerationCounter.get()

    /** Temiz (metinsiz) sayfa PNG'sini kaydeder. */
    fun put(pagePath: String, pngBytes: ByteArray): File? = put(Layer.CLEAN, pagePath, pngBytes)

    /** Temiz (metinsiz) sayfa PNG'si; kaynak değişmediyse. */
    fun get(pagePath: String): File? = get(Layer.CLEAN, pagePath)

    /** Koharu'nun çevirip dizdiği bitmiş sayfa PNG'sini kaydeder. */
    fun putFullRendered(pagePath: String, pngBytes: ByteArray): File? =
        put(Layer.FULL, pagePath, pngBytes)

    /** Bitmiş render PNG'si; kaynak değişmediyse. */
    fun getFullRendered(pagePath: String): File? = get(Layer.FULL, pagePath)

    /**
     * Sayfanın [stageKey] aşaması tamamlandı işaretini yazar (1 bayt).
     * Anahtar kaynak dosyanın boyut/mtime'ına bağlıdır; sayfa değişince
     * işaret kendiliğinden geçersiz olur. Room şemasına dokunmaz.
     */
    fun markStageDone(pagePath: String, stageKey: String) {
        runCatching {
            root.mkdirs()
            val target = markerFile(stageKey, pagePath)
            target.writeBytes(byteArrayOf(1))
        }
    }

    /** [stageKey] aşaması bu sayfa için tamamlandı mı; kaynak değiştiyse false. */
    fun isStageDone(pagePath: String, stageKey: String): Boolean = runCatching {
        val source = File(pagePath)
        if (!source.isFile) return@runCatching false
        val target = markerFile(stageKey, pagePath)
        if (target.isFile && target.length() > 0L) {
            target.setLastModified(System.currentTimeMillis())
            true
        } else {
            false
        }
    }.getOrDefault(false)

    /**
     * Sayfaların aşama işaretlerini siler. [stageKey] null ise bilinen tüm
     * aşamalar silinir.
     */
    fun clearStageDone(pagePaths: List<String>, stageKey: String? = null) {
        val keys = if (stageKey == null) KNOWN_STAGE_KEYS else listOf(stageKey)
        for (pagePath in pagePaths) {
            for (key in keys) {
                runCatching { markerFile(key, pagePath).delete() }
            }
        }
    }

    /** Sayfaların her iki katman önbelleğini ve aşama işaretlerini siler. */
    fun deleteForPages(pagePaths: List<String>) {
        for (pagePath in pagePaths) {
            for (layer in Layer.entries) {
                runCatching { File(root, key(layer, pagePath) + ".png").delete() }
            }
        }
        clearStageDone(pagePaths)
        deleteGenerationCounter.incrementAndGet()
    }

    /**
     * Çeviri temizliğinde yalnız bitmiş render katmanını siler; temiz sayfa
     * kalır. Çeviriyle ilgili tamamlanma işaretleri de temizlenir.
     */
    fun deleteFullForPages(pagePaths: List<String>) {
        for (pagePath in pagePaths) {
            runCatching { File(root, key(Layer.FULL, pagePath) + ".png").delete() }
        }
        clearStageDone(pagePaths, STAGE_FULL)
        clearStageDone(pagePaths, STAGE_INPAINT_TRANSLATE)
        deleteGenerationCounter.incrementAndGet()
    }

    /**
     * Yalnız bitmiş render katmanı PNG'lerini siler; aşama işaretlerine dokunmaz.
     * Yerel çeviri Koharu render'ının yerine geçtiğinde kullanılır.
     */
    fun deleteFullRenderedForPages(pagePaths: List<String>) {
        for (pagePath in pagePaths) {
            runCatching { File(root, key(Layer.FULL, pagePath) + ".png").delete() }
        }
        deleteGenerationCounter.incrementAndGet()
    }

    fun clearAll() {
        runCatching { root.deleteRecursively() }
        deleteGenerationCounter.incrementAndGet()
    }

    private fun put(layer: Layer, pagePath: String, pngBytes: ByteArray): File? = runCatching {
        root.mkdirs()
        val target = File(root, key(layer, pagePath) + ".png")
        target.writeBytes(pngBytes)
        trim()
        target
    }.getOrNull()

    private fun get(layer: Layer, pagePath: String): File? = runCatching {
        val source = File(pagePath)
        if (!source.isFile) return null
        val target = File(root, key(layer, pagePath) + ".png")
        if (target.isFile && target.length() > 0L) {
            // LRU dokunuşu: en son kullanılan sona taşınır.
            target.setLastModified(System.currentTimeMillis())
            target
        } else {
            null
        }
    }.getOrNull()

    private fun key(layer: Layer, pagePath: String): String = keyFor(layer.prefix, pagePath)

    private fun keyFor(prefix: String, pagePath: String): String {
        val source = File(pagePath)
        val raw = "$prefix|$pagePath|${source.length()}|${source.lastModified()}"
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun markerFile(stageKey: String, pagePath: String): File =
        File(root, keyFor("done|$stageKey", pagePath) + ".done")

    private fun trim() {
        val all = root.listFiles()?.filter { it.isFile } ?: return
        if (all.sumOf { it.length() } <= MAX_BYTES) return
        val markers = all.filter { it.name.endsWith(".done") }
        val others = all.filterNot { it.name.endsWith(".done") }
            .sortedBy { it.lastModified() }
        var total = all.sumOf { it.length() }
        // Normal PNG önbellekleri önce silinir; küçük .done işaretleri en sonda.
        for (file in others + markers.sortedBy { it.lastModified() }) {
            if (total <= MAX_BYTES) break
            val length = file.length()
            if (file.delete()) total -= length
        }
    }

    /** Önbellek katmanı: anahtar öneki sabittir, böylece iki katman çakışmaz. */
    private enum class Layer(val prefix: String) {
        CLEAN("clean"),
        FULL("full"),
    }

    companion object {
        const val DIR_NAME = "koharu_clean"
        const val STAGE_FULL = "full"
        const val STAGE_DETECT_OCR = "detect_ocr"
        const val STAGE_INPAINT_TRANSLATE = "inpaint_translate"
        val KNOWN_STAGE_KEYS = listOf(STAGE_FULL, STAGE_DETECT_OCR, STAGE_INPAINT_TRANSLATE)
        // Tek bölüm iki katmanla ~140 MB tutuyor (66 kayıpsız PNG sayfası).
        // Klasör tüm bölümlerce paylaşıldığı için 200 MB ikinci bölümde
        // ilk çevrilen sayfaların render'ını siliyordu.
        const val MAX_BYTES = 500L * 1024L * 1024L
    }
}
