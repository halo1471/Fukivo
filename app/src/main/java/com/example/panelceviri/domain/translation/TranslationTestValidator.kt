package com.example.panelceviri.domain.translation

/**
 * "Deneme Çevirisi" sonucunu doğrular.
 *
 * Yalnızca test uç noktasında kullanılır: boş yanıt veya test cümlesinin
 * çevrilmeden aynen dönmesi başarı sayılmaz. Gerçek manga baloncuklarında
 * kısa metnin/özel ismin kaynakla aynı kalması bu doğrulamaya tabi değildir.
 */
object TranslationTestValidator {

    sealed interface Result {
        data object Blank : Result
        data object SourceEcho : Result
        data class Accepted(val text: String) : Result
    }

    fun validate(source: String, translated: String): Result {
        val text = translated.trim()
        if (text.isBlank()) return Result.Blank
        if (text.equals(source.trim(), ignoreCase = true)) return Result.SourceEcho
        return Result.Accepted(text)
    }
}
