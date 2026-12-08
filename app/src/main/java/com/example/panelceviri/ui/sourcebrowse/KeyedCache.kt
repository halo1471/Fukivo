package com.example.panelceviri.ui.sourcebrowse

/**
 * Anahtar basina tek deger tutan kucuk, thread-safe onbellek.
 *
 * Kaynak basina tek `ImageLoader` olusturmak icin kullanilir; kart basina
 * yeni nesne uretilmesini engeller.
 */
class KeyedCache<K, V> {

    private val lock = Any()
    private val values = HashMap<K, V>()

    fun getOrCreate(key: K, create: () -> V): V = synchronized(lock) {
        values[key] ?: create().also { values[key] = it }
    }

    fun remove(keys: Collection<K>) = synchronized(lock) {
        keys.forEach { key -> values.remove(key) }
    }

    fun size(): Int = synchronized(lock) { values.size }

    fun clear() = synchronized(lock) { values.clear() }
}
