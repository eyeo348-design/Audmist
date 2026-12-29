package com.audmist.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.TimeZone

private const val PROJECT = "project.json"
private const val BACKUP = "project.json.bak"
private const val HISTORY = "history"

private const val SPACING_MS = 10 * 60_000L // between automatic revisions
private const val DAY_MS = 24 * 60 * 60_000L
private const val RECENT = 20 // automatic revisions always kept
private const val DAYS = 30 // older than those: the last one of each day, this long

/** An earlier state of a project. A revision with a [name] was saved by the user. */
data class Revision(val time: Long, val name: String?)

/**
 * The files of one project: the current state, a backup of the one before, and
 * a history to go back to. Revisions hold the description only, a few kilobytes
 * each. They share the audio in media/, which must not be deleted while any of
 * them uses it.
 *
 * Reads and writes files: never call on the UI thread. One thread at a time.
 */
class ProjectStore(
    private val folder: File,
    private val appVersion: String? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: TimeZone = TimeZone.getDefault(),
) {
    private val current = File(folder, PROJECT)
    private val backup = File(folder, BACKUP)
    private val history = File(folder, HISTORY)

    /** The saved project, or the backup when the current file is damaged or gone. */
    fun load(): Outcome<LoadedProject> {
        val result = read(current)
        if (result is Outcome.Success || result.isNewer()) return result
        val older = read(backup)
        return if (older is Outcome.Success) older else result
    }

    /**
     * Saves safely: a cut at any moment leaves a good file. Now and then the
     * state being replaced is kept in the history, always including the last
     * one of each day.
     */
    fun save(project: Project): Outcome<Unit> {
        val old = read(current)
        // Made by a version this one would misread: never write over it
        if (old.isNewer()) return Outcome.Failure(AppError.NewerVersion())
        return outcomeOf {
            val text = ProjectJson.write(project, appVersion)
            if (old is Outcome.Success) {
                if (current.readText() == text) return Outcome.Success(Unit)
                // A file of an older format is always kept before it is replaced
                if (old.value.upgradedFrom != null || isWorthKeeping()) keepCurrent()
                copy(current, backup)
            }
            write(current, text)
            prune()
        }
    }

    /** Keeps the saved state under a name. Named revisions are never removed by the app. */
    fun saveRevision(name: String): Outcome<Unit> = outcomeOf {
        val file = keepCurrent()
        File(history, "${file.nameWithoutExtension}.name").writeText(name)
    }

    /** Newest first. */
    fun revisions(): List<Revision> = times().sortedDescending().map { time ->
        Revision(time, File(history, "$time.name").takeIf { it.isFile }?.readText())
    }

    fun preview(revision: Revision): Outcome<LoadedProject> = read(file(revision.time))

    /** Makes a revision the current state. What it replaces goes into the history first. */
    fun restore(revision: Revision): Outcome<LoadedProject> {
        val result = preview(revision)
        if (result !is Outcome.Success) return result
        if (read(current).isNewer()) return Outcome.Failure(AppError.NewerVersion())
        return outcomeOf {
            val text = file(revision.time).readText()
            if (read(current) is Outcome.Success) {
                keepCurrent()
                copy(current, backup)
            }
            write(current, text)
            result.value
        }
    }

    private fun isWorthKeeping(): Boolean {
        val saved = current.lastModified()
        val newest = times().maxOrNull() ?: return true
        return saved - newest >= SPACING_MS || day(saved) != day(clock())
    }

    /** Copies the current file into the history, dated when it was saved. */
    private fun keepCurrent(): File {
        if (!current.isFile) throw IOException("Nothing saved yet")
        history.mkdirs()
        var time = current.lastModified()
        val text = current.readText()
        // The same state is already there
        if (file(time).isFile && file(time).readText() == text) return file(time)
        while (file(time).exists()) time++
        write(file(time), text)
        return file(time)
    }

    private fun prune() {
        val automatic = times().filterNot { File(history, "$it.name").exists() }.sortedDescending()
        val oldestDay = day(clock()) - DAYS
        val daysKept = automatic.take(RECENT).map { day(it) }.toMutableSet()
        for (time in automatic.drop(RECENT)) {
            val day = day(time)
            if (day < oldestDay || !daysKept.add(day)) file(time).delete()
        }
    }

    private fun times(): List<Long> = history.listFiles().orEmpty()
        .filter { it.extension == "json" }
        .mapNotNull { it.nameWithoutExtension.toLongOrNull() }

    private fun file(time: Long) = File(history, "$time.json")

    private fun day(time: Long): Long = (time + zone.getOffset(time)) / DAY_MS

    private fun read(file: File): Outcome<LoadedProject> =
        outcomeOf { file.readText() }.flatMap { ProjectJson.read(it) }

    private fun Outcome<LoadedProject>.isNewer() = this is Outcome.Failure && error is AppError.NewerVersion

    private fun copy(from: File, to: File) = write(to, from.readText())

    /** Writes beside the file and swaps, after forcing the bytes to storage. */
    private fun write(file: File, text: String) {
        folder.mkdirs()
        val temp = File(file.path + ".tmp")
        FileOutputStream(temp).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
        if (!temp.renameTo(file)) throw IOException("Could not replace ${file.name}")
        file.setLastModified(clock())
    }
}
