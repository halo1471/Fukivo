package com.example.panelceviri.data.analysis

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Normal "Baloncukları tara (OCR)" ve "Çevir" işlemlerinin sayfa başına kalıcı
 * ilerleme işaretçileri.
 *
 * `filesDir/stage_progress/` altında (EACCES riski yok) her tamamlanan sayfa
 * için 1 baytlık `.done` dosyası tutar. Anahtar
 * `sha256("<stage>|$pagePath|${kaynak.length()}|${kaynak.lastModified()}")`
 * olduğundan SmartStitch veya dosya değişince işaret kendiliğinden geçersiz
 * olur. Koharu işaretlerinden ayrı klasör ve ayrı stage adları kullanır.
 * Room şemasına dokunmaz.
 */
@Singleton
class LocalStageProgressStore @Inject constructor(
    @ApplicationContext context: Context,
) {

    private val root: File = File(context.filesDir, DIR_NAME)

    /** Sayfa [stage] işlemini başarıyla bitirdi olarak işaretlenir. */
    fun markDone(pagePath: String, stage: String) {
        runCatching {
            val source = File(pagePath)
            if (!source.isFile) return@runCatching
            root.mkdirs()
            markerFile(source, stage).writeBytes(byteArrayOf(1))
        }
    }

    /** Sayfa [stage] işlemi bu kaynak dosya sürümü için bitti mi? */
    fun isDone(pagePath: String, stage: String): Boolean = runCatching {
        val source = File(pagePath)
        if (!source.isFile) return@runCatching false
        val marker = markerFile(source, stage)
        marker.isFile && marker.length() > 0L
    }.getOrDefault(false)

    /**
     * Sayfaların [stage] işaretlerini siler. [stage] null ise bilinen tüm
     * aşamalar ("analyze" ve "translate") silinir.
     */
    fun clear(pagePaths: List<String>, stage: String? = null) {
        val stages = if (stage == null) KNOWN_STAGES else listOf(stage)
        for (pagePath in pagePaths) {
            val source = File(pagePath)
            if (!source.isFile) continue
            for (key in stages) {
                runCatching { markerFile(source, key).delete() }
            }
        }
    }

    /** Testler ve tam sıfırlama için tüm klasörü siler. */
    fun clearAll() {
        runCatching { root.deleteRecursively() }
    }

    private fun markerFile(source: File, stage: String): File {
        val raw = "$stage|${source.absolutePath}|${source.length()}|${source.lastModified()}"
        val key = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(root, key + ".done")
    }

    companion object {
        const val DIR_NAME = "stage_progress"
        const val STAGE_ANALYZE = "analyze"
        const val STAGE_TRANSLATE = "translate"
        val KNOWN_STAGES = listOf(STAGE_ANALYZE, STAGE_TRANSLATE)
    }
}
