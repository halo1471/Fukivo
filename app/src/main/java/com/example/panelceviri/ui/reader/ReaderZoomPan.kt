package com.example.panelceviri.ui.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/**
 * Okuyucu serbest yakınlaştırma/pan matematiği (saf, test edilebilir).
 *
 * Ölçek 1x–4x arasındadır. Kaydırılabilirlik kuralı: yakınlaştırılmışken
 * (`scale > 1.01f`) liste/pager kaydırması kapanır ve tek parmak pan devreye girer.
 */
internal object ReaderZoomPan {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 4f
    const val DOUBLE_TAP_SCALE = 2.5f
    const val SCROLL_ENABLED_MAX_SCALE = 1.01f

    fun clampScale(scale: Float): Float = scale.coerceIn(MIN_SCALE, MAX_SCALE)

    fun isScrollEnabled(scale: Float): Boolean = scale <= SCROLL_ENABLED_MAX_SCALE

    /**
     * [layoutSize] içinde [scale] ile çizilen içeriğin izin verilen en büyük
     * ötelemesini döndürür: içerik kenarı yerleşim sınırını aşamaz, boşluk oluşmaz.
     */
    fun maxPan(layoutSize: Size, scale: Float): Offset {
        val clamped = clampScale(scale)
        val spareX = ((layoutSize.width * clamped) - layoutSize.width) / 2f
        val spareY = ((layoutSize.height * clamped) - layoutSize.height) / 2f
        return Offset(spareX.coerceAtLeast(0f), spareY.coerceAtLeast(0f))
    }

    fun clampPan(offset: Offset, layoutSize: Size, scale: Float): Offset {
        val max = maxPan(layoutSize, scale)
        return Offset(
            x = offset.x.coerceIn(-max.x, max.x),
            y = offset.y.coerceIn(-max.y, max.y),
        )
    }

    /**
     * Ölçeği [scaleFrom] → [scaleTo] değiştirirken [pivot] noktasının ekran
     * konumunu sabit tutan yeni ötelemeyi hesaplar (merkez etrafı ölçekleme varsayımı).
     */
    fun translationForZoom(
        currentTranslation: Offset,
        scaleFrom: Float,
        scaleTo: Float,
        pivot: Offset,
        center: Offset,
    ): Offset {
        val from = clampScale(scaleFrom)
        val to = clampScale(scaleTo)
        return currentTranslation + (pivot - center) * (from - to)
    }
}
