package com.audmist.core

import java.io.Closeable

/**
 * Somewhere sound can be played: the speaker, or a fake in tests.
 *
 * One thread feeds it with [write], [finish] and [close]. [pause], [resume] and
 * [stop] may be called from any thread.
 */
interface AudioOutput : Closeable {
    val format: AudioFormat

    /** Frames actually heard so far, which trails what was written. */
    val playedFrames: Long

    /** Waits for room, also while paused. Returns early once stopped. */
    fun write(buffer: AudioBuffer): Outcome<Unit>

    /** Waits until everything written has been heard. */
    fun finish()

    fun pause()
    fun resume()

    /** Silences at once, for good. */
    fun stop()
}

private const val BLOCK = 2048

/**
 * Plays [source] from [from] until its end or until [isStopped]. [onProgress]
 * gets the position being heard and the loudest sample of the block just sent,
 * for a level meter. Blocks the whole time: run it on its own thread.
 */
fun play(
    source: AudioSource,
    output: AudioOutput,
    from: Long = 0,
    isStopped: () -> Boolean = { false },
    onProgress: (position: Long, peak: Float) -> Unit = { _, _ -> },
): Outcome<Unit> {
    val block = AudioBuffer(source.format, BLOCK)
    var next = from.coerceIn(0, source.totalFrames)
    val start = next
    fun heard() = (start + output.playedFrames).coerceAtMost(source.totalFrames)

    while (next < source.totalFrames && !isStopped()) {
        val read = source.read(next, block)
        if (read is Outcome.Failure) return read
        if (block.frames == 0) return Outcome.Failure(AppError.CorruptedData())
        next += block.frames

        val written = output.write(block)
        if (written is Outcome.Failure) return written

        var peak = 0f
        for (c in 0 until source.format.channels) peak = maxOf(peak, block.peak(c))
        onProgress(heard(), peak)
    }
    if (!isStopped()) {
        output.finish()
        if (!isStopped()) onProgress(heard(), 0f)
    }
    return Outcome.Success(Unit)
}
