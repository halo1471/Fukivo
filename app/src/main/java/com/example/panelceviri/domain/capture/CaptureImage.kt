package com.example.panelceviri.domain.capture

/**
 * Yakalanan bir sayfa görseli. [url] mutlaktır; [type] görselin kaynağını belirtir.
 */
data class CaptureImage(
    val url: String,
    val type: CaptureImageType,
    val width: Int,
    val height: Int,
    val index: Int,
) {
    val isBlob: Boolean get() = type == CaptureImageType.BLOB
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
