package com.audmist.core

/** Text shown on the crash screen. Very long reports keep their start and end. */
fun crashReport(
    header: String,
    thread: String,
    error: Throwable,
    recent: List<LogEntry>,
    maxChars: Int = 100_000,
): String {
    val report = buildString {
        appendLine(header)
        appendLine("Thread: $thread")
        appendLine()
        appendLine(error.stackTraceToString())
        if (recent.isNotEmpty()) {
            appendLine("--- Last events ---")
            recent.takeLast(50).forEach { appendLine(it.format()) }
        }
    }
    if (report.length <= maxChars) return report
    // "Caused by" sits near the end of the trace, so keep both ends
    val half = maxChars / 2
    return report.take(half) + "\n... (trimmed) ...\n" + report.takeLast(half)
}
