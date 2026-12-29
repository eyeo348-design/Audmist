package com.audmist.audio

import com.audmist.core.AppError
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import com.audmist.core.PeakData
import kotlin.coroutines.cancellation.CancellationException

private const val BLOCK = 16_384

/** Reads the whole of [source] once. Slow for long files: never call on the UI thread. */
fun extractPeaks(
    source: AudioSource,
    isCancelled: () -> Boolean = { false },
    onProgress: (Float) -> Unit = {},
): Outcome<PeakData> {
    val builder = PeakData.Builder(source.format.channels, source.totalFrames)
    val block = AudioBuffer(source.format, BLOCK)
    while (builder.frames < source.totalFrames) {
        if (isCancelled()) throw CancellationException("Peak extraction cancelled")
        val result = source.read(builder.frames, block)
        if (result is Outcome.Failure) return result
        // Stops an endless loop if the file turns out shorter than it claimed
        if (block.frames == 0) return Outcome.Failure(AppError.CorruptedData())
        builder.add(block)
        onProgress(builder.frames.toFloat() / source.totalFrames)
    }
    return Outcome.Success(builder.build())
}
