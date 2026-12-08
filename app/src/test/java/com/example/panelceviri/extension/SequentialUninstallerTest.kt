package com.example.panelceviri.extension

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SequentialUninstallerTest {

    @Test
    fun `bos secim no-op`() = runBlocking {
        var called = false
        val summary = SequentialUninstaller.run(listOf("", " ")) { called = true; UninstallOutcome.REMOVED }

        assertTrue(!called)
        assertEquals(0, summary.removed)
        assertEquals(0, summary.cancelled)
        assertEquals(0, summary.failed)
        assertEquals("0 kaldırıldı, 0 iptal edildi", summary.userMessage())
    }

    @Test
    fun `sirali kuyruk iptal reddi ve basarisizliktan sonraki pakete gecer`() = runBlocking {
        val calls = mutableListOf<String>()
        val summary = SequentialUninstaller.run(
            listOf("a", "b", "c", "d", "a", ""),
        ) { pkgName ->
            calls += pkgName
            when (pkgName) {
                "a" -> UninstallOutcome.REMOVED
                "b" -> UninstallOutcome.CANCELLED
                "c" -> UninstallOutcome.FAILED
                else -> UninstallOutcome.REMOVED
            }
        }

        assertEquals(listOf("a", "b", "c", "d"), calls)
        assertEquals(2, summary.removed)
        assertEquals(1, summary.cancelled)
        assertEquals(1, summary.failed)
        assertEquals(listOf("a", "b", "c", "d"), summary.results.map { it.pkgName })
        assertEquals(UninstallOutcome.CANCELLED, summary.results.first { it.pkgName == "b" }.outcome)
        assertEquals(UninstallOutcome.FAILED, summary.results.first { it.pkgName == "c" }.outcome)
    }

    @Test
    fun `tum kaldırmalar ve ornek summary`() = runBlocking {
        val summary = SequentialUninstaller.run(listOf("a", "b", "c")) { pkgName ->
            when (pkgName) {
                "a" -> UninstallOutcome.REMOVED
                "b" -> UninstallOutcome.REMOVED
                else -> UninstallOutcome.CANCELLED
            }
        }

        assertEquals(2, summary.removed)
        assertEquals(1, summary.cancelled)
        assertEquals(0, summary.failed)
        assertEquals("2 kaldırıldı, 1 iptal edildi", summary.userMessage())
    }

    @Test
    fun `paket hatasi throw olarak sizmaz sonraki paket calisir`() = runBlocking {
        val calls = mutableListOf<String>()
        val summary = SequentialUninstaller.run(listOf("a", "b", "c")) { pkgName ->
            calls += pkgName
            if (pkgName == "a") throw IllegalStateException("x")
            if (pkgName == "b") UninstallOutcome.CANCELLED else UninstallOutcome.REMOVED
        }

        assertEquals(listOf("a", "b", "c"), calls)
        assertEquals(1, summary.failed)
        assertEquals(1, summary.cancelled)
        assertEquals(1, summary.removed)
    }

    @Test
    fun `kullanici iptal sonucu CancellationException ile karistirilmaz`() = runBlocking {
        val calls = mutableListOf<String>()
        val summary = SequentialUninstaller.run(listOf("a", "b")) { pkgName ->
            calls += pkgName
            if (pkgName == "a") UninstallOutcome.CANCELLED else UninstallOutcome.REMOVED
        }
        assertEquals(listOf("a", "b"), calls)
        assertEquals(1, summary.cancelled)
    }

    @Test
    fun `coroutine CancellationException yutulmaz`() = runBlocking {
        val calls = mutableListOf<String>()
        try {
            SequentialUninstaller.run(listOf("a", "b")) { pkgName ->
                calls += pkgName
                throw CancellationException("scope cancelled")
            }
            fail("CancellationException bekleniyordu")
        } catch (_: CancellationException) {
            // expected
        }
        assertEquals(listOf("a"), calls)
    }

    @Test
    fun `ActivityResult ve PackageManager sonucu dogru eslenir`() {
        val cancelled = 0
        val ok = -1

        assertEquals(UninstallOutcome.REMOVED, classifyUninstallResult(ok, packageInstalledAfter = false))
        assertEquals(UninstallOutcome.REMOVED, classifyUninstallResult(cancelled, packageInstalledAfter = false, cancelledResultCode = cancelled))
        assertEquals(UninstallOutcome.CANCELLED, classifyUninstallResult(cancelled, packageInstalledAfter = true, cancelledResultCode = cancelled))
        assertEquals(UninstallOutcome.FAILED, classifyUninstallResult(ok, packageInstalledAfter = true))
        assertEquals(UninstallOutcome.FAILED, classifyUninstallResult(cancelled + 1, packageInstalledAfter = true, cancelledResultCode = cancelled))
    }
}
