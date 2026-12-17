package com.example.panelceviri.data.render

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.MessageDigest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ADIM A1: model indirme altyapısının saf parçaları (SHA-256 + atomik taşıma). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiModelManagerTest {

    private fun manager(): AiModelManager = AiModelManager(
        ApplicationProvider.getApplicationContext<Context>(),
        OkHttpClient(),
    )

    @Test
    fun `sha256 bilinen icerikle eslesir`() {
        val file = File.createTempFile("lama-test", ".bin")
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                manager().sha256(file),
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun `moveAtomically hedefi degistirir ve kaynagi siler`() {
        val dir = File.createTempFile("lama-move", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }
        try {
            val source = File(dir, "lama.onnx.tmp").apply { writeText("yeni") }
            val target = File(dir, "lama.onnx").apply { writeText("eski") }
            assertTrue(manager().moveAtomically(source, target))
            assertEquals("yeni", target.readText())
            assertFalse(source.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `moveAtomically olmayan kaynakta false doner`() {
        val dir = File.createTempFile("lama-move2", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }
        try {
            assertFalse(
                manager().moveAtomically(File(dir, "yok.tmp"), File(dir, "hedef.onnx")),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `model yoksa isReady false`() {
        assertFalse(manager().isReady())
    }

    @Test
    fun `baberu paketi tanimi tutarli ve toplam boyut dogru`() {
        val files = AiModelManager.BABERU_FILES
        assertEquals(4, files.size)
        assertEquals(files.size, files.map { it.relativePath }.toSet().size)
        for (spec in files) {
            assertTrue(spec.relativePath, spec.bytes > 0)
            assertEquals(spec.relativePath, 64, spec.sha256.length)
            assertTrue(spec.relativePath, spec.sha256.all { it in "0123456789abcdef" })
            assertTrue(spec.relativePath, spec.url.endsWith(spec.relativePath))
        }
        assertEquals(122_273_309L, AiModelManager.BABERU_TOTAL_BYTES)
    }

    @Test
    fun `baberu modeli yoksa isBaberuReady false`() {
        assertFalse(manager().isBaberuReady())
    }
}
