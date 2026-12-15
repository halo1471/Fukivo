package com.example.panelceviri.domain.detection

/**
 * Model silindiğinde ilgili ONNX oturumlarını bellekten düşürür (Aşama 13.1).
 *
 * Dosya silindikten sonra oturum açık kalırsa bellek ve dosya tutamacı sızar;
 * bu yüzden silme akışı önce dosyayı kaldırır, sonra bu arayüzü çağırır.
 */
fun interface ModelSessionReleaser {

    suspend fun release(kind: DetectionModelKind)

    companion object {
        /** Testler ve isteğe bağlı bağımlılık için boş uygulama. */
        val None: ModelSessionReleaser = ModelSessionReleaser { }
    }
}
