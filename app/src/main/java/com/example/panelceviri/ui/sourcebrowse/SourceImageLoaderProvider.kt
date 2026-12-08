package com.example.panelceviri.ui.sourcebrowse

import android.content.Context
import coil.ImageLoader
import com.example.panelceviri.extension.HostEnvironment
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Kaynak basina tek Coil [ImageLoader] uretir.
 *
 * Kapak istekleri kaynagin kendi OkHttp istemcisini kullanir; boylece
 * cerez, User-Agent ve Cloudflare dogrulamasi kaynak istekleriyle ayni olur.
 * Coil surumu yukseltilmez (2.7).
 */
@Singleton
class SourceImageLoaderProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val cache = KeyedCache<Long, ImageLoader>()

    fun imageLoader(source: Source): ImageLoader = cache.getOrCreate(source.id) {
        val client = (source as? HttpSource)?.client ?: HostEnvironment.networkHelper.client
        ImageLoader.Builder(context)
            .okHttpClient(client)
            .crossfade(true)
            .build()
    }

    /** Cache referanslarini kaldirir; paylasilan OkHttpClient kapatilmaz veya degistirilmez. */
    fun remove(sourceIds: Set<Long>) = cache.remove(sourceIds)
}
