package com.example.panelceviri.extension.cloudflare

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import eu.kanade.tachiyomi.network.CloudflareVerifier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Cloudflare dogrulamasini gorunur bir Activity uzerinden yapar.
 *
 * OkHttp interceptor'i arka planda beklerken Activity ana is parcaciginda acilir.
 */
class CloudflareLauncher(
    private val appContext: Context,
) : CloudflareVerifier {

    override fun verify(url: String, userAgent: String, headers: Map<String, String>): Boolean {
        val pending: Pending
        var shouldLaunch = false

        synchronized(LOCK) {
            val current = active
            if (current != null) {
                pending = current
            } else {
                pending = Pending()
                active = pending
                shouldLaunch = true
            }
        }

        if (shouldLaunch) {
            Handler(Looper.getMainLooper()).post {
                try {
                    appContext.startActivity(
                        Intent(appContext, CloudflareActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            putExtra(CloudflareActivity.EXTRA_URL, url)
                            putExtra(CloudflareActivity.EXTRA_USER_AGENT, userAgent)
                        },
                    )
                } catch (_: Exception) {
                    complete(false)
                }
            }
        }

        return pending.await()
    }

    private class Pending {
        private val latch = CountDownLatch(1)

        @Volatile
        private var success = false

        fun finish(value: Boolean) {
            success = value
            latch.countDown()
        }

        fun await(): Boolean {
            val completed = latch.await(65, TimeUnit.SECONDS)
            if (!completed) {
                complete(false)
                return false
            }
            return success
        }
    }

    companion object {
        private val LOCK = Any()

        @Volatile
        private var active: Pending? = null

        fun complete(success: Boolean) {
            val pending = synchronized(LOCK) {
                active.also { active = null }
            }
            pending?.finish(success)
        }
    }
}
