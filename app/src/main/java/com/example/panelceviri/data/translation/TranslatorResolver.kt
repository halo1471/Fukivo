package com.example.panelceviri.data.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.Translator
import com.example.panelceviri.ml.translation.TranslatorFactory
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Çözülmüş çeviri motoru. [modelKey] önbellek anahtarına girer; aynı sayfa
 * farklı motor/model ile yeniden çevrildiğinde eski önbellek kullanılmaz.
 */
data class ResolvedTranslator(
    val translator: Translator,
    val profile: EngineProfile,
) {
    val modelKey: String =
        "${profile.type.name}:${profile.model}:${profile.id}"
}

/** Aktif çeviri motorunu çözer. Motor yoksa null döner (ağ çağrısı yapılmaz). */
interface TranslatorResolver {
    suspend fun resolve(instruction: String? = null): ResolvedTranslator?
}

@Singleton
class ProfileTranslatorResolver @Inject constructor(
    private val profileStore: TranslationProfileStore,
    private val settingsStore: TranslationSettingsStore,
    private val factory: TranslatorFactory,
) : TranslatorResolver {

    override suspend fun resolve(instruction: String?): ResolvedTranslator? {
        val settings = settingsStore.current()
        val profiles = profileStore.profiles.first()
        val active = profiles.firstOrNull { it.id == settings.activeProfileId && it.enabled }
            ?: profiles.firstOrNull { it.enabled }
            ?: return null
        val effective = if (instruction.isNullOrBlank()) {
            active
        } else {
            active.copy(
                systemPrompt = buildString {
                    append(active.systemPrompt)
                    if (isNotEmpty()) append('\n')
                    append(instruction.trim())
                },
            ).normalized()
        }
        return ResolvedTranslator(
            translator = factory.create(effective),
            profile = effective,
        )
    }
}
