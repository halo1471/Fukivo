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

    private val resolvedByFont = mutableMapOf<String, Typeface>()

    override suspend fun layout(input: TypesetInput): TypesetResult = withContext(Dispatchers.Default) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val primary = resolveTypeface(input.font, input.customFontPath)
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

    /**
     * Seçili yazı stiline göre font çözer; özel font dosyası (varsa) önce denenir.
     * Patrick Hand asset'i yoksa/eksik glifliyse kalın sans.
     */
    private fun resolveTypeface(
        font: com.example.panelceviri.domain.translation.TranslationFont,
        customFontPath: String? = null,
    ): Typeface {
        val cacheKey = font.name + "|" + (customFontPath ?: "-")
        synchronized(resolvedByFont) {
            resolvedByFont[cacheKey]?.let { return it }
            val resolved = resolveCustomFont(customFontPath) ?: when (font) {
                com.example.panelceviri.domain.translation.TranslationFont.PATRICK_HAND ->
                    tryResolvePatrickHand() ?: fallbackTypeface()
                com.example.panelceviri.domain.translation.TranslationFont.DEFAULT ->
                    fallbackTypeface()
                com.example.panelceviri.domain.translation.TranslationFont.SANS_SERIF ->
                    Typeface.create("sans-serif", Typeface.BOLD)
                com.example.panelceviri.domain.translation.TranslationFont.SERIF ->
                    Typeface.create("serif", Typeface.BOLD)
                com.example.panelceviri.domain.translation.TranslationFont.MONOSPACE ->
                    Typeface.create("monospace", Typeface.BOLD)
            }
            resolvedByFont[cacheKey] = resolved
            return resolved
        }
    }

    /** Kullanıcının SAF ile yüklediği font dosyası; Türkçe glifler yoksa null. */
    private fun resolveCustomFont(customFontPath: String?): Typeface? {
        val path = customFontPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val file = java.io.File(path)
        if (!file.canRead()) return null
        val typeface = runCatching { Typeface.createFromFile(file) }.getOrNull() ?: return null
        val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface }
        return if (TurkishGlyphValidator.supportsFullTurkish { ch -> probe.hasGlyph(ch.toString()) }) {
            typeface
        } else {
            null
        }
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
