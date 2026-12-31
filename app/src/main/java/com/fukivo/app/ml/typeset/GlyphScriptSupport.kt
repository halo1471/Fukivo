package com.fukivo.app.ml.typeset

/**
 * Latin çizgi roman fontları CJK, Arapça veya Kiril gliflerini kapsamayabilir.
 * Bu betiklerde sistem sans fontuna düşerek boş kutu (□) oluşumunu engeller.
 */
object GlyphScriptSupport {

    fun isCjk(ch: Char): Boolean =
        ch in '\u3000'..'\u303F' ||
            ch in '\u3040'..'\u30FF' ||
            ch in '\u3400'..'\u4DBF' ||
            ch in '\u4E00'..'\u9FFF' ||
            ch in '\uAC00'..'\uD7AF' ||
            ch in '\uF900'..'\uFAFF' ||
            ch in '\uFF00'..'\uFFEF'

    fun isArabic(ch: Char): Boolean =
        ch in '\u0600'..'\u06FF' ||
            ch in '\u0750'..'\u077F' ||
            ch in '\u08A0'..'\u08FF' ||
            ch in '\uFB50'..'\uFDFF' ||
            ch in '\uFE70'..'\uFEFF'

    fun isCyrillic(ch: Char): Boolean = ch in '\u0400'..'\u04FF'

    /** CJK, Arapça veya Kiril içeren metin seçili Latin fontuyla çizilmez. */
    fun requiresSystemFallback(text: String): Boolean =
        text.any { isCjk(it) || isArabic(it) || isCyrillic(it) }

    fun shouldUseFallback(text: String, primarySupportsText: Boolean): Boolean =
        !primarySupportsText || requiresSystemFallback(text)
}
