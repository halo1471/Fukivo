package com.example.panelceviri.data.files

import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest

/** Dosyayı belleğe decode etmeden boyutlarını okur. */
object ImageDimensions {

    fun read(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        return try {
            BitmapFactory.decodeFile(file.absolutePath, options)
            options.outWidth.coerceAtLeast(0) to options.outHeight.coerceAtLeast(0)
        } catch (error: Exception) {
            // Bozuk/yarım dosya tüm sayfa indirmesini düşürmemeli; boyut bilinmiyor sayılır.
            0 to 0
        }
    }
}

object Hashing {

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(digest.size * 2) {
            digest.forEach { byte -> append("%02x".format(byte)) }
        }
    }
}
