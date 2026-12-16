package com.example.panelceviri.ui.translation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.domain.translation.ApiKeyUpdate
import com.example.panelceviri.domain.translation.DEFAULT_TRANSLATION_SYSTEM_PROMPT
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.EngineProfileDraft
import com.example.panelceviri.domain.translation.EngineProfileSummary
import com.example.panelceviri.domain.translation.LocalApiMode
import com.example.panelceviri.domain.translation.TranslationBubble
import com.example.panelceviri.domain.translation.TranslationElapsed
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.domain.translation.TranslationTestValidator
import com.example.panelceviri.data.translation.TranslationProfileStore
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.ml.translation.MlKitLanguageManager
import com.example.panelceviri.ml.translation.TranslationWebViewController
import com.example.panelceviri.ml.translation.TranslatorFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Profil editorunun gecici durumu. */
data class EngineEditorState(
    val id: String? = null,
    val draft: EngineProfileDraft,
    val hasStoredKey: Boolean = false,
    val keyInput: String = "",
    val clearKey: Boolean = false,
    val errors: List<String> = emptyList(),
    val testResult: String? = null,
    val isTesting: Boolean = false,
    val testTranslation: String? = null,
    val testDiagnostics: String? = null,
)

data class TranslationEnginesUiState(
    val isLoading: Boolean = true,
    val profiles: List<EngineProfileSummary> = emptyList(),
    val settings: TranslationSettings = TranslationSettings.DEFAULTS,
    val editor: EngineEditorState? = null,
    val message: String? = null,
    val mlKitDownloaded: Set<String> = emptySet(),
    val mlKitBusy: String? = null,
) {
    val activeProfile: EngineProfileSummary?
        get() = profiles.firstOrNull { it.id == settings.activeProfileId }
            ?: profiles.firstOrNull { it.enabled }
}

