package com.fukivo.app.ml.typeset

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import com.fukivo.app.domain.translation.TranslationFont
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
        val primarySupports = TurkishGlyphValidator.supports(text) { ch -> probe.hasGlyph(ch.toString()) }
        return !GlyphScriptSupport.shouldUseFallback(text, primarySupports)
    }

    private fun fallbackTypeface(): Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    /**
     * Seçili yazı stiline göre font çözer; özel font dosyası (varsa) önce denenir.
     * Patrick Hand asset'i yoksa/eksik glifliyse kalın sans.
     */
    private fun resolveTypeface(
        font: TranslationFont,
        customFontPath: String? = null,
    ): Typeface {
        val activeCustomPath = customFontPath.takeIf { font == TranslationFont.CUSTOM }
        val cacheKey = font.name + "|" + (activeCustomPath ?: "-")
        synchronized(resolvedByFont) {
            resolvedByFont[cacheKey]?.let { return it }
            val resolved = if (font == TranslationFont.CUSTOM) {
                resolveCustomFont(activeCustomPath) ?: fallbackTypeface()
            } else {
                val assetPath = assetPathFor(font)
                if (assetPath != null) {
                    tryResolveAsset(assetPath) ?: fallbackTypeface()
                } else {
                    when (font) {
                        TranslationFont.SANS_SERIF ->
                            Typeface.create("sans-serif", Typeface.BOLD)
                        TranslationFont.SERIF ->
                            Typeface.create("serif", Typeface.BOLD)
                        TranslationFont.MONOSPACE ->
                            Typeface.create("monospace", Typeface.BOLD)
                        else -> fallbackTypeface()
                    }
                }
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

    private fun tryResolveAsset(assetPath: String): Typeface? {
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
        const val COMIC_RELIEF_ASSET = "font/comic_relief_bold.ttf"
        const val BALSAMIQ_SANS_ASSET = "font/balsamiq_sans_bold.ttf"
        const val ITIM_ASSET = "font/itim_regular.ttf"

        /** Pakete gömülü SIL OFL font asset yolu; sistem fontlarında null. */
        fun assetPathFor(font: TranslationFont): String? = when (font) {
            TranslationFont.PATRICK_HAND -> PATRICK_HAND_ASSET
            TranslationFont.COMIC_RELIEF -> COMIC_RELIEF_ASSET
            TranslationFont.BALSAMIQ_SANS -> BALSAMIQ_SANS_ASSET
            TranslationFont.ITIM -> ITIM_ASSET
            TranslationFont.DEFAULT,
            TranslationFont.SANS_SERIF,
            TranslationFont.SERIF,
            TranslationFont.MONOSPACE,
            TranslationFont.CUSTOM,
            -> null
        }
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
