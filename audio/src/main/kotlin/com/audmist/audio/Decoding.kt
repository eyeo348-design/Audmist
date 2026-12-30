package com.audmist.audio

import com.audmist.audio.codec.MediaCodecDecoder
import com.audmist.audio.codec.Playable
import com.audmist.core.AudioSource
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import com.audmist.core.flatMap
import com.audmist.core.map
import java.io.File
import java.io.FileDescriptor

/**
 * Decodes a compressed file into [destination] (a WAV in the cache) and opens it.
 * Seeking in the result is sample-accurate. Slow: never call on the UI thread.
 */
internal fun decodeToWav(
    input: FileDescriptor,
    destination: File,
    isCancelled: () -> Boolean = { false },
    onProgress: (Float) -> Unit = {},
    onPlayable: ((AudioSource) -> Unit)? = null,
): Outcome<ImportedAudio> {
    val playable = onPlayable?.let { Playable(it) }
    return MediaCodecDecoder.decode(input, destination, isCancelled, onProgress, playable).flatMap { decoded ->
        // The one already handed out, when there is one: it may be playing
        val opened = playable?.source?.let { Outcome.Success(it) } ?: openWav(destination)
        opened.map {
            val cut = looksCut(decoded.declaredUs, it.totalFrames, it.format.sampleRate)
            ImportedAudio(it, wasDecoded = true, isIncomplete = cut, timings = decoded.timings)
        }
    }
}

/**
 * Whether clearly less audio came out than the file claims to hold. Some formats
 * only estimate their length, so small differences are ignored.
 */
internal fun looksCut(declaredUs: Long, frames: Long, sampleRate: Int): Boolean {
    if (declaredUs <= 0) return false
    val declared = declaredUs / 1_000_000.0
    val missing = declared - frames.toDouble() / sampleRate
    return missing > 0.2 && missing > declared * 0.1
}
