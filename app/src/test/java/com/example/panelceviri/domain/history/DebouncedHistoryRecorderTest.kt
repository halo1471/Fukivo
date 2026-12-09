package com.example.panelceviri.domain.history

import com.example.panelceviri.domain.model.ReadingHistory
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebouncedHistoryRecorderTest {

    private fun waitUntil(timeoutMillis: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timeout" }
            Thread.sleep(10L)
        }
    }

    @Test
    fun `hizli submitler yalnizca son degeri yazar`() = runBlocking {
        val written = mutableListOf<String>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val recorder = DebouncedHistoryRecorder<String>(
                scope = scope,
                delayMillis = 80L,
                writer = { value -> synchronized(written) { written.add(value) } },
            )
            recorder.submit("a")
            recorder.submit("b")
            recorder.submit("c")
            waitUntil { synchronized(written) { written.isNotEmpty() } }
            Thread.sleep(150L)
            synchronized(written) { assertEquals(listOf("c"), written.toList()) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `flushNow bekleyen kaydi hemen yazar ve tekrar yazmaz`() = runBlocking {
        val written = mutableListOf<String>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val recorder = DebouncedHistoryRecorder<String>(
                scope = scope,
                delayMillis = 60_000L,
                writer = { value -> synchronized(written) { written.add(value) } },
            )
            recorder.submit("son")
            recorder.flushNow()
            synchronized(written) { assertEquals(listOf("son"), written.toList()) }
            recorder.flushNow()
            synchronized(written) { assertEquals(listOf("son"), written.toList()) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `flushOnClear iptal edilen kapsamda bile bekleyen kaydi yazar`() {
        val written = mutableListOf<String>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val independent = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val recorder = DebouncedHistoryRecorder<String>(
                scope = scope,
                delayMillis = 60_000L,
                writer = { value -> synchronized(written) { written.add(value) } },
            )
            recorder.submit("kapanista")
            recorder.flushOnClear(independent)
            waitUntil { synchronized(written) { written.isNotEmpty() } }
            synchronized(written) { assertEquals(listOf("kapanista"), written.toList()) }
        } finally {
            scope.cancel()
            independent.cancel()
        }
    }

    @Test
    fun `flushOnClear bekleyen kayit yoksa hicbir sey yazmaz`() {
        val written = mutableListOf<String>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val independent = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val recorder = DebouncedHistoryRecorder<String>(
                scope = scope,
                delayMillis = 10L,
                writer = { value -> synchronized(written) { written.add(value) } },
            )
            recorder.flushOnClear(independent)
            Thread.sleep(100L)
            synchronized(written) { assertTrue(written.isEmpty()) }
        } finally {
            scope.cancel()
            independent.cancel()
        }
    }
}

class HistoryGroupingTest {

    private val zone = ZoneId.of("UTC")

    private fun entry(id: Long, readAt: Long) = ReadingHistory(
        id = id,
        entryKey = "key-$id",
        isLocal = false,
        mangaTitle = "Seri",
        chapterName = "Bolum $id",
        readAt = readAt,
    )

    @Test
    fun `bugun dun ve tarih gruplari olusur en yeni once`() {
        fun at(dayOffset: Long, hour: Int): Long =
            java.time.LocalDate.of(2026, 9, 3).plusDays(dayOffset)
                .atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

        val now = at(0, 20)
        val entries = listOf(
            entry(1, at(-2, 9)),
            entry(2, at(0, 8)),
            entry(3, at(-1, 23)),
            entry(4, at(0, 19)),
            entry(5, at(-5, 10)),
        )
        val groups = HistoryGrouping.group(entries, now = now, zoneId = zone)

        assertEquals(listOf("Bugün", "Dün", "01.09.2026", "29.08.2026"), groups.map { it.label })
        assertEquals(listOf(4L, 2L), groups[0].entries.map { it.id })
        assertEquals(listOf(3L), groups[1].entries.map { it.id })
        assertEquals(listOf(1L), groups[2].entries.map { it.id })
        assertEquals(listOf(5L), groups[3].entries.map { it.id })
    }

    @Test
    fun `bos liste bos grup doner`() {
        assertTrue(HistoryGrouping.group(emptyList(), now = 0L, zoneId = zone).isEmpty())
    }

    @Test
    fun `dayLabel sinirlari`() {
        val today = java.time.LocalDate.of(2026, 9, 3)
        assertEquals("Bugün", HistoryGrouping.dayLabel(today, today))
        assertEquals("Dün", HistoryGrouping.dayLabel(today.minusDays(1), today))
        assertEquals("31.08.2026", HistoryGrouping.dayLabel(today.minusDays(3), today))
    }
}
