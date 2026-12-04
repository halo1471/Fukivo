package com.example.panelceviri.domain.capture

/**
 * Yakalanan bir sayfa görseli. [url] mutlaktır; [type] görselin kaynağını belirtir.
 * [noReferrer] indirme sırasında `Referer` başlığının gönderilip gönderilmeyeceğini belirler.
 * [failed] lazy yüklenemeyen sayfa yer tutucusudur; sıra korunur ama indirilemez.
 */
data class CaptureImage(
    val url: String,
    val type: CaptureImageType,
    val width: Int,
    val height: Int,
    val index: Int,
    val noReferrer: Boolean = false,
    val failed: Boolean = false,
) {
    val isBlob: Boolean get() = type == CaptureImageType.BLOB
    val isSelectable: Boolean get() = !failed
}

enum class CaptureImageType(val wireValue: String) {
    HTTP("http"),
    DATA("data"),
    BLOB("blob"),
    ;

    companion object {
        fun fromWire(value: String?): CaptureImageType = when (value?.trim()?.lowercase()) {
            DATA.wireValue -> DATA
            BLOB.wireValue -> BLOB
            else -> HTTP
        }
    }
}
