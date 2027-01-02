package com.audmist.core

import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Writes to [sink] on a thread of its own, piece by piece, so that a phone
 * whose storage stalls for a moment does not make the microphone lose sound:
 * the pieces wait in memory, as the ring buffer of Audacity holds them.
 *
 * [write], [sync] and [finish] belong to one thread. At most [blocks] pieces
 * wait; beyond that [write] waits too, rather than fill the memory.
 */
class BehindSink(
    private val sink: RecordSink,
    private val channels: Int,
    private val blocks: Int = 500,
) : RecordSink {
    private sealed interface Job {
        class Piece(val samples: FloatArray, val count: Int) : Job
        object Sync : Job
        object End : Job
    }

    private val jobs = LinkedBlockingQueue<Job>()

    /** Arrays that were written, to be filled again: nothing new for the collector. */
    private val spare = LinkedBlockingQueue<FloatArray>()
    private var made = 0

    @Volatile
    private var failure: Exception? = null

    @Volatile
    private var taken = 0L

    @Volatile
    private var written = 0L

    /** Frames that are on the disk as a whole file: what a killed app would still have. */
    @Volatile
    var securedFrames = 0L
        private set

    /** Frames waiting in memory to be written. */
    val waitingFrames get() = (taken - written) / channels

    private var ended = false

    private val writer = thread(name = "record-write") {
        while (true) {
            when (val job = jobs.take()) {
                is Job.Piece -> {
                    attempt { sink.write(job.samples, job.count) }
                    written += job.count
                    spare.put(job.samples)
                }
                Job.Sync -> if (attempt { sink.sync() }) securedFrames = written / channels
                Job.End -> {
                    if (attempt { sink.finish() }) securedFrames = written / channels
                    return@thread
                }
            }
        }
    }

    /** After a first failure nothing more is tried; the pieces are still taken, so no one waits for ever. */
    private fun attempt(work: () -> Unit): Boolean {
        if (failure != null) return false
        return try {
            work()
            true
        } catch (e: Exception) {
            failure = e
            false
        }
    }

    override fun write(samples: FloatArray, count: Int) {
        failure?.let { throw it }
        var piece = spare.poll()
        if (piece == null && made >= blocks) piece = spare.take()
        if (piece == null || piece.size < count) {
            piece = FloatArray(count)
            made++
        }
        samples.copyInto(piece, endIndex = count)
        taken += count
        jobs.put(Job.Piece(piece, count))
    }

    override fun sync() = jobs.put(Job.Sync)

    /** Waits until everything is written. */
    override fun finish() {
        end()
        failure?.let { throw it }
    }

    override fun close() {
        end()
        sink.close()
    }

    private fun end() {
        if (ended) return
        ended = true
        jobs.put(Job.End)
        writer.join()
    }
}
