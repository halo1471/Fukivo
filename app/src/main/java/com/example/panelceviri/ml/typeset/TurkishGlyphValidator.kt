package com.example.panelceviri.ml.typeset

/**
 * Türkçe glif doğrulayıcı (#22). Fontun Türkçe karakterleri kapsayıp kapsamadığını
 * denetler; eksik glif varsa çağıran taraf kalın sans fallback'ine düşer.
 * Hem AndroidTypesetter hem TranslationRenderOverlay aynı doğrulayıcıyı kullanır.
 */
object TurkishGlyphValidator {

    /** Türkçe'ye özgü harfler (büyük/küçük). */
    val TURKISH_CHARS: Set<Char> = "çÇğĞıİöÖşŞüÜ".toSet()

    /** Font doğrulaması için tam Türkçe alfabe deneme metni. */
    const val TEST_CHARS: String =
        "abcçdefgğhıijklmnoöprsştuüvyzABCÇDEFGĞHIİJKLMNOÖPRSŞTUÜVYZ0123456789.,:;!?…'\"()- "

    fun missingGlyphs(text: String, hasGlyph: (Char) -> Boolean): List<Char> =
        text.toSet().filter { ch -> !ch.isWhitespace() && !hasGlyph(ch) }

    fun supports(text: String, hasGlyph: (Char) -> Boolean): Boolean =
        missingGlyphs(text, hasGlyph).isEmpty()

    /** Fontun Türkçe alfabenin tamamını kapsayıp kapsamadığı. */
    fun supportsFullTurkish(hasGlyph: (Char) -> Boolean): Boolean =
        supports(TEST_CHARS, hasGlyph)

    fun missingTurkishGlyphs(hasGlyph: (Char) -> Boolean): List<Char> =
        missingGlyphs(TEST_CHARS, hasGlyph)
}
