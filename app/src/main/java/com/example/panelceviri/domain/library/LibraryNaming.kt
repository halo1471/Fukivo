package com.example.panelceviri.domain.library

/**
 * Dosya sistemi ve veritabanında kullanılan klasör adlarını güvenli hale getirir.
 * Kurallar saf tutulur; Android framework'üne bağımlı değildir.
 */
object LibraryNaming {

    const val MAX_NAME_LENGTH = 100

    private val INVALID_CHARACTERS = Regex("""[\\/:*?"<>|]""")
    private val CONTROL_CHARACTERS = Regex("[\\p{Cntrl}]")
    private val WHITESPACE = Regex("\\s+")

    /**
     * `\ / : * ? " < > |` karakterlerini siler, kontrol karakterlerini ve fazla boşlukları
     * temizler, sondaki noktaları kaldırır. Sonuç boş olabilir; çağıran taraf doğrulamalıdır.
     */
    fun sanitizeName(raw: String): String = raw
        .replace(CONTROL_CHARACTERS, "")
        .replace(INVALID_CHARACTERS, "")
        .replace(WHITESPACE, " ")
        .trim()
        .trimEnd('.')
        .trim()
        .take(MAX_NAME_LENGTH)
        .trim()

    /**
     * [desired] adı kullanılıyorsa sonuna sırasıyla "(2)", "(3)" ... ekleyerek boş bir ad bulur.
     */
    fun uniqueName(desired: String, isTaken: (String) -> Boolean): String {
        if (!isTaken(desired)) return desired
        var index = 2
        while (true) {
            val candidate = "$desired ($index)"
            if (!isTaken(candidate)) return candidate
            index++
        }
    }
}
