package com.example.panelceviri.extension

import android.content.ClipData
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

/** Indirilen APK'nin kurulum oncesi incelenmesi. */
data class ApkInspection(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val libVersion: LibVersion?,
    val signatureHashes: Set<String>,
)

/** Sistem yukleyicisinin acilip acilmadigi. */
sealed interface InstallLaunch {
    data object Launched : InstallLaunch
    data object PermissionRequired : InstallLaunch
    data class Failed(val reason: String) : InstallLaunch
}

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

    /** Verilen **imza** ozetini guvenilir listeye ekler. */
    suspend fun trust(signatureHash: String) {
        trustStore.trust(signatureHash)
        loadNow()
    }

    /** Kullanici tarafindan kaydedilen ve magaza kaynakli imza guvenini siler. */
    suspend fun revokeTrustedSignature(signatureHash: String) {
        trustStore.revoke(signatureHash)
        loadNow()
    }

    fun installedPackageNames(): Set<String> = _extensions.value.map { it.pkgName }.toSet()

    fun isPackageInstalled(pkgName: String): Boolean {
        val packageManager = context.packageManager
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(pkgName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(pkgName, 0)
            }
            true
        }.getOrDefault(false)
    }

    suspend fun downloadApk(apkUrl: String): DownloadedApk = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "extension_apks").apply { mkdirs() }
        val fileName = apkUrl.substringAfterLast('/').takeIf { it.endsWith(".apk") }
            ?: "extension-${System.currentTimeMillis()}.apk"
        val target = File(directory, fileName)
        var completed = false

        try {
            network.client.newCall(GET(apkUrl)).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("APK indirilemedi: HTTP ${response.code}")
                }
                response.body.byteStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }

            val downloadedApk = DownloadedApk(target, ApkHasher.sha256(target))
            completed = true
            downloadedApk
        } finally {
            if (!completed) runCatching { if (target.exists()) target.delete() }
        }
    }

    /**
     * Indirilen dosyanin gercekten bir uzanti APK'si oldugunu ve host ile uyumlu
     * oldugunu kurulumdan once dogrular.
     */
    fun inspectApk(file: File): Result<ApkInspection> = runCatching {
        val packageManager = context.packageManager
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(
                file.absolutePath,
                android.content.pm.PackageManager.PackageInfoFlags.of(ARCHIVE_FLAGS.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageArchiveInfo(file.absolutePath, ARCHIVE_FLAGS)
        } ?: error("APK okunamadi (bozuk veya APK degil)")

        val metaData = packageInfo.applicationInfo?.metaData
        val rawLib = runCatching { metaData?.get("tachiyomix.extensionLib") }.getOrNull()

        ApkInspection(
            packageName = packageInfo.packageName.orEmpty(),
            versionName = packageInfo.versionName.orEmpty(),
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            },
            libVersion = LibVersion.parse(rawLib),
            signatureHashes = SignatureHasher.fromPackageInfo(packageInfo),
        )
    }

    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /**
     * Sistem yukleyicisini acar. Bilinmeyen kaynak izni yoksa ilgili ayar ekrani
     * acilir ve [InstallLaunch.PermissionRequired] doner; izin verildikten sonra
     * cagiran taraf tekrar denemelidir.
     */
    fun installApk(file: File): InstallLaunch {
        if (!canInstallPackages()) {
            val opened = runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess

            return if (opened) {
                InstallLaunch.PermissionRequired
            } else {
                InstallLaunch.Failed("Bilinmeyen kaynaklar ayari acilamadi")
            }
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
            // Bazi OEM yukleyicileri URI iznini yalnizca ClipData uzerinden alir.
            clipData = ClipData.newRawUri("apk", uri)
        }

        return runCatching {
            context.startActivity(intent)
            InstallLaunch.Launched
        }.getOrElse { throwable ->
            InstallLaunch.Failed(
                throwable.message?.takeIf { it.isNotBlank() }
                    ?: "Sistem yukleyicisi bulunamadi",
            )
        }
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

    private companion object {
        @Suppress("DEPRECATION")
        const val ARCHIVE_FLAGS = android.content.pm.PackageManager.GET_META_DATA or
            android.content.pm.PackageManager.GET_SIGNATURES or
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
    }
}