@HiltViewModel
class TranslationEnginesViewModel @Inject constructor(
    private val profileStore: TranslationProfileStore,
    private val settingsStore: TranslationSettingsStore,
    private val translatorFactory: TranslatorFactory,
    private val mlKitLanguageManager: MlKitLanguageManager,
    private val webViewController: TranslationWebViewController,
) : ViewModel() {

    private val _state = MutableStateFlow(TranslationEnginesUiState())
    val state: StateFlow<TranslationEnginesUiState> = _state.asStateFlow()

    private companion object {
        const val STORED_KEY_PLACEHOLDER = "__stored_key__"
        const val TEST_SENTENCE = "Hello, how are you?"
    }

    init {
        viewModelScope.launch {
            profileStore.summaries.collect { profiles ->
                _state.update { it.copy(profiles = profiles, isLoading = false) }
            }
        }
        viewModelScope.launch {
            settingsStore.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        refreshMlKit()
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun startCreate() = _state.update {
        it.copy(
            editor = EngineEditorState(
                draft = EngineProfileDraft(
                    name = "",
                    type = TranslationEngineType.OPENAI,
                    baseUrl = TranslationEngineType.OPENAI.defaultBaseUrl(),
                    model = TranslationEngineType.OPENAI.defaultModel(),
                    supportsVision = false,
                ),
            ),
        )
    }

    fun startEdit(id: String) {
        viewModelScope.launch {
            val profile = profileStore.getProfile(id) ?: return@launch
            _state.update {
                it.copy(
                    editor = EngineEditorState(
                        id = profile.id,
                        hasStoredKey = !profile.apiKey.isNullOrBlank(),
                        draft = EngineProfileDraft(
                            id = profile.id,
                            name = profile.name,
                            type = profile.type,
                            baseUrl = profile.baseUrl,
                            model = profile.model,
                            supportsVision = profile.supportsVision,
                            enabled = profile.enabled,
                            localApi = profile.localApi,
                            deepLxUrl = profile.deepLxUrl,
                            temperature = profile.temperature,
                            topP = profile.topP,
                            maxTokens = profile.maxTokens,
                            systemPrompt = profile.systemPrompt,
                            maxConcurrentRequests = profile.maxConcurrentRequests,
                            apiKeyUpdate = ApiKeyUpdate.Keep,
                        ),
                    ),
                )
            }
        }
    }

    fun closeEditor() = _state.update { it.copy(editor = null) }

    fun updateDraft(transform: (EngineProfileDraft) -> EngineProfileDraft) {
        _state.update { current ->
            val editor = current.editor ?: return@update current
            current.copy(editor = editor.copy(draft = transform(editor.draft), errors = emptyList()))
        }
    }

    fun selectType(type: TranslationEngineType) = updateDraft { draft ->
        draft.copy(
            type = type,
            baseUrl = if (type.usesBaseUrl()) type.defaultBaseUrl() else "",
            model = if (type.isLlm) type.defaultModel() else "",
            supportsVision = type.supportsVisionOption && draft.supportsVision,
            deepLxUrl = if (type == TranslationEngineType.DEEPL_FREE) draft.deepLxUrl else "",
        )
    }

    fun setKeyInput(value: String) = _state.update { current ->
        val editor = current.editor ?: return@update current
        current.copy(
            editor = editor.copy(
                keyInput = value,
                clearKey = false,
                hasStoredKey = if (value.isNotBlank()) false else editor.hasStoredKey,
            ),
        )
    }

    fun toggleClearKey() = _state.update { current ->
        val editor = current.editor ?: return@update current
        current.copy(
            editor = editor.copy(
                clearKey = !editor.clearKey,
                keyInput = if (editor.clearKey) editor.keyInput else "",
            ),
        )
    }

    fun save() {
        val editor = _state.value.editor ?: return
        val draft = editor.draft.copy(apiKeyUpdate = draftKeyUpdate(editor))
        val candidate = draft.toProfile(existingKey = if (editor.hasStoredKey) STORED_KEY_PLACEHOLDER else null)
        val errors = candidate.validationErrors()
        if (errors.isNotEmpty()) {
            _state.update {
                it.copy(editor = editor.copy(errors = errors))
            }
            return
        }
        viewModelScope.launch {
            runCatching { profileStore.upsert(draft) }
                .onSuccess { saved ->
                    val settings = settingsStore.current()
                    if (settings.activeProfileId.isNullOrBlank()) {
                        settingsStore.setActiveProfile(saved.id)
                    }
                    _state.update {
                        it.copy(
                            editor = null,
                            message = "Profil kaydedildi: ${saved.name}",
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(editor = (it.editor ?: editor).copy(
                            errors = listOf(error.message ?: "Profil kaydedilemedi."),
                        ))
                    }
                }
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            profileStore.delete(id)
            val settings = settingsStore.current()
            if (settings.activeProfileId == id) {
                val next = profileStore.summaries.first().firstOrNull()?.id
                settingsStore.setActiveProfile(next)
            }
            _state.update { it.copy(message = "Profil silindi.") }
        }
    }

    fun activate(id: String) {
        viewModelScope.launch {
            settingsStore.setActiveProfile(id)
            _state.update { it.copy(message = "Aktif çeviri motoru güncellendi.") }
        }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { profileStore.setEnabled(id, enabled) }
    }

    fun updateSettings(transform: (TranslationSettings) -> TranslationSettings) {
        viewModelScope.launch { settingsStore.update(transform) }
    }

    fun testConnection() {
        runTest("Bağlantı başarılı. Motor çeviri yanıtı döndürdü.")
    }

    fun runTestTranslation() {
        runTest("Deneme çevirisi başarılı.")
    }

    private fun runTest(successMessage: String) {
        val editor = _state.value.editor ?: return
        if (editor.isTesting) return
        val draft = editor.draft.copy(apiKeyUpdate = draftKeyUpdate(editor))
        val candidate = draft.toProfile(existingKey = if (editor.hasStoredKey) STORED_KEY_PLACEHOLDER else null)
        val errors = candidate.validationErrors()
        if (errors.isNotEmpty()) {
            _state.update { it.copy(editor = editor.copy(errors = errors)) }
            return
        }
        webViewController.clearDiagnostics()
        _state.update {
            it.copy(editor = (it.editor ?: editor).copy(
                isTesting = true,
                testResult = null,
                testTranslation = null,
                testDiagnostics = null,
            ))
        }
        viewModelScope.launch {
            val startedAt = System.nanoTime()
            val result = runCatching {
                val profile = resolveEditorProfile(candidate, editor)
                val translator = translatorFactory.create(profile)
                translator.translate(
                    TranslationRequest(
                        bubbles = listOf(TranslationBubble(id = 1, text = TEST_SENTENCE)),
                        sourceLanguage = "en",
                        targetLanguage = _state.value.settings.targetLanguage,
                    ),
                )
            }
            // Deneme çevirisi sıcak WebView'da kalırsa sonraki gerçek sayfa onun
            // çıktısını bayat değer olarak okuyabilir; test sonrası oturum sıfırlanır.
            webViewController.resetSession()
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            val diagnostics = webViewController.diagnosticsSnapshot()
            _state.update { current ->
                val currentEditor = current.editor ?: return@update current
                result.fold(
                    onSuccess = { translation ->
                        val text = translation.bubbles.firstOrNull()?.text.orEmpty()
                        when (val validation =
                            TranslationTestValidator.validate(TEST_SENTENCE, text)) {
                            TranslationTestValidator.Result.Blank ->
                                current.copy(editor = currentEditor.copy(
                                    isTesting = false,
                                    testResult = TranslationElapsed.append(
                                        "Hata: motor boş yanıt döndürdü.",
                                        elapsedMs,
                                    ),
                                    testDiagnostics = diagnostics,
                                ))

                            TranslationTestValidator.Result.SourceEcho ->
                                current.copy(editor = currentEditor.copy(
                                    isTesting = false,
                                    testResult = TranslationElapsed.append(
                                        "Hata: motor test cümlesini çevirmeden aynen döndürdü.",
                                        elapsedMs,
                                    ),
                                    testDiagnostics = diagnostics,
                                ))

                            is TranslationTestValidator.Result.Accepted ->
                                current.copy(editor = currentEditor.copy(
                                    isTesting = false,
                                    testResult = TranslationElapsed.append(successMessage, elapsedMs),
                                    testTranslation = validation.text,
                                    testDiagnostics = null,
                                ))
                        }
                    },
                    onFailure = { error ->
                        current.copy(editor = currentEditor.copy(
                            isTesting = false,
                            testResult = TranslationElapsed.append(
                                "Hata: ${error.message ?: error.javaClass.simpleName}",
                                elapsedMs,
                            ),
                            testDiagnostics = diagnostics,
                        ))
                    },
                )
            }
        }
    }

    /** Hata sonrası son WebView sayfasını görünür açar; kullanıcı kontrol edip kapatır. */
    fun openWebViewForCheck() {
        val editor = _state.value.editor
        val detail = editor?.testDiagnostics?.takeIf { it.isNotBlank() }
        webViewController.showForInspection(
            message = detail ?: "Son yüklenen çeviri sayfasını inceleyip kapatın.",
        )
    }

    private suspend fun resolveEditorProfile(
        draftProfile: EngineProfile,
        editor: EngineEditorState,
    ): EngineProfile {
        val stored = editor.id?.let { profileStore.getProfile(it) }
        return when {
            editor.keyInput.isNotBlank() -> draftProfile.copy(apiKey = editor.keyInput.trim())
            editor.hasStoredKey -> draftProfile.copy(apiKey = stored?.apiKey)
            else -> draftProfile.copy(apiKey = null)
        }
    }

    private fun draftKeyUpdate(editor: EngineEditorState): ApiKeyUpdate = when {
        editor.clearKey -> ApiKeyUpdate.Clear
        editor.keyInput.isNotBlank() -> ApiKeyUpdate.Replace(editor.keyInput)
        else -> ApiKeyUpdate.Keep
    }

    fun refreshMlKit() {
        viewModelScope.launch {
            val downloaded = runCatching { mlKitLanguageManager.downloadedLanguages() }
                .getOrDefault(emptySet())
            _state.update { it.copy(mlKitDownloaded = downloaded) }
        }
    }

    fun downloadMlKitLanguage(code: String) {
        viewModelScope.launch {
            _state.update { it.copy(mlKitBusy = code) }
            val ok = mlKitLanguageManager.download(code)
            val downloaded = runCatching { mlKitLanguageManager.downloadedLanguages() }
                .getOrDefault(_state.value.mlKitDownloaded)
            _state.update {
                it.copy(
                    mlKitBusy = null,
                    mlKitDownloaded = downloaded,
                    message = if (ok) "Dil paketi indirildi: $code" else "Dil paketi indirilemedi: $code",
                )
            }
        }
    }

    fun deleteMlKitLanguage(code: String) {
        viewModelScope.launch {
            _state.update { it.copy(mlKitBusy = code) }
            val ok = mlKitLanguageManager.delete(code)
            val downloaded = runCatching { mlKitLanguageManager.downloadedLanguages() }
                .getOrDefault(_state.value.mlKitDownloaded)
            _state.update {
                it.copy(
                    mlKitBusy = null,
                    mlKitDownloaded = downloaded,
                    message = if (ok) "Dil paketi silindi: $code" else "Dil paketi silinemedi: $code",
                )
            }
        }
    }

    private fun EngineProfileDraft.toProfile(existingKey: String?): EngineProfile = EngineProfile(
        id = id ?: "draft",
        name = name,
        type = type,
        baseUrl = baseUrl,
        model = model,
        apiKey = when (val update = apiKeyUpdate) {
            is ApiKeyUpdate.Replace -> update.value
            is ApiKeyUpdate.Keep -> existingKey
            ApiKeyUpdate.Clear -> null
        },
        supportsVision = supportsVision,
        enabled = enabled,
        localApi = localApi,
        deepLxUrl = deepLxUrl,
        temperature = temperature,
        topP = topP,
        maxTokens = maxTokens,
        systemPrompt = systemPrompt,
        maxConcurrentRequests = maxConcurrentRequests,
    ).normalized()
}

/** Yeni profil taslagi icin varsayilan sistem istemi. */
internal val defaultSystemPrompt: String = DEFAULT_TRANSLATION_SYSTEM_PROMPT

/** Editorde yerel API modu secimini kolaylastirir. */
internal val localApiModes: List<LocalApiMode> = LocalApiMode.entries
