package com.example.panelceviri.data.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64

/**
 * `data:` URL'lerini önizleme için bitmap'e çevirir. Coil 2 veri URL'lerini
 * doğrudan desteklemediğinden yalnızca yakalama sonuç ekranında kullanılır.
 */
object DataUriDecoder {

    fun decode(dataUri: String): Bitmap? {
        if (!dataUri.startsWith("data:", ignoreCase = true)) return null
        val comma = dataUri.indexOf(',')
        if (comma <= 5) return null

        val metadata = dataUri.substring(5, comma)
        if (!metadata.contains("image/", ignoreCase = true)) return null

        val payload = dataUri.substring(comma + 1)
        val bytes = runCatching {
            if (metadata.contains(";base64", ignoreCase = true)) {
                Base64.decode(payload, Base64.DEFAULT)
            } else {
                Uri.decode(payload).toByteArray(Charsets.UTF_8)
            }
        }.getOrNull() ?: return null

        if (bytes.isEmpty()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > MAX_PREVIEW_SIZE ||
                bounds.outHeight / sampleSize > MAX_PREVIEW_SIZE
            ) {
                sampleSize *= 2
            }

            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()
    }

    private const val MAX_PREVIEW_SIZE = 512
}
