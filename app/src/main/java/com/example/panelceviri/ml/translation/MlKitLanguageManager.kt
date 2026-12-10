package com.example.panelceviri.ml.translation

import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager

/** ML Kit ceviri dil paketlerini indirir/siler ve durumunu sorgular. */
class MlKitLanguageManager {

    private val manager: RemoteModelManager by lazy { RemoteModelManager.getInstance() }

    fun isSupported(code: String): Boolean =
        TranslateLanguage.fromLanguageTag(code) != null

    suspend fun isDownloaded(code: String): Boolean {
        val language = TranslateLanguage.fromLanguageTag(code) ?: return false
        val model = TranslateRemoteModel.Builder(language).build()
        return runCatching { manager.isModelDownloaded(model).awaitTask() }.getOrDefault(false)
    }

    suspend fun download(code: String): Boolean {
        val language = TranslateLanguage.fromLanguageTag(code) ?: return false
        val model = TranslateRemoteModel.Builder(language).build()
        val conditions = DownloadConditions.Builder().build()
        return runCatching {
            manager.download(model, conditions).awaitTask()
            true
        }.getOrDefault(false)
    }

    suspend fun delete(code: String): Boolean {
        val language = TranslateLanguage.fromLanguageTag(code) ?: return false
        val model = TranslateRemoteModel.Builder(language).build()
        return runCatching {
            manager.deleteDownloadedModel(model).awaitTask()
            true
        }.getOrDefault(false)
    }

    /** Cihazda indirilmis tum ceviri dillerinin kisa kodlari. */
    suspend fun downloadedLanguages(): Set<String> {
        val models = runCatching {
            manager.getDownloadedModels(TranslateRemoteModel::class.java).awaitTask()
        }.getOrDefault(emptySet())
        return models.mapNotNull { model ->
            (model as? TranslateRemoteModel)?.language
        }.toSet()
    }
}
