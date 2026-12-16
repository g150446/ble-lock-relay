package io.github.blelockrelay.relay.core

/** Kinds of record. The detail of each is built only from enum names and numbers, never from key material. */
enum class EventKind {
    RELAY_STARTED,
    RELAY_STOPPED,
    BLUETOOTH_ON,
    BLUETOOTH_OFF,
    SCAN_STARTED,
    SCAN_FAILED,
    SCAN_RESTARTED,
    CONNECTING,
    CONNECT_FAILED,
    LOGGED_IN,
    DISCONNECTED,
    CONNECTION_STUCK,
    UNEXPECTED_STATE,
    LOCK_STATE,
    COMMAND_SENT,
    COMMAND_RESULT,
    KEY_IMPORTED,
    KEY_REJECTED,
    KEY_DELETED,
    KEY_LOAD_FAILED,
    UNLOCK_SETTING,
    PERMISSION_MISSING,
    SERVICE_ERROR,
    SERVER_LISTENING,
    SERVER_STOPPED,
    SERVER_FAILED,
    PAIRING_STARTED,
    PAIRED,
    PAIRING_REJECTED,
    CONTROLLER_REVOKED,
    REMOTE_COMMAND,
    REQUEST_REJECTED,
}

data class EventEntry(val timeMillis: Long, val kind: EventKind, val detail: String) {
    /** One line for the log file: time, kind, detail separated by tabs. */
    fun encode(): String = "$timeMillis\t${kind.name}\t$detail"

    companion object {
        const val MAX_DETAIL_LENGTH = 120

        fun create(timeMillis: Long, kind: EventKind, detail: String): EventEntry =
            EventEntry(timeMillis, kind, sanitizeDetail(detail))

        fun decode(line: String): EventEntry? {
            val parts = line.split('\t', limit = 3)
            if (parts.size < 2) return null
            val time = parts[0].toLongOrNull() ?: return null
            val kind = EventKind.entries.firstOrNull { it.name == parts[1] } ?: return null
            return EventEntry(time, kind, sanitizeDetail(parts.getOrElse(2) { "" }))
        }

        /** Keeps one line, printable, short. */
        fun sanitizeDetail(detail: String): String =
            detail.map { if (it.isISOControl()) ' ' else it }.joinToString("").take(MAX_DETAIL_LENGTH)
    }
}

/** A log that keeps only the newest [capacity] entries. Not thread-safe: guard it from outside. */
class BoundedEventLog(val capacity: Int) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val entries = ArrayDeque<EventEntry>()

    val size: Int get() = entries.size

    fun add(entry: EventEntry) {
        entries.addLast(entry)
        while (entries.size > capacity) entries.removeFirst()
    }

    /** Oldest first. */
    fun snapshot(): List<EventEntry> = entries.toList()

    fun clear() = entries.clear()
}

/** Where components write records. Pass only enum names and numbers as [detail]. */
fun interface EventSink {
    fun record(kind: EventKind, detail: String)
}

/** Text of an error that is safe to record: short, plain characters only. Anything else becomes "error". */
fun safeErrorText(error: Throwable?): String {
    val text = error?.message ?: return "error"
    val plain = text.length <= 40 && text.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == ' ' || it == '-' || it == '_' }
    // A long hex-looking run could be key material or an identifier.
    return if (plain && !LONG_HEX_RUN.containsMatchIn(text)) text else "error"
}

private val LONG_HEX_RUN = Regex("[0-9A-Fa-f]{8,}")
