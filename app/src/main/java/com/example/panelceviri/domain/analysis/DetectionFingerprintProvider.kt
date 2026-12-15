package com.example.panelceviri.domain.analysis

/**
 * Bölümün hangi algılama modu + model sürümüyle tarandığını izleyen sağlayıcı.
 *
 * Room şeması v10 sabittir; bu bilgi DataStore'da küçük bir
 * `chapterId -> fingerprint` haritasında tutulur. Çeviri sırasında seçili mod
 * bölümün damgasıyla uyuşmazsa kullanıcıya "yeniden tara" uyarısı verilebilir.
 *
 * Varsayılan [None] uygulaması testlerde ve sağlayıcı bağlanmadığında
 * kullanılır; hiçbir yere yazmaz ve boş parmak izi döner.
 */
interface DetectionFingerprintProvider {

    /** Seçili mod + indirilmiş modellerin güncel parmak izi. */
    suspend fun current(): String

    /** Bölüm analizi tamamlandığında parmak izini kaydeder. */
    suspend fun recordChapter(chapterId: Long) = Unit

    /** Ayar/model değişikliğinden sonra önbelleği geçersiz kılar. */
    fun invalidate() = Unit

    object None : DetectionFingerprintProvider {
        override suspend fun current(): String = ""
    }
}
