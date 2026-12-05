package com.example.panelceviri.extension

import java.io.File
import java.security.MessageDigest

/** APK dosyasinin SHA-256 ozetini hesaplar. */
object ApkHasher {

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String {
        val digits = "0123456789abcdef"
        val output = StringBuilder(size * 2)
        for (byte in this) {
            val value = byte.toInt() and 0xff
            output.append(digits[value ushr 4])
            output.append(digits[value and 0x0f])
        }
        return output.toString()
    }
}
