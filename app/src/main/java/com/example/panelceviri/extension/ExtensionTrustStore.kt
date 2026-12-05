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
private val TRUSTED_APK_HASHES = stringSetPreferencesKey("trusted_apk_sha256")

val Context.extensionTrustDataStore: DataStore<Preferences> by preferencesDataStore(name = DATA_STORE_NAME)

/** Guvenilen uzanti APK ozetlerini DataStore'da tutar. */
@Singleton
class ExtensionTrustStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val trustedHashes: Flow<Set<String>> = context.extensionTrustDataStore.data.map { preferences ->
        preferences[TRUSTED_APK_HASHES] ?: emptySet()
    }

    suspend fun isTrusted(hash: String): Boolean = trustedHashes.first().contains(hash)

    suspend fun trust(hash: String) {
        context.extensionTrustDataStore.edit { preferences ->
            preferences[TRUSTED_APK_HASHES] = (preferences[TRUSTED_APK_HASHES] ?: emptySet()) + hash
        }
    }

    suspend fun untrust(hash: String) {
        context.extensionTrustDataStore.edit { preferences ->
            val updated = (preferences[TRUSTED_APK_HASHES] ?: emptySet()) - hash
            preferences[TRUSTED_APK_HASHES] = updated
        }
    }
}
