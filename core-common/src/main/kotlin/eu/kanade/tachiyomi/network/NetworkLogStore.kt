package eu.kanade.tachiyomi.network

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tek bir ag isteginin ozeti. Cerez ve govde tutulmaz. */
data class NetworkLogEntry(
    val id: Long,
    val url: String,
    val code: Int,
    val server: String?,
    val cfMitigated: String?,
    val durationMs: Long,
)

/**
 * Son 15 ag isteginin ozetini bellekte tutar.
 */
object NetworkLogStore {

    private const val MAX_ENTRIES = 15

    private val enabled = AtomicBoolean(false)
    private val nextId = AtomicLong(0L)
    private val entries = CopyOnWriteArrayList<NetworkLogEntry>()

    private val _state = MutableStateFlow<List<NetworkLogEntry>>(emptyList())
    val state: StateFlow<List<NetworkLogEntry>> = _state.asStateFlow()

    fun setEnabled(value: Boolean) {
        enabled.set(value)
        if (!value) clear()
    }

    fun isEnabled(): Boolean = enabled.get()

    fun add(entry: NetworkLogEntry) {
        if (!enabled.get()) return
        entries.add(entry.copy(id = nextId.incrementAndGet()))
        while (entries.size > MAX_ENTRIES) {
            entries.removeAt(0)
        }
        _state.value = entries.toList()
    }

    fun clear() {
        entries.clear()
        _state.value = emptyList()
    }
}
