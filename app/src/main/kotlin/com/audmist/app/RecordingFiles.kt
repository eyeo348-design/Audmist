package com.audmist.app

import android.content.Context
import com.audmist.core.AudioFormat
import com.audmist.core.RecordJournal
import java.io.File

/**
 * The recordings and what is noted beside each. [journal] is of those under way,
 * or cut off and not decided about; [kept] holds where finished ones were
 * paused, so that the markers are there whenever one is opened.
 */
class RecordingFiles(context: Context) {
    val folder = File(context.filesDir, "recordings")
    val journal = RecordJournal(File(context.filesDir, "recording-journal"))
    private val kept = RecordJournal(File(context.filesDir, "recording-marks"))

    /** All but the one being written, newest first. */
    fun all(): List<File> = folder.listFiles().orEmpty()
        .filter { it != RecordingSession.take?.file }
        .sortedByDescending { it.lastModified() }

    fun marks(file: File): List<Long> = (kept.read(file.name) ?: journal.read(file.name))?.marks.orEmpty()

    fun keep(name: String, format: AudioFormat, marks: List<Long>) {
        if (marks.isEmpty()) return
        kept.begin(name, format)
        for (mark in marks) kept.mark(name, mark)
    }

    /** One that was cut off has been seen to: its note is not asked about again. */
    fun settle(file: File) {
        val entry = journal.read(file.name) ?: return
        entry.format?.let { keep(file.name, it, entry.marks) }
        journal.done(file.name)
    }

    fun delete(file: File): Boolean {
        if (!file.delete() && file.exists()) return false
        journal.done(file.name)
        kept.done(file.name)
        return true
    }

    /** Null when [name] is taken or the phone refuses. */
    fun rename(file: File, name: String): File? {
        val target = File(folder, "$name.wav")
        if (target.exists()) return null
        settle(file)
        val entry = kept.read(file.name)
        if (!file.renameTo(target)) return null
        entry?.format?.let { keep(target.name, it, entry.marks) }
        kept.done(file.name)
        return target
    }
}
