package com.audmist.core

import kotlin.coroutines.cancellation.CancellationException

private const val BLOCK = 16_384
private const val WAIT_MS = 20L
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
    val announced = source.totalFrames
    val builder = PeakData.Builder(source.format.channels, announced)
    val block = AudioBuffer(source.format, BLOCK)
    var shown = System.nanoTime()
    // The length may turn out shorter once a decoding ends
    fun end() = minOf(announced, source.totalFrames)
    while (builder.frames < end()) {
        if (isCancelled()) throw CancellationException("Peak extraction cancelled")
        if (source.readyFrames < minOf(builder.frames + BLOCK, source.totalFrames)) {
            Thread.sleep(WAIT_MS)
            continue
        }
        val result = source.read(builder.frames, block)
        if (result is Outcome.Failure) return result
        // Stops an endless loop if the file turns out shorter than it claimed
        if (block.frames == 0) return Outcome.Failure(AppError.CorruptedData())
        block.frames = minOf(block.frames.toLong(), announced - builder.frames).toInt()
        builder.add(block)
        onProgress(builder.frames.toFloat() / announced)
        if (onPartial != null && System.nanoTime() - shown >= partialEveryNanos) {
            onPartial(builder.snapshot())
            shown = System.nanoTime()
        }
    }
    return Outcome.Success(if (builder.frames == announced) builder.build() else builder.buildShorter())
}
