package com.audmist.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.audmist.core.AppLog
import com.audmist.core.BehindSink
import com.audmist.core.BitDepth
import com.audmist.core.RecordInput
import com.audmist.core.RecordResult
import com.audmist.core.Recorder
import java.io.File
import kotlin.concurrent.thread

/**
 * The recording under way. It belongs to the process, not to a screen: it goes on
 * when the screen is left or thrown away, and [RecordingService] keeps the
 * process alive for it. Everything but the recording itself is on the main thread.
 */
object RecordingSession {
    class Take(val file: File, val recorder: Recorder, val disk: BehindSink, val depth: BitDepth, val input: RecordInput? = null) {
        internal lateinit var worker: Thread
    }

    class Ended(val take: Take, val result: RecordResult)

    /** Null while nothing is being recorded. */
    var take: Take? = null
        private set

    /** The last one to end, for a screen made after it did. */
    var ended: Ended? = null

    /** Told when a recording ends, by itself or not. */
    var listener: ((Ended) -> Unit)? = null

    /** The service is in front: the app may be left without the recording being lost. */
    var protected = false

    private val main = Handler(Looper.getMainLooper())
    private var files: RecordingFiles? = null

    fun start(context: Context, next: Take) {
        check(take == null)
        val journal = RecordingFiles(context).also { files = it }.journal
        journal.begin(next.file.name, next.recorder.format)
        next.recorder.onJoin = { journal.mark(next.file.name, it) }
        take = next
        ended = null
        next.worker = thread(name = "record") {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val result = next.recorder.run()
            main.post { finish(next, result) }
        }
        try {
            context.startForegroundService(Intent(context, RecordingService::class.java))
        } catch (e: IllegalStateException) {
            AppLog.e("Record", "No service: leaving the app will end the recording", e)
        } catch (e: SecurityException) {
            AppLog.e("Record", "No service: leaving the app will end the recording", e)
        }
    }

    fun togglePause() {
        val recorder = take?.recorder ?: return
        recorder.paused = !recorder.paused
    }

    fun stop() {
        take?.recorder?.stop()
    }

    private fun finish(done: Take, result: RecordResult) {
        if (take !== done) return
        take = null
        // It ended as it should: nothing to get back
        files?.let {
            if (result.frames == 0L) {
                it.delete(done.file)
            } else {
                it.keep(done.file.name, done.recorder.format, result.pauses)
                it.journal.done(done.file.name)
            }
        }
        val last = Ended(done, result)
        ended = last
        AppLog.i("Record", "Recorded ${result.frames} frames")
        result.failure?.let { AppLog.e("Record", "Ended early", it.cause) }
        listener?.invoke(last)
    }
}
