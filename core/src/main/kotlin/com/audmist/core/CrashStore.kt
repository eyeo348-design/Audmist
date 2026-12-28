package com.audmist.core

import java.io.File

/** Keeps the latest [keep] crash reports as text files inside [directory]. */
class CrashStore(
    private val directory: File,
    private val keep: Int = 10,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun save(report: String): Outcome<File> = outcomeOf {
        directory.mkdirs()
        val file = File(directory, "crash-${clock()}.txt")
        // Write to a temporary file first, so a half-written report never shows up
        val temp = File(directory, "${file.name}.tmp")
        temp.writeText(report)
        check(temp.renameTo(file)) { "Could not rename ${temp.name}" }
        all().drop(keep).forEach { it.delete() }
        file
    }

    /** Newest first. */
    fun all(): List<File> =
        directory.listFiles { file -> file.name.startsWith("crash-") && file.name.endsWith(".txt") }
            .orEmpty()
            .sortedByDescending { it.name.removePrefix("crash-").removeSuffix(".txt").toLongOrNull() ?: 0L }
}
