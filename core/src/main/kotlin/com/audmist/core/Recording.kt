package com.audmist.core

import kotlin.math.abs

/** Where recorded sound comes from: the microphone, or a stand-in for tests. */
interface RecordInput : AutoCloseable {
    val format: AudioFormat

    fun start()

    /** Fills [target] with interleaved samples and waits for them. Negative means the input failed. */
    fun read(target: FloatArray): Int
}

/** Where recorded sound goes. */
interface RecordSink : AutoCloseable {
    fun write(samples: FloatArray, count: Int)

    /** Makes what was written so far a whole file, should the app be killed. */
    fun sync()

    fun finish()
}

/** How a recording ended. What was recorded is kept also after a [failure]. */
data class RecordResult(val frames: Long, val failure: AppError? = null)

/** A 16-bit input never reaches 1.0: this near the top it has clipped. */
const val CLIP_LEVEL = 0.999f

private const val LEAST_FREE_BYTES = 50L * 1024 * 1024
private const val SILENT_AFTER_SECONDS = 2

/**
 * Moves sound from [input] to [sink] until told to stop. [run] belongs on a
 * thread of its own; the rest may be called from any other.
 *
 * While paused the input is still read and thrown away, so that resuming does
 * not start with sound from before.
 */
class Recorder(
    private val input: RecordInput,
    private val sink: RecordSink,
    private val freeBytes: () -> Long,
) {
    val format = input.format

    @Volatile
    var paused = false

    @Volatile
    private var stopping = false

    @Volatile
    var frames = 0L
        private set

    /** Nothing but zeros for a while: the system or another app holds the microphone. */
    @Volatile
    var silent = false
        private set

    @Volatile
    var clipped = false
        private set

    private val peaks = FloatArray(format.channels)

    /** The loudest of each channel since this was last asked, for the meter. */
    fun takePeaks(): FloatArray = synchronized(peaks) { peaks.copyOf().also { peaks.fill(0f) } }

    fun stop() {
        stopping = true
    }

    /** Records until [stop] or a failure, then closes both ends. */
    fun run(): RecordResult {
        // 20 ms: the meter moves smoothly and a stop is obeyed at once
        val block = FloatArray(format.sampleRate / 50 * format.channels)
        var failure: AppError? = null
        var unsynced = 0
        var zeros = 0L
        try {
            input.start()
            while (!stopping) {
                val count = input.read(block)
                if (count < 0) {
                    failure = AppError.Io(java.io.IOException("Microphone error $count"))
                    break
                }
                var loud = 0f
                synchronized(peaks) {
                    for (i in 0 until count) {
                        val level = abs(block[i])
                        val channel = i % format.channels
                        if (level > peaks[channel]) peaks[channel] = level
                        if (level > loud) loud = level
                    }
                }
                val read = count / format.channels
                zeros = if (loud == 0f) zeros + read else 0
                silent = zeros >= SILENT_AFTER_SECONDS * format.sampleRate
                if (paused || count == 0) continue
                if (loud >= CLIP_LEVEL) clipped = true
                sink.write(block, count)
                frames += read
                unsynced += read
                if (unsynced >= format.sampleRate) {
                    unsynced = 0
                    sink.sync()
                    if (freeBytes() < LEAST_FREE_BYTES) {
                        failure = AppError.NoSpaceLeft()
                        break
                    }
                }
            }
        } catch (e: Exception) {
            failure = e.toAppError()
        }
        try {
            sink.finish()
        } catch (e: Exception) {
            if (failure == null) failure = e.toAppError()
        }
        try {
            input.close()
            sink.close()
        } catch (e: Exception) {
            AppLog.e("Record", "Closing failed", e)
        }
        return RecordResult(frames, failure)
    }
}
