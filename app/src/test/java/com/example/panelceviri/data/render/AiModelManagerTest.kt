package com.example.panelceviri.data.render

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.analysis.MiniHttpServer
import com.example.panelceviri.data.analysis.MiniResponse
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ADIM A1: model indirme altyapısının saf parçaları (SHA-256 + atomik taşıma). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiModelManagerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanModelDirs()
    }

    @After
    fun tearDown() {
        cleanModelDirs()
    }

    private fun cleanModelDirs() {
        File(context.filesDir, AiModelManager.AI_MODELS_DIR).deleteRecursively()
        context.getExternalFilesDir(AiModelManager.AI_MODELS_DIR)?.deleteRecursively()
    }

    private fun manager(): AiModelManager = AiModelManager(
        context,
        OkHttpClient(),
    )

    private fun manager(lamaSpec: ModelFileSpec, baberuFiles: List<ModelFileSpec>): AiModelManager =
        AiModelManager(context, OkHttpClient(), lamaSpec, baberuFiles)

    private fun sha256(payload: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

    private fun spec(relativePath: String, payload: ByteArray): ModelFileSpec =
        ModelFileSpec(
            relativePath = relativePath,
            url = "http://127.0.0.1:${serverPort}/$relativePath",
            sha256 = sha256(payload),
            bytes = payload.size.toLong(),
        )

    private var serverPort: Int = 0

    private fun serve(files: Map<String, ByteArray>): MiniHttpServer =
        MiniHttpServer { request ->
            val payload = files[request.path]
            if (payload != null) {
                MiniResponse(200, "application/octet-stream", payload.toString(Charsets.UTF_8))
            } else {
                MiniResponse(404, "text/plain", "yok")
            }
        }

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
    fun `model yoksa isReady false ve birincil yol filesDir altindadir`() {
        val lama = manager()
        assertFalse(lama.isReady())
        assertEquals(
            File(context.filesDir, "${AiModelManager.AI_MODELS_DIR}/${AiModelManager.MODEL_NAME}")
                .absolutePath,
            lama.modelFile().absolutePath,
        )
    }

    @Test
    fun `lama indirmesi filesDir altina yazar ve siler`() {
        val payload = "lama-test-payload".toByteArray()
        val server = serve(mapOf("/lama.onnx" to payload))
        serverPort = server.port
        try {
            val lama = manager(
                lamaSpec = spec("lama.onnx", payload),
                baberuFiles = emptyList(),
            )

            val result = runBlocking { lama.download() }

            assertTrue(result.isSuccess)
            val target = result.getOrThrow()
            assertEquals(
                File(context.filesDir, "${AiModelManager.AI_MODELS_DIR}/${AiModelManager.MODEL_NAME}")
                    .absolutePath,
                target.absolutePath,
            )
            assertArrayEquals(payload, target.readBytes())
            assertTrue(lama.isReady())
            assertFalse(File(target.parentFile, "lama.onnx.tmp").exists())

            assertTrue(runBlocking { lama.delete() })
            assertFalse(target.exists())
            assertFalse(lama.isReady())
        } finally {
            server.close()
        }
    }

    @Test
    fun `baberu indirmesi alt klasorleri olusturur ve siler`() {
        val vision = "vision-int4-payload".toByteArray()
        val vocab = "{\"a\":1}".toByteArray()
        val server = serve(
            mapOf(
                "/onnx/vision_int4.onnx" to vision,
                "/tokenizer/vocab.json" to vocab,
            ),
        )
        serverPort = server.port
        try {
            val files = listOf(
                spec("onnx/vision_int4.onnx", vision),
                spec("tokenizer/vocab.json", vocab),
            )
            val lama = manager(
                lamaSpec = spec("lama.onnx", "x".toByteArray()),
                baberuFiles = files,
            )

            val result = runBlocking { lama.downloadBaberu() }

            assertTrue(result.isSuccess)
            val dir = result.getOrThrow()
            val expectedDir = File(context.filesDir, "${AiModelManager.AI_MODELS_DIR}/baberu")
            assertEquals(expectedDir.absolutePath, dir.absolutePath)
            assertArrayEquals(
                vision,
                File(expectedDir, "onnx/vision_int4.onnx").readBytes(),
            )
            assertArrayEquals(vocab, File(expectedDir, "tokenizer/vocab.json").readBytes())
            assertFalse(File(expectedDir, "onnx/vision_int4.onnx.tmp").exists())
            assertTrue(lama.isBaberuReady())

            assertTrue(runBlocking { lama.deleteBaberu() })
            assertFalse(expectedDir.exists())
            assertFalse(lama.isBaberuReady())
        } finally {
            server.close()
        }
    }

    @Test
    fun `eski dis depolamadaki gecerli model okunabilir yedek olur`() {
        val lamaPayload = "legacy-lama".toByteArray()
        val vision = "legacy-vision".toByteArray()
        val vocab = "legacy-vocab".toByteArray()
        val lamaSpec = ModelFileSpec("lama.onnx", "http://127.0.0.1/lama", sha256(lamaPayload), lamaPayload.size.toLong())
        val baberuSpecs = listOf(
            ModelFileSpec("onnx/vision_int4.onnx", "http://127.0.0.1/v", sha256(vision), vision.size.toLong()),
            ModelFileSpec("tokenizer/vocab.json", "http://127.0.0.1/t", sha256(vocab), vocab.size.toLong()),
        )
        val externalRoot = context.getExternalFilesDir(AiModelManager.AI_MODELS_DIR)!!
        val legacyLama = File(externalRoot, "lama.onnx").apply { writeBytes(lamaPayload) }
        File(externalRoot, "baberu/onnx").mkdirs()
        File(externalRoot, "baberu/tokenizer").mkdirs()
        File(externalRoot, "baberu/onnx/vision_int4.onnx").writeBytes(vision)
        File(externalRoot, "baberu/tokenizer/vocab.json").writeBytes(vocab)

        val lama = manager(lamaSpec, baberuSpecs)

        assertEquals(legacyLama.absolutePath, lama.modelFile().absolutePath)
        assertTrue(lama.isReady())
        assertEquals(
            File(externalRoot, "baberu").absolutePath,
            lama.baberuDir().absolutePath,
        )
        assertTrue(lama.isBaberuReady())

        // Silme birincil kökte çalışır; eski dış klasör silinemezse çökmez.
        assertTrue(runBlocking { lama.delete() })
        assertTrue(runBlocking { lama.deleteBaberu() })
        assertFalse(lama.isReady())
        assertFalse(lama.isBaberuReady())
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
