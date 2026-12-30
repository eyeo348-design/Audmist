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
private const val AHEAD = 8 // blocks read before they are needed, about a third of a second

/**
 * The exact position being heard once [played] frames have left the output, when
 * playing began at [from]. [loop] is the stretch being repeated, if any.
 */
fun positionAfter(played: Long, from: Long, loop: FrameRange?, totalFrames: Long): Long {
    if (loop == null || loop.isEmpty || from >= loop.end) return (from + played).coerceAtMost(totalFrames)
    val first = loop.end - from
    return if (played < first) from + played else loop.start + (played - first) % loop.length
}

/**
 * Plays [source] from [from] until its end or until [isStopped]. With a [loop]
 * it goes round that stretch without a gap until stopped, unless [from] is
 * already past it. [onProgress] gets the position being heard and the loudest
 * sample of the block just sent, for a level meter. Blocks the whole time: run
 * it on its own thread.
 */
fun play(
    source: AudioSource,
    output: AudioOutput,
    from: Long = 0,
    loop: FrameRange? = null,
    isStopped: () -> Boolean = { false },
    onProgress: (position: Long, peak: Float) -> Unit = { _, _ -> },
): Outcome<Unit> {
    val total = source.totalFrames
    val start = from.coerceIn(0, total)
    val around = loop?.clampedTo(total)?.takeUnless { it.isEmpty || start >= it.end }
    val end = around?.end ?: total

    fun heard() = positionAfter(output.playedFrames, start, around, total)

    ReadAhead(source, start, end, around?.start, AHEAD, BLOCK).use { reader ->
        while (true) {
            // Null when stopped: whatever was read ahead is simply dropped
            val item = reader.next(isStopped) ?: break
            item.error?.let { return Outcome.Failure(it) }
            val block = item.block ?: break

            val written = output.write(block)
            if (written is Outcome.Failure) return written

            var peak = 0f
            for (c in 0 until source.format.channels) peak = maxOf(peak, block.peak(c))
            onProgress(heard(), peak)
            reader.recycle(block)
        }
    }
    if (!isStopped()) {
        output.finish()
        if (!isStopped()) onProgress(heard(), 0f)
    }
    return Outcome.Success(Unit)
}
