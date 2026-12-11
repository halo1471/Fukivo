package com.example.panelceviri.domain.translation

import java.util.Locale

/** Deneme Çevirisi sonuçlarına geçen süreyi ekler. */
object TranslationElapsed {

    /** 850 -> "850 ms", 1830 -> "1.8 sn". */
    fun format(millis: Long): String {
        val safe = millis.coerceAtLeast(0L)
        return if (safe < 1_000L) {
            "$safe ms"
        } else {
            String.format(Locale.US, "%.1f sn", safe / 1_000.0)
        }
    }

    /** "Deneme çevirisi başarılı." + 1830 -> "Deneme çevirisi başarılı (1.8 sn)." */
    fun append(message: String, millis: Long): String {
        val base = message.trim().removeSuffix(".")
        return "$base (${format(millis)})."
    }
}
