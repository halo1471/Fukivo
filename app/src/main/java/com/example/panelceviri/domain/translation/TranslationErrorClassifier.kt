package com.example.panelceviri.domain.translation

/**
 * HTTP/hata kodlarini gecici/kalici olarak siniflandirir.
 *
 * Gecici: 408, 429, 500, 502, 503, 504, timeout, ag hatasi.
 * Kalici: 400, 401, 403, 404, 422, anahtar/izin hatalari.
 */
object TranslationErrorClassifier {

    fun classifyHttp(code: Int): TranslationErrorKind = when (code) {
        408, 425, 429, 500, 502, 503, 504 -> TranslationErrorKind.TRANSIENT
        401, 403 -> TranslationErrorKind.PERMANENT
        400, 404, 405, 415, 422 -> TranslationErrorKind.PERMANENT
        in 500..599 -> TranslationErrorKind.TRANSIENT
        in 400..499 -> TranslationErrorKind.PERMANENT
        else -> TranslationErrorKind.TRANSIENT
    }

    fun isTransient(kind: TranslationErrorKind): Boolean =
        kind == TranslationErrorKind.TRANSIENT

    /** Bir istisnayi hata sinifina cevirir. */
    fun classifyThrowable(error: Throwable): TranslationErrorKind = when (error) {
        is TranslationException -> error.kind
        is java.net.SocketTimeoutException -> TranslationErrorKind.TRANSIENT
        is java.net.UnknownHostException -> TranslationErrorKind.TRANSIENT
        is java.io.IOException -> TranslationErrorKind.TRANSIENT
        else -> TranslationErrorKind.PERMANENT
    }

    /** Sayfa sonunda tekrar denenebilir mi? */
    fun isRetryable(error: Throwable): Boolean =
        isTransient(classifyThrowable(error))
}
