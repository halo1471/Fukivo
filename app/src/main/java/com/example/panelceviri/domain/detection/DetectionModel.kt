package com.example.panelceviri.domain.detection

/**
 * Yerel algılama modelleri (Aşama 13).
 *
 * Dosyalar APK'ya **gömülmez**; sabit commit hash'ine ve SHA-256'ya bağlı
 * HTTPS adresinden indirilir. Her model Apache-2.0 lisanslıdır. Boyut ve
 * özet doğrulanmadan dosya `models/` dizinine taşınmaz.
 */
enum class DetectionModelKind {
    ASCON_BUBBLE,
    PADDLE_DET,
    PADDLE_REC,
    PADDLE_DICT,

    /** Mod 1 (eski ONNX): ogkalu RT-DETR int8; yalnız tekil indirilir (67 MB). */
    ONNX_LEGACY,
}

data class DetectionModel(
    val kind: DetectionModelKind,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val version: String,
    val license: String = "Apache-2.0",
    /**
     * true ise indirilen dosya bir YAML'dır ve içinden yalnızca gerçek
     * `character_dict` liste öğeleri çıkarılıp [fileName] olarak yazılır.
     */
    val extractYamlDictionary: Boolean = false,
    /** YAML sözlüğünde beklenen giriş sayısı (bütünlük denetimi). */
    val expectedDictionaryEntries: Int = 0,
)

/**
 * Sabitlenmiş model kaynakları. URL'ler commit hash'i içerir; dal adı
 * kullanılmaz. SHA-256 ve bayt değerleri indirme sırasında doğrulanır.
 */
object DetectionModelRegistry {

    const val ASCON_COMMIT = "9a9c036fa366de697566392019ac4ec62003ab03"
    const val PADDLE_DET_COMMIT = "28fe5895c24fd108c19eb3e8479f4ab385fbfc62"
    const val PADDLE_REC_COMMIT = "b8f84f0b80c529de40b4fbb3544b84fa7233a513"
    const val LEGACY_ONNX_COMMIT = "285afd8af56c5830cb099aceeebe0c66ee632022"

    val ASCON_BUBBLE = DetectionModel(
        kind = DetectionModelKind.ASCON_BUBBLE,
        fileName = "ascon-bubble-tiny-int8.onnx",
        url = "https://huggingface.co/drmzero/ascon-bubble/resolve/$ASCON_COMMIT/" +
            "ascon-bubble-tiny-int8.onnx",
        sizeBytes = 5_591_095L,
        sha256 = "50801cf1f07cb3bdb72ef5cef946f7107004d1cddf099c3b08902e95f4038d64",
        version = "ascon-bubble-tiny-int8@$ASCON_COMMIT",
    )

    val PADDLE_DET = DetectionModel(
        kind = DetectionModelKind.PADDLE_DET,
        fileName = "ppocr_v6_det.onnx",
        url = "https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx/resolve/" +
            "$PADDLE_DET_COMMIT/inference.onnx",
        sizeBytes = 9_880_512L,
        sha256 = "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
        version = "PP-OCRv6_small_det@$PADDLE_DET_COMMIT",
    )

    val PADDLE_REC = DetectionModel(
        kind = DetectionModelKind.PADDLE_REC,
        fileName = "ppocr_v6_rec.onnx",
        url = "https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/" +
            "$PADDLE_REC_COMMIT/inference.onnx",
        sizeBytes = 21_159_378L,
        sha256 = "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
        version = "PP-OCRv6_small_rec@$PADDLE_REC_COMMIT",
    )

    val PADDLE_DICT = DetectionModel(
        kind = DetectionModelKind.PADDLE_DICT,
        fileName = "ppocr_v6_dict.txt",
        url = "https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/" +
            "$PADDLE_REC_COMMIT/inference.yml",
        sizeBytes = 150_579L,
        sha256 = "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
        version = "PP-OCRv6_small_rec_dict@$PADDLE_REC_COMMIT",
        extractYamlDictionary = true,
        expectedDictionaryEntries = 18_708,
    )

    /**
     * Mod 1 (eski ONNX + ML Kit) modeli: ogkalu RT-DETR-v2 int8.
     * APK asset'i yoksa `filesDir/models/onnx/bubble_detector.onnx` yolundan
     * yüklenir; asset varsa öncelik asset'tedir. 67 MB olduğu için toplu
     * indirmenin dışında tutulur (tekil İndir/Sil/SAF ile sunulur).
     * Kaynak: depreciation84/comic-text-and-bubble-detector-int8 (yerel
     * doğrulama: boyut + SHA-256 + çift girdili RT-DETR imzası).
     */
    val ONNX_LEGACY = DetectionModel(
        kind = DetectionModelKind.ONNX_LEGACY,
        fileName = "bubble_detector.onnx",
        url = "https://huggingface.co/depreciation84/comic-text-and-bubble-detector-int8/resolve/" +
            "$LEGACY_ONNX_COMMIT/detector_rtdetr_int8c.onnx",
        sizeBytes = 67_055_821L,
        sha256 = "d501da38f5faeac2c4fbfd5ea33f9f0b24471b22400d4c9f6bae307e7733d5a4",
        version = "ogkalu-rtdetr-int8c@$LEGACY_ONNX_COMMIT",
    )

    val all: List<DetectionModel> = listOf(ASCON_BUBBLE, PADDLE_DET, PADDLE_REC, PADDLE_DICT, ONNX_LEGACY)

    val byKind: Map<DetectionModelKind, DetectionModel> = all.associateBy { it.kind }

    /**
     * Toplu indirme boyutu (ONNX_LEGACY hariç): "Eksik tüm modelleri indir"
     * yalnız bu toplamı indirir; 67 MB legacy model tekil indirle sunulur.
     */
    val totalDownloadBytes: Long = all
        .filterNot { it.kind == DetectionModelKind.ONNX_LEGACY }
        .sumOf { it.sizeBytes }

    fun forKind(kind: DetectionModelKind): DetectionModel = byKind.getValue(kind)

    fun requiredFor(mode: com.example.panelceviri.domain.analysis.DetectionPipelineMode): List<DetectionModel> {
        val models = mutableListOf<DetectionModel>()
        if (mode.requiresBubbleModel) models += ASCON_BUBBLE
        if (mode.requiresPaddle) {
            models += PADDLE_DET
            models += PADDLE_REC
            models += PADDLE_DICT
        }
        return models
    }
}
