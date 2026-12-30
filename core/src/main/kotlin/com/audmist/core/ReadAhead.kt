package com.audmist.core

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val WAIT_MS = 10L

/**
 * Reads a source on its own thread, a few blocks ahead of the player, so that a
 * slow read does not leave a gap. The blocks are reused: memory stays the same
 * however long the sound is (Audacity plays through a ring buffer like this).
 *
 * Reads from [from] up to [end], then stops, or goes back to [loopStart] when
 * given. The source belongs to the reader until [close] returns.
 */
internal class ReadAhead(
    private val source: AudioSource,
    private val from: Long,
    private val end: Long,
    private val loopStart: Long?,
    blocks: Int,
    blockFrames: Int,
) : AutoCloseable {
    /** A full block, a failure, or neither at the end. */
    class Item(val block: AudioBuffer? = null, val error: AppError? = null)

    private val free = ArrayBlockingQueue<AudioBuffer>(blocks)
    private val ready = ArrayBlockingQueue<Item>(blocks + 1)

    @Volatile
    private var closed = false

    private val worker: Thread

    init {
        repeat(blocks) { free.add(AudioBuffer(source.format, blockFrames)) }
        // Ahead of a decoding or a summary running beside it
        worker = thread(name = "read-ahead", priority = Thread.MAX_PRIORITY) { fill() }
    }

    /** Waits for the next item. Null once [isStopped]. */
    fun next(isStopped: () -> Boolean): Item? {
        while (!isStopped()) {
            val item = ready.poll(WAIT_MS, TimeUnit.MILLISECONDS) ?: continue
            return item.takeUnless { isStopped() }
        }
        return null
    }

    /** Hands a used block back to be filled again. */
    fun recycle(block: AudioBuffer) {
        free.add(block)
    }

    // Waits by polling, never by interrupting: interrupting a thread that is
    // reading a file closes the file for good
    private fun fill() {
        var next = from
        while (!closed) {
            val block = free.poll(WAIT_MS, TimeUnit.MILLISECONDS) ?: continue
            if (next >= minOf(end, source.totalFrames)) next = loopStart ?: break
            // Caught up with a decoding still under way: wait for it
            while (!closed && source.readyFrames < minOf(next + block.capacity, source.totalFrames)) {
                Thread.sleep(WAIT_MS)
            }
            if (closed) break
            // The length was only an estimate, and the sound ended sooner
            if (next >= source.totalFrames) next = loopStart ?: break
            val result = outcomeOf { source.read(next, block) }.flatMap { it }
            val error = (result as? Outcome.Failure)?.error
                ?: if (block.frames == 0) AppError.CorruptedData() else null
            if (error != null) {
                ready.add(Item(error = error))
                return
            }
            block.frames = minOf(block.frames.toLong(), end - next).coerceAtLeast(0).toInt()
            next += block.frames
            ready.add(Item(block))
        }
        if (!closed) ready.add(Item())
    }

    override fun close() {
        closed = true
        worker.join()
    }
}
