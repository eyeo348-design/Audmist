package com.audmist.core

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

data class LogEntry(
    val timeMillis: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val stackTrace: String? = null,
)

/** Thread-safe buffer that keeps only the latest [capacity] events. */
class LogBuffer(
    private val capacity: Int = 500,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val entries = ArrayDeque<LogEntry>()

    fun add(level: LogLevel, tag: String, message: String, error: Throwable? = null) {
        val entry = LogEntry(clock(), level, tag, message, error?.stackTraceToString())
        synchronized(entries) {
            if (entries.size == capacity) entries.removeFirst()
            entries.addLast(entry)
        }
    }

    /** A copy, oldest first. */
    fun snapshot(): List<LogEntry> = synchronized(entries) { entries.toList() }

    fun clear() = synchronized(entries) { entries.clear() }
}

/** The buffer shared by the whole app. */
object AppLog {
    val buffer = LogBuffer()

    fun d(tag: String, message: String) = buffer.add(LogLevel.DEBUG, tag, message)
    fun i(tag: String, message: String) = buffer.add(LogLevel.INFO, tag, message)
    fun w(tag: String, message: String, error: Throwable? = null) =
        buffer.add(LogLevel.WARN, tag, message, error)
    fun e(tag: String, message: String, error: Throwable? = null) =
        buffer.add(LogLevel.ERROR, tag, message, error)
}
