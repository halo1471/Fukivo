package com.example.panelceviri.data.analysis

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.domain.analysis.BubbleBox
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ADIM 1 sözleşmesi: kapalıyken sıfır maliyet (dosya/bitmap/callback yok),
 * açıkken trace.jsonl + PNG + ZIP, detailedPages kapısı, traceId tekilliği,
 * saklama (son 3 oturum / 250 MB) ve manuel temizleme.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnalysisTraceTest {

    private lateinit var context: Context
    private lateinit var root: File
    private lateinit var settings: DetectionSettingsStore
    private lateinit var scope: TraceScope
    private lateinit var trace: AnalysisTrace

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        root = File("build/tmp/analysis-trace-test-${UUID.randomUUID()}").absoluteFile
        root.mkdirs()
        settings = DetectionSettingsStore(context)
        runBlocking { settings.setDebugTraceEnabled(false) }
        scope = TraceScope()
        trace = AnalysisTrace(context, settings, scope).also { it.useRootForTest(root) }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun bitmap(): Bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)

    @Test
    fun `kapaliyken noop doner ve hicbir dosya acilmaz`() = runBlocking {
        val session = trace.startRun(batchId = "b1")
        assertFalse(session.enabled)
        val bitmap = bitmap()
        session.event(1, "x", "p1-abc", mapOf("a" to 1))
        session.saveBitmap(1, "p1-abc", "stage", bitmap, force = true)
        session.finish()
        assertTrue(root.listFiles().isNullOrEmpty())
        assertFalse(bitmap.isRecycled)
        assertNull(scope.current)
        bitmap.recycle()
    }

    @Test
    fun `acikken jsonl ve zip uretilir png detailedPages kapisina uyar`() = runBlocking {
        val bitmap = bitmap()
        trace.withTraceEnabled(
            runId = "run-test-1",
            batchId = "batch-7",
            detailedPages = emptySet(),
        ) { session ->
            session.event(3, "hello", "p3-abcdef", mapOf("value" to 42, "box" to BubbleBox(1, 2, 3, 4)))
            session.saveBitmap(3, "p3-abcdef", "crop", bitmap)
        }
        val runDir = File(root, "run-test-1")
        val lines = File(runDir, "trace.jsonl").readLines()
        assertEquals(1, lines.size)
        val json = Json.parseToJsonElement(lines[0]).jsonObject
        assertEquals("run-test-1", json["runId"]!!.jsonPrimitive.content)
        assertEquals("batch-7", json["batchId"]!!.jsonPrimitive.content)
        assertEquals("p3-abcdef", json["traceId"]!!.jsonPrimitive.content)
        assertEquals(3, json["pageNumber"]!!.jsonPrimitive.content.toInt())
        assertFalse(File(runDir, "img/p3-abcdef__crop.png").exists())
        assertTrue(File(root, "run-test-1.zip").exists())
        assertFalse(bitmap.isRecycled)
        assertNull(scope.current)
        bitmap.recycle()
    }

    @Test
    fun `detayli sayfada png yazilir digerinde yalniz force yazar`() = runBlocking {
        val bitmap = bitmap()
        trace.withTraceEnabled(runId = "run-test-2", detailedPages = setOf(2)) { session ->
            session.saveBitmap(2, "p2-a", "crop", bitmap)
            session.saveBitmap(3, "p3-a", "crop", bitmap)
            session.saveBitmap(3, "p3-a", "forced", bitmap, force = true)
        }
        val img = File(root, "run-test-2/img")
        assertTrue(File(img, "p2-a__crop.png").exists())
        assertFalse(File(img, "p3-a__crop.png").exists())
        assertTrue(File(img, "p3-a__forced.png").exists())
        bitmap.recycle()
    }

    @Test
    fun `detailedPages null ise tum sayfalar detaylidir`() = runBlocking {
        val bitmap = bitmap()
        trace.withTraceEnabled(runId = "run-test-null", detailedPages = null) { session ->
            session.saveBitmap(9, "p9-a", "crop", bitmap)
        }
        assertTrue(File(root, "run-test-null/img/p9-a__crop.png").exists())
        bitmap.recycle()
    }

    @Test
    fun `traceId cakismasi ek alir`() = runBlocking {
        trace.withTraceEnabled(runId = "run-test-3") { session ->
            assertEquals("p1-abcdef0000", session.traceId(1, "abcdef0000"))
            assertEquals("p1-abcdef0000-2", session.traceId(1, "abcdef0000"))
        }
    }

    @Test
    fun `datastore ayari acikken startRun oturum acar ve endRun zip uretir`() = runBlocking {
        settings.setDebugTraceEnabled(true)
        val session = trace.startRun(batchId = "batch-9")
        assertTrue(session.enabled)
        assertEquals(session, scope.current)
        session.event(1, "e")
        trace.endRun(session)
        assertNull(scope.current)
        assertTrue(root.listFiles()!!.any { it.extension == "zip" })
    }

    @Test
    fun `saklama son uc oturumu tutar`() {
        for (i in 1..5) {
            val dir = File(root, "run-2026010$i-aaaaaa")
            dir.mkdirs()
            File(dir, "trace.jsonl").writeText("x")
        }
        trace.pruneRuns(root)
        assertEquals(
            listOf(
                "run-20260103-aaaaaa",
                "run-20260104-aaaaaa",
                "run-20260105-aaaaaa",
            ),
            root.listFiles()!!.map { it.name }.sorted(),
        )
    }

    @Test
    fun `saklama boyut sinirinda en eskiyi siler`() {
        for (i in 1..3) {
            val dir = File(root, "run-2026010$i-bbbbbb")
            dir.mkdirs()
            File(dir, "trace.jsonl").writeText("x".repeat(100))
        }
        trace.pruneRuns(root, keepRuns = 3, maxBytes = 250)
        assertEquals(
            listOf("run-20260102-bbbbbb", "run-20260103-bbbbbb"),
            root.listFiles()!!.map { it.name }.sorted(),
        )
    }

    @Test
    fun `release derlemesinde ayar acik olsa da teshis izi kapali kalir`() {
        assertFalse(traceRecordingAllowed(debugBuild = false, settingEnabled = true))
        assertTrue(traceRecordingAllowed(debugBuild = true, settingEnabled = true))
        assertFalse(traceRecordingAllowed(debugBuild = true, settingEnabled = false))
    }

    @Test
    fun `clearAllTraces her seyi siler`() = runBlocking {
        File(root, "run-x").mkdirs()
        File(root, "run-x.zip").writeText("z")
        trace.clearAllTraces()
        assertTrue(root.listFiles().isNullOrEmpty())
    }
}
