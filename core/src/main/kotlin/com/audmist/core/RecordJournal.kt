package com.audmist.core

import java.io.File
import java.io.IOException

/**
 * A note beside each recording under way: its shape and where it was paused.
 * It is taken away when the recording ends as it should, so one that is found
 * later belongs to a recording the app died in the middle of, as the autosave
 * of Audacity tells. Kept in a folder of its own, away from the recordings.
 *
 * Losing a note must never lose a recording: a failure to write one is only logged.
 */
class RecordJournal(private val folder: File) {
    class Entry(val format: AudioFormat?, val marks: List<Long>)

    private fun note(name: String) = File(folder, "$name.note")

    fun begin(name: String, format: AudioFormat) = attempt {
        folder.mkdirs()
        note(name).writeText("${format.sampleRate} ${format.channels}\n")
    }

    fun mark(name: String, frame: Long) = attempt { note(name).appendText("$frame\n") }

    fun done(name: String) {
        note(name).delete()
    }

    /** Null when there is no note: the recording ended as it should, or was decided about. */
    fun read(name: String): Entry? {
        val file = note(name)
        if (!file.isFile) return null
        // A line cut off in the middle has no end of line, and is not believed
        val lines = try {
            file.readText().split('\n').dropLast(1)
        } catch (e: IOException) {
            emptyList()
        }
        val shape = lines.firstOrNull()?.split(' ')?.mapNotNull { it.toIntOrNull() }
        val format = shape?.takeIf { it.size == 2 && it[0] > 0 && it[1] > 0 }?.let { AudioFormat(it[0], it[1]) }
        return Entry(format, lines.drop(1).mapNotNull { it.toLongOrNull() })
    }

    private inline fun attempt(work: () -> Unit) {
        try {
            work()
        } catch (e: IOException) {
            AppLog.e("Record", "Could not write the note of a recording", e)
        }
    }
}
