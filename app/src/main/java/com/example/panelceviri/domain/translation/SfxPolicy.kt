package com.example.panelceviri.domain.translation

/**
 * Ses efekti (SFX) baloncuklarinin gonderilmesini denetler.
 *
 * Varsayilan kapalidir: kullanici acmadikca hicbir SFX baloncugu motora gitmez.
 */
object SfxPolicy {

    /** Gonderilecek baloncuk listesini SFX ayarlarina gore suzer. */
    fun filter(bubbles: List<TranslationBubble>, settings: TranslationSettings): List<TranslationBubble> {
        if (settings.translateSfx) return bubbles
        return bubbles.filter { !it.isSfx }
    }

    /** "Sil ve yerine yaz" secenegi yalnizca SFX cevirisi acikken anlamli. */
    fun shouldRemoveOriginal(settings: TranslationSettings): Boolean =
        settings.translateSfx && settings.replaceSfx
}
