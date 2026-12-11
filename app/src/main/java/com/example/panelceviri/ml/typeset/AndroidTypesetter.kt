package com.example.panelceviri.ml.typeset

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface Typesetter {
    suspend fun layout(input: TypesetInput): TypesetResult
}

/**
 * Android ölçümüne dayalı yerleştirici. Font çözümü:
 * `assets/font/patrick_hand.ttf` mevcutsa yükler ve [TurkishGlyphValidator] ile
 * doğrular; eksik glif varsa veya dosya yoksa sistem kalın sans fallback'i kullanılır.
 * Metinde eksik glif tespit edilirse o yerleşim de fallback fontla ölçülür.
 * Ölçüm `Dispatchers.Default` üzerindedir.
 */
@Singleton
class AndroidTypesetter @Inject constructor(
    @ApplicationContext private val context: Context,
) : Typesetter {

    @Volatile
    private var resolvedTypeface: Typeface? = null

    @Volatile
    private var resolvedSupportsTurkish: Boolean = false

    override suspend fun layout(input: TypesetInput): TypesetResult = withContext(Dispatchers.Default) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val primary = resolveTypeface()
        paint.typeface = if (supportsText(primary, input.text)) primary else fallbackTypeface()
        val androidMeasurer = object : TextMeasurer {
            override fun widthPx(text: String, sizeSp: Float): Float {
                val p = Paint(paint).apply { textSize = sizeSp }
                return p.measureText(text)
            }

            override fun lineHeightPx(sizeSp: Float): Float {
                val p = Paint(paint).apply { textSize = sizeSp }
                val metrics = p.fontMetrics
                return (metrics.descent - metrics.ascent).coerceAtLeast(sizeSp)
            }
        }
        TypesetLayoutEngine.layout(input, androidMeasurer)
    }

    private fun supportsText(typeface: Typeface, text: String): Boolean {
        val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface }
        return TurkishGlyphValidator.supports(text) { ch -> probe.hasGlyph(ch.toString()) }
    }

    private fun fallbackTypeface(): Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    private fun resolveTypeface(): Typeface {
        resolvedTypeface?.let { return it }
        val resolved = tryResolvePatrickHand() ?: fallbackTypeface()
        resolvedTypeface = resolved
        resolvedSupportsTurkish = supportsText(resolved, TurkishGlyphValidator.TEST_CHARS)
        return resolved
    }

    private fun tryResolvePatrickHand(): Typeface? {
        val assetPath = PATRICK_HAND_ASSET
        val exists = runCatching {
            context.assets.open(assetPath).use { true }
        }.getOrDefault(false)
        if (!exists) return null
        val typeface = runCatching {
            Typeface.createFromAsset(context.assets, assetPath)
        }.getOrNull() ?: return null
        val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface }
        return if (TurkishGlyphValidator.supportsFullTurkish { ch -> probe.hasGlyph(ch.toString()) }) {
            typeface
        } else {
            null
        }
    }

    companion object {
        /** Kullanıcı bu dosyayı kopyaladığında otomatik devreye girer (SIL OFL 1.1). */
        const val PATRICK_HAND_ASSET = "font/patrick_hand.ttf"
    }
}

/** Android'e bağımlı olmayan deterministik sahte yerleştirici (testler). */
@Singleton
class FakeTypesetter @Inject constructor() : Typesetter {

    private val measurer = object : TextMeasurer {
        override fun widthPx(text: String, sizeSp: Float): Float = text.length * sizeSp * CHAR_WIDTH_FACTOR
        override fun lineHeightPx(sizeSp: Float): Float = sizeSp * 1.2f
    }

    override suspend fun layout(input: TypesetInput): TypesetResult =
        TypesetLayoutEngine.layout(input, measurer)

    companion object {
        const val CHAR_WIDTH_FACTOR = 0.6f
    }
}
