package com.example.panelceviri.data.render

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Koharu köprüsünden dönen temizlenmiş sayfa PNG'lerinin disk önbelleği.
 *
 * Anahtar `sha256("$pagePath|${kaynak.length()}|${kaynak.lastModified()}")`:
 * sayfa SmartStitch ile değişirse eski önbellek kendiliğinden geçersiz olur.
 * Toplam boyut [MAX_BYTES]'ı aşınca en eski dosyalar silinir. Room şemasına
 * dokunmaz; yalnız `cacheDir/koharu_clean/` altında çalışır.
 */
@Singleton
class KoharuCleanPageCache @Inject constructor(
    @ApplicationContext context: Context,
) {

    private val root: File = File(context.cacheDir, DIR_NAME)

    /** Temiz PNG'yi kaydeder ve dosyayı döndürür (yazılamazsa null). */
    fun put(pagePath: String, pngBytes: ByteArray): File? = runCatching {
        root.mkdirs()
        val target = File(root, key(pagePath) + ".png")
        target.writeBytes(pngBytes)
        trim()
        target
    }.getOrNull()

    /** Kaynak sayfa değişmediyse geçerli temiz PNG, yoksa null. */
    fun get(pagePath: String): File? = runCatching {
        val source = File(pagePath)
        if (!source.isFile) return null
        val target = File(root, key(pagePath) + ".png")
        if (target.isFile && target.length() > 0L) {
            // LRU dokunuşu: en son kullanılan sona taşınır.
            target.setLastModified(System.currentTimeMillis())
            target
        } else {
            null
        }
    }.getOrNull()

    fun deleteForPages(pagePaths: List<String>) {
        for (pagePath in pagePaths) {
            runCatching { File(root, key(pagePath) + ".png").delete() }
        }
    }

    fun clearAll() {
        runCatching { root.deleteRecursively() }
    }

    private fun key(pagePath: String): String {
        val source = File(pagePath)
        val raw = "$pagePath|${source.length()}|${source.lastModified()}"
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun trim() {
        val files = root.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= MAX_BYTES) break
            val length = file.length()
            if (file.delete()) total -= length
        }
    }

    companion object {
        const val DIR_NAME = "koharu_clean"
        const val MAX_BYTES = 200L * 1024L * 1024L
    }
}
