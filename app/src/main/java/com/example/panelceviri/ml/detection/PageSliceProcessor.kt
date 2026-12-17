package com.example.panelceviri.ml.detection

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import com.example.panelceviri.domain.analysis.BubbleBox
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Yüklenmiş tek sayfa dilimi. Bitmap sahibi çağırandır; iş bitince recycle edilir. */
class LoadedPageSlice(
    val plan: PageSlicePlan,
    val bitmap: Bitmap,
    val sampleSize: Int,
)

/**
 * Görselleri her zaman dosya yolundan okur (`BitmapRegionDecoder` + inSampleSize).
 * Orijinal sayfa dosyasına asla yazılmaz. Tüm decode işi `Dispatchers.Default` üzerindedir.
 */
@Singleton
class PageSliceProcessor @Inject constructor() {

    suspend fun loadSlices(pagePath: String, pageWidth: Int, pageHeight: Int): List<LoadedPageSlice> =
        withContext(Dispatchers.Default) {
            val plans = PageSlicePlanner.plan(pageWidth, pageHeight)
            val sampleSize = sampleSizeForWidth(pageWidth)
            val decoder = BitmapRegionDecoder.newInstance(pagePath, false)
                ?: return@withContext emptyList()
            try {
                plans.mapNotNull { plan ->
                    val rect = Rect(
                        0,
                        plan.originY,
                        pageWidth,
                        minOf(pageHeight, plan.originY + plan.height),
                    )
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val bitmap = runCatching { decoder.decodeRegion(rect, options) }.getOrNull()
                    if (bitmap == null) null else LoadedPageSlice(plan, bitmap, sampleSize)
                }
            } finally {
                decoder.recycle()
            }
        }

    /** Sayfa bölgesini kırpar. Kutu sayfa koordinatlarındadır. */
    suspend fun crop(pagePath: String, box: BubbleBox, targetMaxWidth: Int = 1200): Bitmap? =
        withContext(Dispatchers.Default) {
            val decoder = BitmapRegionDecoder.newInstance(pagePath, false) ?: return@withContext null
            try {
                var sample = 1
                while (box.width / sample > targetMaxWidth && sample < 16) sample *= 2
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    // Mutable zorunlu: Canvas/setPixels ve createBitmap kopya garantisi buna bağlı.
                    inMutable = true
                }
                val decoded = runCatching {
                    decoder.decodeRegion(Rect(box.left, box.top, box.right, box.bottom), options)
                }.getOrNull()
                // Bazı Android sürümleri inMutable'a rağmen immutable döndürür: güvenli kopya.
                if (decoded != null && !decoded.isMutable) {
                    val copy = decoded.copy(Bitmap.Config.ARGB_8888, true)
                    decoded.recycle()
                    copy
                } else {
                    decoded
                }
            } finally {
                decoder.recycle()
            }
        }

    fun recycleAll(slices: List<LoadedPageSlice>) {
        for (slice in slices) {
            runCatching { slice.bitmap.recycle() }
        }
    }

    companion object {
        const val TARGET_MAX_SLICE_WIDTH = 1600

        fun sampleSizeForWidth(width: Int, targetMaxWidth: Int = TARGET_MAX_SLICE_WIDTH): Int {
            var sample = 1
            while (width / sample > targetMaxWidth) sample *= 2
            return sample
        }
    }
}
