package com.audmist.core

import kotlin.coroutines.cancellation.CancellationException

private const val BLOCK = 16_384
private const val PARTIAL_NANOS = 300_000_000L

/**
 * Reads the whole of [source] once. Slow for long files: never call on the UI
 * thread. [onPartial] gets what is known so far every [partialEveryNanos].
 */
fun extractPeaks(
    source: AudioSource,
    isCancelled: () -> Boolean = { false },
    onProgress: (Float) -> Unit = {},
    partialEveryNanos: Long = PARTIAL_NANOS,
    onPartial: ((PeakData) -> Unit)? = null,
): Outcome<PeakData> {
    val builder = PeakData.Builder(source.format.channels, source.totalFrames)
    val block = AudioBuffer(source.format, BLOCK)
    var shown = System.nanoTime()
    while (builder.frames < source.totalFrames) {
        if (isCancelled()) throw CancellationException("Peak extraction cancelled")
        val result = source.read(builder.frames, block)
        if (result is Outcome.Failure) return result
        // Stops an endless loop if the file turns out shorter than it claimed
        if (block.frames == 0) return Outcome.Failure(AppError.CorruptedData())
        builder.add(block)
        onProgress(builder.frames.toFloat() / source.totalFrames)
        if (onPartial != null && System.nanoTime() - shown >= partialEveryNanos) {
            onPartial(builder.snapshot())
            shown = System.nanoTime()
        }
    }
    return Outcome.Success(builder.build())
}
