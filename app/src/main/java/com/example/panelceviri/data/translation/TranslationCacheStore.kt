package com.example.panelceviri.data.translation

import com.example.panelceviri.data.local.TranslationCacheDao
import com.example.panelceviri.data.local.entity.TranslationCacheEntity
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Önbellekten dönen çeviri eşlemesi: baloncuk/stitch anahtarı -> çeviri. */
data class CachedTranslations(
    val translations: Map<String, String>,
    val updatedAt: Long,
)

/**
 * Sayfa çeviri önbelleği sözleşmesi. Testlerde bellek içi uygulama verilebilir.
 */
interface TranslationCacheStore {
    suspend fun get(cacheKey: String): CachedTranslations?
    suspend fun put(
        cacheKey: String,
        pageHash: String,
        targetLang: String,
        modelKey: String,
        translations: Map<String, String>,
    )

    /** Bölüm temizliğinde o bölümün sayfalarına ait tüm önbellek kayıtlarını siler. */
    suspend fun deleteByPageHashes(pageHashes: Collection<String>)
}

/** Room tabanlı çeviri önbelleği. Aynı anahtar ikinci kez motora gitmez. */
@Singleton
class RoomTranslationCacheStore @Inject constructor(
    private val dao: TranslationCacheDao,
) : TranslationCacheStore {

    private val clock: () -> Long = System::currentTimeMillis
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun get(cacheKey: String): CachedTranslations? {
        val entity = dao.get(cacheKey) ?: return null
        val decoded = runCatching {
            json.decodeFromString<Map<String, String>>(entity.translatedJson)
        }.getOrNull() ?: return null
        return CachedTranslations(decoded, entity.updatedAt)
    }

    override suspend fun put(
        cacheKey: String,
        pageHash: String,
        targetLang: String,
        modelKey: String,
        translations: Map<String, String>,
    ) {
        if (translations.isEmpty()) return
        val now = clock()
        val existing = dao.get(cacheKey)
        dao.upsert(
            TranslationCacheEntity(
                cacheKey = cacheKey,
                pageHash = pageHash,
                targetLang = targetLang,
                modelKey = modelKey,
                translatedJson = json.encodeToString(translations),
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            ),
        )
    }

    override suspend fun deleteByPageHashes(pageHashes: Collection<String>) {
        pageHashes.filter { it.isNotBlank() }.distinct().forEach { pageHash ->
            dao.deleteByPageHash(pageHash)
        }
    }

    companion object {
        /** Önbellek anahtar biçimi değiştiğinde artırılır. */
        const val CACHE_VERSION = "translate=v5"

        fun cacheKey(
            pageHash: String,
            targetLang: String,
            modelKey: String,
            fingerprint: String = "",
            version: String = CACHE_VERSION,
        ): String {
            val raw = listOf(version, pageHash, targetLang, modelKey, fingerprint).joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

/** Testlerde kullanılan bellek içi önbellek. */
class InMemoryTranslationCacheStore : TranslationCacheStore {
    private data class Entry(
        val pageHash: String,
        val translations: MutableMap<String, String> = mutableMapOf(),
    )

    private val entries = mutableMapOf<String, Entry>()

    override suspend fun get(cacheKey: String): CachedTranslations? {
        val entry = entries[cacheKey] ?: return null
        return CachedTranslations(entry.translations.toMap(), System.currentTimeMillis())
    }

    override suspend fun put(
        cacheKey: String,
        pageHash: String,
        targetLang: String,
        modelKey: String,
        translations: Map<String, String>,
    ) {
        entries.getOrPut(cacheKey) { Entry(pageHash) }.translations.putAll(translations)
    }

    override suspend fun deleteByPageHashes(pageHashes: Collection<String>) {
        val hashes = pageHashes.toSet()
        entries.entries.removeAll { it.value.pageHash in hashes }
    }
}
