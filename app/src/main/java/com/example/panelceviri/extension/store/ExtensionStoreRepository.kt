package com.example.panelceviri.extension.store

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class ExtensionStoreRepository @Inject constructor(
    private val client: ExtensionStoreClient,
) {

    private val _index = MutableStateFlow<StoreIndex?>(null)
    val index: StateFlow<StoreIndex?> = _index.asStateFlow()

    suspend fun refresh(url: String = DEFAULT_STORE_URL): Result<StoreIndex> = runCatching {
        client.fetch(url).also { _index.value = it }
    }
}
