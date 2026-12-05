package com.example.panelceviri.extension

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class DownloadedApk(
    val file: File,
    val sha256: String,
)

/** Uzantilari yukler, guven listesini yonetir ve APK kurar/kaldirir. */
@Singleton
class ExtensionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val loader: HostExtensionLoader,
    private val trustStore: ExtensionTrustStore,
    private val network: NetworkHelper,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadMutex = Mutex()

    private val _extensions = MutableStateFlow<List<HostExtension>>(emptyList())
    val extensions: StateFlow<List<HostExtension>> = _extensions.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        scope.launch {
            ExtensionRefreshBus.events.collect { loadNow() }
        }
        reload()
    }

    fun reload() {
        scope.launch { loadNow() }
    }

    suspend fun loadNow() = loadMutex.withLock {
        _loading.value = true
        try {
            _extensions.value = loader.loadAll()
            _error.value = null
        } catch (throwable: Throwable) {
            _error.value = throwable.message ?: throwable.javaClass.simpleName
        } finally {
            _loading.value = false
        }
    }

    suspend fun trust(hash: String) {
        trustStore.trust(hash)
        loadNow()
    }

    fun installedPackageNames(): Set<String> = _extensions.value.map { it.pkgName }.toSet()

    suspend fun downloadApk(apkUrl: String): DownloadedApk = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "extension_apks").apply { mkdirs() }
        val fileName = apkUrl.substringAfterLast('/').takeIf { it.endsWith(".apk") }
            ?: "extension-${System.currentTimeMillis()}.apk"
        val target = File(directory, fileName)

        network.client.newCall(GET(apkUrl)).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("APK indirilemedi: HTTP ${response.code}")
            }
            response.body.byteStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }

        DownloadedApk(target, ApkHasher.sha256(target))
    }

    /**
     * @return sistem yukleyicisi acildiysa true. Bilinmeyen kaynak izni yoksa
     * ilgili ayar ekrani acilir ve false doner.
     */
    fun installApk(file: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun uninstall(pkgName: String): Boolean {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkgName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
