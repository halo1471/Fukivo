package com.fukivo.app.extension.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.fukivo.app.extension.ExtensionSettingsStore
import com.fukivo.app.extension.extensionSettingsDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExtensionRepositorySettingsTest {

    @Before
    fun setUp() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.extensionSettingsDataStore.edit { preferences ->
                preferences.clear()
                Unit
            }
        }
    }

    @Test
    fun `default repository list is empty and no third party url is embedded`() = runBlocking {
        assertTrue(DEFAULT_STORE_URLS.isEmpty())
        val store = ExtensionSettingsStore(ApplicationProvider.getApplicationContext())
        assertTrue(store.extensionStoreRepositories.first().isEmpty())
    }

    @Test
    fun `valid https index urls are accepted`() {
        listOf(
            "https://example.com/index.pb",
            "https://example.com/extensions/index.pb",
            "https://example.com/extensions/index.min.json",
        ).forEach { url -> assertNull("Expected valid URL: $url", validateStoreRepositoryUrl(url)) }
    }

    @Test
    fun `invalid http and non index urls show clear Turkish errors`() {
        val httpError = validateStoreRepositoryUrl("http://example.com/extensions/index.pb")
        assertNotNull(httpError)
        assertTrue(httpError.orEmpty().contains("HTTPS"))

        val pathError = validateStoreRepositoryUrl("https://example.com/extensions/other.json")
        assertNotNull(pathError)
        assertTrue(pathError.orEmpty().contains("index.pb"))
        assertTrue(pathError.orEmpty().contains("index.min.json"))

        assertNotNull(validateStoreRepositoryUrl(""))
        assertNotNull(validateStoreRepositoryUrl("https:///index.pb"))
        assertNotNull(validateStoreRepositoryUrl("not-a-url"))
    }

    @Test
    fun `repositories persist add duplicate and remove in DataStore`() = runBlocking {
        val store = ExtensionSettingsStore(ApplicationProvider.getApplicationContext())
        val url = "https://example.com/extensions/index.pb"

        assertTrue(store.addExtensionStoreRepository("  $url  "))
        assertFalse(store.addExtensionStoreRepository(url))
        assertFalse(store.addExtensionStoreRepository("http://example.com/index.pb"))
        assertEquals(listOf(url), store.extensionStoreRepositories.first())

        store.removeExtensionStoreRepository(url)
        assertTrue(store.extensionStoreRepositories.first().isEmpty())
    }
}
