package com.example.panelceviri.extension

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private const val DATA_STORE_NAME = "extension_trust"

/**
 * Guven anahtari **imza sertifikasi** SHA-256 ozetidir (Mihon semantigi).
 * APK dosya ozeti guven icin kullanilmaz; yalnizca indirme butunlugu icindir.
 */
private val TRUSTED_SIGNATURES = stringSetPreferencesKey("trusted_signature_sha256")

/** Magaza `signingKey` degerleri; eslesen imzalar otomatik guvenilir sayilir. */
private val STORE_SIGNING_KEYS = stringSetPreferencesKey("store_signing_keys")

val Context.extensionTrustDataStore: DataStore<Preferences> by preferencesDataStore(name = DATA_STORE_NAME)

/** Guvenilen uzanti imzalarini DataStore'da tutar. */
@Singleton
class ExtensionTrustStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val trustedSignatures: Flow<Set<String>> = context.extensionTrustDataStore.data.map { preferences ->
        preferences[TRUSTED_SIGNATURES] ?: emptySet()
    }

    val storeSigningKeys: Flow<Set<String>> = context.extensionTrustDataStore.data.map { preferences ->
        preferences[STORE_SIGNING_KEYS] ?: emptySet()
    }

    suspend fun isTrusted(signature: String): Boolean = isTrusted(listOf(signature))

    /** Imzalardan en az biri guvenilir listede veya magaza anahtariyla eslesiyorsa true. */
    suspend fun isTrusted(signatures: Collection<String>): Boolean {
        if (signatures.isEmpty()) return false
        val trusted = trustedSignatures.first()
        val stores = storeSigningKeys.first()
        return signatures.any { it in trusted || it in stores }
    }

    suspend fun trust(signature: String) {
        val normalized = SignatureHasher.normalizeKey(signature)
        if (normalized.isEmpty()) return

        context.extensionTrustDataStore.edit { preferences ->
            preferences[TRUSTED_SIGNATURES] = (preferences[TRUSTED_SIGNATURES] ?: emptySet()) + normalized
        }
    }

    suspend fun untrust(signature: String) {
        val normalized = SignatureHasher.normalizeKey(signature)
        context.extensionTrustDataStore.edit { preferences ->
            preferences[TRUSTED_SIGNATURES] = (preferences[TRUSTED_SIGNATURES] ?: emptySet()) - normalized
        }
    }

    /** Magaza dizininden gelen `signingKey` degerini kaydeder. */
    suspend fun rememberStoreSigningKey(signingKey: String?) {
        val normalized = SignatureHasher.normalizeKey(signingKey)
        if (normalized.isEmpty()) return

        context.extensionTrustDataStore.edit { preferences ->
            preferences[STORE_SIGNING_KEYS] = (preferences[STORE_SIGNING_KEYS] ?: emptySet()) + normalized
        }
    }
}
