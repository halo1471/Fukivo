package com.example.panelceviri.extension.install

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.example.panelceviri.extension.store.ExtensionUpdateOutcome
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** PackageInstaller output for a single extension package. */
object ExtensionPackageInstaller {
    const val ACTION_RESULT = "com.example.panelceviri.action.EXTENSION_PACKAGE_INSTALL_RESULT"
    const val EXTRA_TOKEN = "com.example.panelceviri.extra.EXTENSION_PACKAGE_INSTALL_TOKEN"
    private const val INSTALL_TIMEOUT_MS = 5 * 60 * 1_000L

    private val pending = ConcurrentHashMap<String, CompletableDeferred<ExtensionUpdateOutcome>>()
    private val sessionIds = ConcurrentHashMap<String, Int>()

    suspend fun install(
        context: Context,
        apkFile: File,
        pkgName: String,
    ): ExtensionUpdateOutcome = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val packageInstaller = appContext.packageManager.packageInstaller
        val token = UUID.randomUUID().toString()
        val result = CompletableDeferred<ExtensionUpdateOutcome>()
        pending[token] = result

        var sessionId = -1
        var committed = false
        try {
            require(apkFile.isFile) { "Güncelleme APK'sı bulunamadı" }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(pkgName)
            }
            sessionId = packageInstaller.createSession(params)
            sessionIds[token] = sessionId
            val session = packageInstaller.openSession(sessionId)
            session.use { installSession ->
                val apkLength = apkFile.length()
                installSession.openWrite("base.apk", 0, apkLength).use { output ->
                    FileInputStream(apkFile).use { input -> input.copyTo(output) }
                    output.flush()
                    installSession.fsync(output)
                }

                val resultComponent = ComponentName(appContext, ExtensionPackageInstallReceiver::class.java)
                val resultIntent = Intent().apply {
                    component = resultComponent
                    setComponent(resultComponent)
                    action = ACTION_RESULT
                    putExtra(EXTRA_TOKEN, token)
                }
                val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pendingResult = PendingIntent.getBroadcast(
                    appContext,
                    token.hashCode(),
                    resultIntent,
                    pendingFlags,
                )
                installSession.commit(pendingResult.intentSender)
                committed = true
            }

            withTimeout(INSTALL_TIMEOUT_MS) { result.await() }
        } catch (timeout: TimeoutCancellationException) {
            abandon(appContext, token, sessionId)
            ExtensionUpdateOutcome.CANCELLED
        } catch (cancellation: CancellationException) {
            abandon(appContext, token, sessionId)
            throw cancellation
        } catch (_: Throwable) {
            abandon(appContext, token, sessionId)
            ExtensionUpdateOutcome.FAILED
        } finally {
            pending.remove(token)
            sessionIds.remove(token)
            if (!committed && sessionId >= 0) runCatching { packageInstaller.abandonSession(sessionId) }
        }
    }

    fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESULT) return
        val token = intent.getStringExtra(EXTRA_TOKEN) ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmationIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmationIntent == null) {
                    complete(token, ExtensionUpdateOutcome.FAILED, abandonContext = context)
                    return
                }
                val launched = runCatching {
                    context.applicationContext.startActivity(
                        confirmationIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.isSuccess
                if (!launched) complete(token, ExtensionUpdateOutcome.FAILED, abandonContext = context)
            }

            PackageInstaller.STATUS_SUCCESS -> complete(token, ExtensionUpdateOutcome.UPDATED, abandonContext = context)
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                complete(token, ExtensionUpdateOutcome.CANCELLED, abandonContext = context)
            }

            PackageInstaller.STATUS_FAILURE,
            PackageInstaller.STATUS_FAILURE_BLOCKED,
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            PackageInstaller.STATUS_FAILURE_INVALID,
            PackageInstaller.STATUS_FAILURE_STORAGE,
            -> complete(token, ExtensionUpdateOutcome.FAILED, abandonContext = context)

            else -> complete(token, ExtensionUpdateOutcome.FAILED, abandonContext = context)
        }
    }

    private fun complete(token: String, outcome: ExtensionUpdateOutcome, abandonContext: Context? = null) {
        pending[token]?.complete(outcome)
        pending.remove(token)
        if (outcome != ExtensionUpdateOutcome.UPDATED && abandonContext != null) {
            abandon(abandonContext.applicationContext, token, sessionIds[token] ?: -1)
        }
    }

    private fun abandon(context: Context, token: String, sessionId: Int) {
        val id = if (sessionId >= 0) sessionId else sessionIds[token] ?: -1
        if (id >= 0) runCatching { context.packageManager.packageInstaller.abandonSession(id) }
    }
}

class ExtensionPackageInstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val appContext = context?.applicationContext ?: return
        if (intent == null) return
        ExtensionPackageInstaller.onReceive(appContext, intent)
    }
}
