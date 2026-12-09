package com.example.panelceviri.extension.store

import com.example.panelceviri.extension.ExtensionSettingsStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class ExtensionStoreRepository @Inject constructor(
    private val client: ExtensionStoreClient,
    private val settings: ExtensionSettingsStore,
) {

    private val _index = MutableStateFlow<StoreIndex?>(null)
    val index: StateFlow<StoreIndex?> = _index.asStateFlow()
    private var _indexUrl: String? = null

    /** Last complete result; conditional request is used only when a cached index exists. */
    val cachedIndex: StoreIndex? get() = _index.value

    suspend fun refresh(url: String = DEFAULT_STORE_URL): Result<StoreIndex> = try {
        val requestedUrl = url.trim()
        val cachedForUrl = _index.value?.takeIf { _indexUrl == requestedUrl }
        val validators = if (cachedForUrl != null) {
            settings.storeHttpValidator(requestedUrl)
        } else {
            // Cold start / no cached StoreIndex: don't ask server for 304.
            null
        }

        val result = client.fetchConditional(
            indexUrl = requestedUrl,
            etag = validators?.etag,
            lastModified = validators?.lastModified,
        )

        val index = if (result.notModified) {
            // Defensive: ConditionalStoreFetch(index=null,notModified=true) can
            // never produce a null StoreIndex; cold start also can't send 304.
            cachedForUrl ?: _index.value?.takeIf { _indexUrl == requestedUrl }
                ?: throw IllegalStateException("304 döndürdü ancak önbellekte indeks yok")
        } else {
            val fetched = result.index ?: throw IllegalStateException("Indeks yanıtı boş")
            _index.value = fetched
            _indexUrl = requestedUrl
            settings.setStoreHttpValidator(requestedUrl, result.etag, result.lastModified)
            fetched
        }
        Result.success(index)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (throwable: Throwable) {
        Result.failure(throwable)
    }
}
