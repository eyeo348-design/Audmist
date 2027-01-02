package com.audmist.app

import android.content.Context
import com.audmist.core.AppLog
import com.audmist.core.AudioFormat
import com.audmist.core.RecordJournal
import java.io.File
import java.io.IOException

/**
 * The recordings and what is noted beside each. [journal] is of those under way,
 * or cut off and not decided about; [kept] holds where finished ones were
 * paused, so that the markers are there whenever one is opened.
 */
class RecordingFiles(context: Context) {
    val folder = File(context.filesDir, "recordings")
    val journal = RecordJournal(File(context.filesDir, "recording-journal"))
    private val kept = RecordJournal(File(context.filesDir, "recording-marks"))
    private val memos = File(context.filesDir, "recording-memos")

    private fun memoFile(recording: String) = File(memos, "$recording.txt")

    /** What the user wrote about [file]; empty when nothing. */
    fun memo(file: File): String = try {
        memoFile(file.name).takeIf { it.isFile }?.readText().orEmpty()
    } catch (e: IOException) {
        AppLog.e("Record", "Could not read a memo", e)
        ""
    }

    /** False when it could not be written; the one from before is then still there. */
    fun setMemo(file: File, text: String): Boolean = try {
        val note = memoFile(file.name)
        if (text.isBlank()) {
            note.delete() || !note.exists()
        } else {
            memos.mkdirs()
            // Written whole beside it first: never half a memo
            val next = File(memos, "${file.name}.new")
            next.writeText(text.trim())
            next.renameTo(note)
        }
    } catch (e: IOException) {
        AppLog.e("Record", "Could not write a memo", e)
        false
    }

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
        memoFile(file.name).delete()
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
        // Whatever was left under the new name belonged to another
        memoFile(target.name).delete()
        memoFile(file.name).renameTo(memoFile(target.name))
        return target
    }
}
