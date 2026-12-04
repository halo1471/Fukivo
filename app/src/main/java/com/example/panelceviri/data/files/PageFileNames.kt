package com.example.panelceviri.data.files

import java.util.Locale

/**
 * Bölüm dosyalarını `001.jpg`, `002.png` gibi sıralı adlandırır. Basamak sayısı
 * toplam sayfa sayısına göre en az 3 olacak şekilde seçilir.
 */
object PageFileNames {

    fun digitsFor(total: Int): Int = maxOf(3, total.toString().length)

    fun fileName(index: Int, total: Int, extension: String): String {
        val digits = digitsFor(total)
        return String.format(Locale.US, "%0${digits}d.%s", index, extension)
    }
}
