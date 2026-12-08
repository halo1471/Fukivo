package com.example.panelceviri.extension

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExtensionTrustStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store = ExtensionTrustStore(context)

    @Before
    fun clearDataStore() {
        runBlocking {
            context.extensionTrustDataStore.edit { preferences ->
                preferences.clear()
                Unit
            }
        }
    }

    @Test
    fun `revoke kullanici mağaza ve manual imza kayitlarini kapatir`() = runBlocking {
        val signature = "AB CD"
        val key = SignatureHasher.normalizeKey(signature)

        store.trust(signature)
        store.rememberStoreSigningKey(signature)
        assertTrue(store.isTrusted(listOf(key)))

        store.revoke(signature)
        assertFalse(store.isTrusted(listOf(key)))
    }

    @Test
    fun `rememberStoreSigningKey revoke kaydini geri acmaz yalnizca trust acar`() = runBlocking {
        val key = SignatureHasher.normalizeKey("store-key")

        store.rememberStoreSigningKey(key)
        assertTrue(store.isTrusted(listOf(key)))

        store.revoke(key)
        assertFalse(store.isTrusted(listOf(key)))

        store.rememberStoreSigningKey(key)
        assertFalse(store.isTrusted(listOf(key)))

        store.trust(key)
        assertTrue(store.isTrusted(listOf(key)))
    }

    @Test
    fun `untrust revoke semantigi kullanir`() = runBlocking {
        val key = SignatureHasher.normalizeKey("key")

        store.rememberStoreSigningKey(key)
        assertTrue(store.isTrusted(listOf(key)))

        store.untrust(key)
        assertFalse(store.isTrusted(listOf(key)))
    }
}
