package com.audmist.audio

import com.audmist.audio.codec.MediaCodecDecoder
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import com.audmist.core.flatMap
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
): Outcome<AudioSource> =
    MediaCodecDecoder.decode(input, destination, isCancelled, onProgress)
        .flatMap { openWav(destination) }
