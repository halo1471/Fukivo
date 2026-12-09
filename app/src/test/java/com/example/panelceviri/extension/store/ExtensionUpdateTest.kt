package com.example.panelceviri.extension.store

import com.example.panelceviri.extension.ExtensionContentWarning
import com.example.panelceviri.extension.HostExtension
import com.example.panelceviri.extension.LibVersion
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionUpdateTest {

    @Test
    fun `versionCode karsilastirma yeni esit eski ve kurulu olmayan`() {
        val installed = host(pkgName = "pkg", versionCode = 10, versionName = "1.0")

        assertTrue(isExtensionUpdate(installed, available(pkgName = "pkg", versionCode = 11, versionName = "0.1")))
        assertFalse(isExtensionUpdate(installed, available(pkgName = "pkg", versionCode = 10, versionName = "9.0")))
        assertFalse(isExtensionUpdate(installed, available(pkgName = "pkg", versionCode = 9, versionName = "2.0")))
        assertTrue(isExtensionUpdate(installed, available(pkgName = "pkg", versionCode = 11).copy(versionName = "")))
        assertTrue(repoVersionIsNewer(11, 10))
        assertFalse(repoVersionIsNewer(10, 10))
        assertFalse(repoVersionIsNewer(9, 10))
        assertTrue(isExtensionUpdate(installed, available(pkgName = "pkg", versionCode = 11)))
        assertFalse(isExtensionUpdate(installed, available(pkgName = "other", versionCode = 11)))
        // versionName-only changes do not count.
        assertFalse(isExtensionUpdate(installed, available(pkgName = "pkg", versionCode = 10, versionName = "2.0")))
    }

    @Test
    fun `supported lib version`() {
        assertTrue(supportedLibVersion("1.6"))
        assertFalse(supportedLibVersion("1.5"))
        assertFalse(supportedLibVersion("1.7"))
        assertFalse(supportedLibVersion("2.0"))
        assertFalse(supportedLibVersion(""))
        assertFalse(supportedLibVersion(null))

        val installed = host(pkgName = "pkg", versionCode = 1)
        val repo = available(pkgName = "pkg", versionCode = 2)
        assertTrue(isExtensionUpdate(installed, repo.copy(libVersion = "1.6")))
        assertFalse(isExtensionUpdate(installed, repo.copy(libVersion = "1.5")))
        assertFalse(isExtensionUpdate(installed, repo.copy(libVersion = "1.7")))
        assertFalse(isExtensionUpdate(installed, repo.copy(libVersion = "2.0")))
        assertFalse(isExtensionUpdate(installed, repo.copy(libVersion = "")))
    }

    @Test
    fun `find updates only installed matching package ordered no repo new`() {
        val installed = listOf(host(pkgName = "a", versionCode = 1), host(pkgName = "b", versionCode = 2))
        val repo = listOf(
            available(pkgName = "a", versionCode = 2, name = "A"),
            available(pkgName = "a", versionCode = 3, name = "A"),
            available(pkgName = "b", versionCode = 2),
            available(pkgName = "b", versionCode = 3, libVersion = "1.7"),
            available(pkgName = "c", versionCode = 99, name = "C"),
        )

        val updates = findExtensionUpdates(installed, repo)

        assertEquals(1, updates.size) // duplicate `a`, first matching repo entry wins if both valid; this repo has one valid + one valid
        // More precise duplicate test below.
    }

    @Test
    fun `find updates duplicate repo versions chooses distinct package`() {
        val installed = listOf(host(pkgName = "a", versionCode = 1, name = "A"))
        val repo = listOf(
            available(pkgName = "a", versionCode = 2, name = "A"),
            available(pkgName = "a", versionCode = 3, name = "A"),
        )

        val updates = findExtensionUpdates(installed, repo)

        assertEquals(1, updates.size)
        assertEquals(2, updates.single().newVersionCode)
    }

    @Test
    fun `current new version name and code`() {
        val update = findExtensionUpdates(
            listOf(host(pkgName = "a", versionCode = 1, versionName = "1.0", name = "A")),
            listOf(available(pkgName = "a", versionCode = 2, versionName = "2.0", name = "A")),
        ).single()

        assertEquals("1.0", update.currentVersionName)
        assertEquals("2.0", update.newVersionName)
        assertEquals(1L, update.currentVersionCode)
        assertEquals(2L, update.newVersionCode)
    }

    @Test
    fun `signature match normalize real sha256 mismatch empty multi`() {
        val key = "ab".repeat(32)
        assertTrue(signatureMatch(setOf(key), setOf(key)))
        assertTrue(signatureMatch(setOf("AB CD".replace("CD", "CD")), setOf("abcd"))) // normalized separators
        assertTrue(signatureMatch(setOf("A B".replace("B", key.drop(1))), setOf(key))) // normalization
        assertTrue(signatureMatch(setOf("x", key), setOf("y", key)))
        val renderedKey = key.chunked(2).joinToString(": ").uppercase()
        assertTrue(signatureMatch(setOf(renderedKey), setOf(key)))
        val spacedKey = key.chunked(2).joinToString(" ").uppercase()
        assertTrue(signatureMatch(setOf(spacedKey), setOf(key)))
        assertFalse(signatureMatch(emptySet(), setOf(key)))
        assertFalse(signatureMatch(setOf(key), emptySet()))
        assertFalse(signatureMatch(setOf(key), setOf("other")))
        assertFalse(signatureMatch(setOf(""), setOf("")))
    }

    @Test
    fun `sequential queue ordering cancelled failed signature continue summary progress`() = runBlocking {
        val updates = (1..5).map { index ->
            val installed = host(pkgName = "pkg$index", versionCode = 1)
            ExtensionUpdate(installed, available(pkgName = "pkg$index", versionCode = 2))
        }
        val calls = mutableListOf<String>()
        val progress = mutableListOf<ExtensionUpdateProgress>()
        val outcomes = mapOf(
            "pkg1" to ExtensionUpdateOutcome.UPDATED,
            "pkg2" to ExtensionUpdateOutcome.CANCELLED,
            "pkg3" to ExtensionUpdateOutcome.FAILED,
            "pkg4" to ExtensionUpdateOutcome.SIGNATURE_MISMATCH,
            "pkg5" to ExtensionUpdateOutcome.UPDATED,
        )

        val summary = SequentialExtensionUpdateQueue.run(
            updates = updates,
            installOne = { update ->
                calls += update.pkgName
                outcomes.getValue(update.pkgName)
            },
            onProgress = { progress += it },
        )

        assertEquals((1..5).map { "pkg$it" }, calls)
        assertEquals(2, summary.updated)
        assertEquals(1, summary.cancelled)
        assertEquals(1, summary.failed)
        assertEquals(1, summary.signatureMismatch)
        assertEquals(listOf("0/5", "1/5", "2/5", "3/5", "4/5", "5/5"), progress.map { it.label })
        assertEquals("2 güncellendi, 1 iptal edildi, 1 başarısız, 1 imza uyuşmazlığı", summary.userMessage())
    }

    @Test
    fun `thrown per package failure continues cancellation exception propagated empty no-op`() = runBlocking {
        val one = ExtensionUpdate(host(pkgName = "a", versionCode = 1), available(pkgName = "a", versionCode = 2))
        val two = ExtensionUpdate(host(pkgName = "b", versionCode = 1), available(pkgName = "b", versionCode = 2))
        val calls = mutableListOf<String>()

        val summary = SequentialExtensionUpdateQueue.run(
            updates = listOf(one, two, one),
            installOne = { update ->
                calls += update.pkgName
                if (update.pkgName == "a") error("boom")
                ExtensionUpdateOutcome.UPDATED
            },
        )
        assertEquals(listOf("a", "b"), calls)
        assertEquals(1, summary.failed)
        assertEquals(1, summary.updated)
        assertTrue(
            SequentialExtensionUpdateQueue.run(
                updates = emptyList(),
                installOne = { ExtensionUpdateOutcome.UPDATED },
            ).results.isEmpty(),
        )

        try {
            SequentialExtensionUpdateQueue.run(
                updates = listOf(one),
                installOne = { throw CancellationException("stop") },
            )
            error("expected")
        } catch (_: CancellationException) {
            // rethrow, not converted to per-package CANCELLED
        }
    }

    private fun host(
        pkgName: String,
        versionCode: Long = 1,
        versionName: String = "1.0",
        name: String = pkgName,
    ) = HostExtension(
        name = name,
        pkgName = pkgName,
        versionName = versionName,
        versionCode = versionCode,
        libVersion = LibVersion(1, 6),
        contentWarning = ExtensionContentWarning.SAFE,
        signatureHash = null,
        apkPath = null,
        sources = emptyList(),
    )

    private fun available(
        pkgName: String,
        versionCode: Long,
        versionName: String = "1.0",
        name: String = pkgName,
        libVersion: String = "1.6",
    ) = AvailableExtension(
        name = name,
        pkgName = pkgName,
        apkUrl = "https://x.test/$pkgName.apk",
        iconUrl = null,
        libVersion = libVersion,
        versionCode = versionCode,
        versionName = versionName,
        lang = "en",
        contentWarning = ExtensionContentWarning.SAFE,
        sources = emptyList(),
        storeName = "test",
        storeSigningKey = "",
    )
}
