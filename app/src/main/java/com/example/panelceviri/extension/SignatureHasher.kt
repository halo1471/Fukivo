package com.example.panelceviri.extension

import android.content.pm.PackageInfo
import android.os.Build
import eu.kanade.tachiyomi.util.lang.Hash
import java.io.File

/**
 * Uzanti APK'sinin **imza sertifikasi** ozetlerini hesaplar.
 *
 * Mihon `ExtensionLoader.getSignatures` semantigini izler: imzali APK'nin
 * sertifika SHA-256 ozeti (kucuk harf hex) guven anahtaridir. Dosya ozeti
 * (APK SHA-256) yalnizca indirme butunlugu icin kullanilir, guven icin degil.
 */
object SignatureHasher {

    /** [pkgInfo] icindeki imza sertifikalarinin SHA-256 ozetleri. */
    fun fromPackageInfo(pkgInfo: PackageInfo?): Set<String> {
        if (pkgInfo == null) return emptySet()

        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        } ?: return emptySet()

        return signatures.map { Hash.sha256(it.toByteArray()) }.toSet()
    }

    /** Cihazda kurulu [pkgName] paketinin imza ozetleri; paket yoksa bos. */
    fun fromInstalledPackage(packageManager: android.content.pm.PackageManager, pkgName: String): Set<String> {
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    pkgName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(PACKAGE_SIGNATURE_FLAGS.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(pkgName, PACKAGE_SIGNATURE_FLAGS)
            }
        }.getOrNull()

        return fromPackageInfo(pkgInfo)
    }

    /** Henuz kurulmamis bir APK dosyasinin imza ozetleri. */
    fun fromApkFile(packageManager: android.content.pm.PackageManager, file: File): Set<String> {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(
                file.absolutePath,
                android.content.pm.PackageManager.PackageInfoFlags.of(PACKAGE_SIGNATURE_FLAGS.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageArchiveInfo(file.absolutePath, PACKAGE_SIGNATURE_FLAGS)
        }

        return fromPackageInfo(pkgInfo)
    }

    /**
     * Magaza `signingKey` degerini karsilastirilabilir bicime getirir:
     * iki nokta ve bosluklar atilir, kucuk harfe cevrilir.
     */
    fun normalizeKey(raw: String?): String =
        raw.orEmpty().replace(":", "").replace(" ", "").trim().lowercase()

    private const val PACKAGE_SIGNATURE_FLAGS =
        android.content.pm.PackageManager.GET_SIGNATURES or
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
}
