package com.example.panelceviri.extension.cloudflare

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import eu.kanade.tachiyomi.network.CloudflareVerification
import eu.kanade.tachiyomi.network.CloudflareVerificationRequest
import eu.kanade.tachiyomi.network.CloudflareVerifier
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Cloudflare dogrulamasini gorunur bir Activity uzerinden yapar.
 *
 * OkHttp interceptor'i arka planda beklerken Activity ana is parcaciginda acilir.
 * Her dogrulama istegi kendi kimligiyle kaydedilir; boylece farkli host'larin
 * dogrulamalari birbirinin sonucunu beklemez.
 */
class CloudflareLauncher(
    private val appContext: Context,
) : CloudflareVerifier {

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun verify(request: CloudflareVerificationRequest): CloudflareVerification {
        val id = UUID.randomUUID().toString()
        val pending = Pending()

        synchronized(LOCK) { waiting[id] = pending }

        mainHandler.post {
            try {
                appContext.startActivity(
                    Intent(appContext, CloudflareActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra(CloudflareActivity.EXTRA_REQUEST_ID, id)
                        putExtra(CloudflareActivity.EXTRA_URL, request.url)
                        putExtra(CloudflareActivity.EXTRA_METHOD, request.method)
                        putExtra(CloudflareActivity.EXTRA_USER_AGENT, request.userAgent)
                        putExtra(
                            CloudflareActivity.EXTRA_HEADERS,
                            Bundle().apply {
                                request.headers.forEach { (name, value) -> putString(name, value) }
                            },
                        )
                    },
                )
            } catch (_: Exception) {
                CloudflareLauncher.complete(id, CloudflareVerification.unavailable())
            }
        }

        val result = pending.await(WAIT_SECONDS)
        synchronized(LOCK) { waiting.remove(id) }
        return result
    }

    private class Pending {
        private val latch = CountDownLatch(1)

        @Volatile
        private var result: CloudflareVerification? = null

        fun finish(value: CloudflareVerification) {
            result = value
            latch.countDown()
        }

        fun await(seconds: Long): CloudflareVerification {
            val completed = latch.await(seconds, TimeUnit.SECONDS)
            return if (completed) {
                result ?: CloudflareVerification.unavailable()
            } else {
                CloudflareVerification.timeout()
            }
        }
    }

    companion object {
        /** Activity'nin 90 sn'lik kendi zaman asimindan sonra devreye girer. */
        private const val WAIT_SECONDS = 100L

        private val LOCK = Any()
        private val waiting = ConcurrentHashMap<String, Pending>()

        fun complete(id: String, result: CloudflareVerification) {
            val pending = synchronized(LOCK) { waiting.remove(id) }
            pending?.finish(result)
        }
    }
}
