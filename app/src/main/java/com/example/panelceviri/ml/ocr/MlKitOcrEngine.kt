package com.example.panelceviri.ml.ocr

import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.SourceLang
import com.google.mlkit.vision.text.TextRecognizer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * ML Kit OCR motoru. Recognizer'lar script başına yeniden kullanılır,
 * eşzamanlı iş `Semaphore(4)` ile sınırlanır, iş ana iş parçacığında yürümez.
 *
 * AUTO modunda: önce Latin denenir; Latin baskın (veya düşük güvenli Latin
 * içeren) sonuçta CJK'ya kayılmaz. Latin sonuç zayıfsa KO/JA/ZH sırayla
 * denenir ve sonraki kutularda bulunan script ipucu olarak kullanılır.
 */
@Singleton
class MlKitOcrEngine @Inject constructor() : OcrEngine {

    private val recognizers = ConcurrentHashMap<SourceLang, TextRecognizer>()
    private val semaphore = Semaphore(PERMITS)

    @Volatile
    private var autoScriptHint: SourceLang = SourceLang.LATIN

    override suspend fun recognize(bitmap: Bitmap, sourceLang: SourceLang): OcrResult =
        withContext(Dispatchers.Default) {
            semaphore.withPermit {
                if (sourceLang != SourceLang.AUTO) {
                    runScript(bitmap, sourceLang)
                } else {
                    recognizeAuto(bitmap)
                }
            }
        }

    private suspend fun recognizeAuto(bitmap: Bitmap): OcrResult {
        // Önce ipucu script; Latin ipucunda Latin baskınlık kuralı uygulanır.
        val hint = autoScriptHint
        if (hint != SourceLang.LATIN) {
            val hintResult = runScript(bitmap, hint)
            if (hintResult.text.isNotBlank() && !hintResult.isLowConfidence) return hintResult
        }
        val latin = runScript(bitmap, SourceLang.LATIN)
        if (ScriptDetector.shouldKeepLatin(latin.text, latin.confidence)) {
            if (!latin.isLowConfidence && latin.text.isNotBlank()) autoScriptHint = SourceLang.LATIN
            return latin
        }
        var best = latin
        var bestScript = SourceLang.LATIN
        for (script in listOf(SourceLang.KOREAN, SourceLang.JAPANESE, SourceLang.CHINESE)) {
            val candidate = runScript(bitmap, script)
            if (OcrSecondPassSelector.score(candidate) > OcrSecondPassSelector.score(best)) {
                best = candidate
                bestScript = script
            }
            if (candidate.text.isNotBlank() && !candidate.isLowConfidence) break
        }
        if (bestScript != SourceLang.LATIN && best.text.isNotBlank() && !best.isLowConfidence) {
            autoScriptHint = bestScript
        }
        return best
    }

    private suspend fun runScript(bitmap: Bitmap, lang: SourceLang): OcrResult {
        val recognizer = recognizers.computeIfAbsent(lang) { MlKitRecognizers.create(it) }
        val visionText = MlKitRecognizers.process(recognizer, bitmap)
            ?: return OcrResult(text = "", confidence = null, script = lang.name)
        return MlKitRecognizers.toOcrResult(visionText).copy(script = lang.name, engine = "ML_KIT")
    }

    fun resetAutoHint() {
        autoScriptHint = SourceLang.LATIN
    }

    companion object {
        const val PERMITS = 4
    }
}
