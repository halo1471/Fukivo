package com.example.panelceviri.domain.history

import com.example.panelceviri.domain.model.ReadingHistory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class HistoryGroup(
    val label: String,
    val entries: List<ReadingHistory>,
)

object HistoryGrouping {

    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    fun group(
        entries: List<ReadingHistory>,
        now: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<HistoryGroup> {
        val today = Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate()
        val ordered = entries.sortedByDescending { it.readAt }
        val groups = linkedMapOf<String, MutableList<ReadingHistory>>()
        ordered.forEach { entry ->
            val day = Instant.ofEpochMilli(entry.readAt).atZone(zoneId).toLocalDate()
            val label = dayLabel(day, today)
            groups.getOrPut(label) { mutableListOf() }.add(entry)
        }
        return groups.map { (label, values) -> HistoryGroup(label, values) }
    }

    fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
        today -> "Bugün"
        today.minusDays(1) -> "Dün"
        else -> day.format(dateFormatter)
    }
}
