package io.github.blelockrelay.relay.storage

import android.content.Context
import io.github.blelockrelay.relay.core.BoundedEventLog
import io.github.blelockrelay.relay.core.EventEntry
import io.github.blelockrelay.relay.core.EventKind
import io.github.blelockrelay.relay.core.EventSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * The on-device record of connections, commands and results, newest [CAPACITY] entries.
 * Kept in `noBackupFilesDir`. It never goes to logcat.
 */
class EventLogStore(context: Context, private val clock: () -> Long = System::currentTimeMillis) : EventSink {

    private val file = File(context.noBackupFilesDir, "events.log")
    private val log = BoundedEventLog(CAPACITY)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _entries = MutableStateFlow<List<EventEntry>>(emptyList())
    val entries: StateFlow<List<EventEntry>> = _entries.asStateFlow()

    init {
        synchronized(log) {
            try {
                if (file.exists()) file.readLines().mapNotNull(EventEntry::decode).forEach(log::add)
            } catch (_: java.io.IOException) {
                // Start with an empty log.
            }
            _entries.value = log.snapshot()
        }
    }

    override fun record(kind: EventKind, detail: String) {
        val snapshot = synchronized(log) {
            log.add(EventEntry.create(clock(), kind, detail))
            log.snapshot().also { _entries.value = it }
        }
        io.launch { write(snapshot) }
    }

    fun clear() {
        synchronized(log) {
            log.clear()
            _entries.value = emptyList()
        }
        io.launch { write(emptyList()) }
    }

    private fun write(snapshot: List<EventEntry>) {
        try {
            val tmp = File(file.parentFile, "events.log.tmp")
            tmp.writeText(snapshot.joinToString("\n") { it.encode() })
            tmp.renameTo(file)
        } catch (_: java.io.IOException) {
            // The in-memory log still has it.
        }
    }

    companion object {
        const val CAPACITY = 500
    }
}
