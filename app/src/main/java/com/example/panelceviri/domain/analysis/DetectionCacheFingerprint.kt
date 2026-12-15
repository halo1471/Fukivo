package com.example.panelceviri.domain.analysis

/**
 * Önbellek parmak izi: algılama modu + kullanılan model sürümü.
 *
 * Aynı sayfa farklı mod/model ile tarandığında eski render yaması ve eski
 * çeviri önbelleği geri dönmemelidir. Model sürümü SHA-256'nın ilk 12
 * karakteridir; model yoksa [NONE].
 */
object DetectionCacheFingerprint {

    const val NONE = "none"

    fun of(mode: DetectionPipelineMode, modelFingerprint: String): String {
        val model = modelFingerprint.trim().ifBlank { NONE }
        return "mode=${mode.name}|model=$model"
    }
}
