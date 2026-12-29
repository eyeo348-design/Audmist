package com.audmist.audio

import com.audmist.audio.codec.WavSource
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import com.audmist.core.flatMap
import com.audmist.core.outcomeOf
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel

/** Opens a WAV file. Close the returned source when done. */
internal fun openWav(file: File): Outcome<AudioSource> =
    outcomeOf { FileInputStream(file).channel }.flatMap { openWav(it) }

/** Takes ownership of [channel]. */
internal fun openWav(channel: FileChannel): Outcome<AudioSource> = WavSource.open(channel)
