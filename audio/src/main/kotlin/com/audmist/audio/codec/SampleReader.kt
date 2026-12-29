package com.audmist.audio.codec

import android.media.MediaExtractor
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import kotlin.concurrent.thread

private const val BUFFERS = 32
private const val SMALLEST_BUFFER = 128 * 1024
private const val TIMED = 32 // ask for the time once in this many samples

/** One compressed sample. A negative [size] is the end of the track. */
internal class Sample(val data: ByteBuffer, val size: Int, val timeUs: Long, val error: Exception? = null)

/**
 * Pulls samples from the file on its own thread, so reading and decoding happen
 * at the same time. Every call to the extractor crosses into another Android
 * process, so it is asked for as little as possible.
 *
 * The extractor belongs to this reader until [close] returns.
 */
internal class SampleReader(private val extractor: MediaExtractor, maxSampleSize: Int) : AutoCloseable {
    private val free = ArrayBlockingQueue<ByteBuffer>(BUFFERS)
    private val ready = ArrayBlockingQueue<Sample>(BUFFERS)

    /** Time spent inside the extractor. Read it after [close]. */
    var readNanos = 0L
        private set

    private val worker: Thread

    init {
        repeat(BUFFERS) { free.add(ByteBuffer.allocateDirect(maxOf(maxSampleSize, SMALLEST_BUFFER))) }
        worker = thread(name = "sample-reader") { run() }
    }

    /** The next sample if one has arrived, without removing it. */
    fun peek(): Sample? = ready.peek()

    /** Removes the sample [peek] returned. Its buffer may be overwritten afterwards. */
    fun recycle(sample: Sample) {
        ready.remove()
        free.add(sample.data)
    }

    private fun run() {
        var count = 0L
        var time = 0L
        var knownTime = 0L
        var step = 0L
        try {
            while (true) {
                val buffer = free.take()
                val started = System.nanoTime()
                val size = try {
                    extractor.readSampleData(buffer, 0)
                } catch (e: Exception) {
                    ready.put(Sample(buffer, -1, 0, e))
                    return
                }
                if (size >= 0) {
                    // Times between the asked ones are estimated: they only drive progress
                    if (count <= TIMED || count % TIMED == 0L) {
                        val actual = extractor.sampleTime
                        if (count > 0) step = (actual - knownTime) / if (count <= TIMED) 1 else TIMED
                        knownTime = actual
                        time = maxOf(actual, time)
                    } else {
                        time += step
                    }
                    count++
                    extractor.advance()
                }
                readNanos += System.nanoTime() - started
                ready.put(Sample(buffer, size, time))
                if (size < 0) return
            }
        } catch (e: InterruptedException) {
            // Closed before the end of the file
        }
    }

    override fun close() {
        worker.interrupt()
        worker.join()
    }
}
