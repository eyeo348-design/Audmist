package com.audmist.audio.codec

import com.audmist.core.AudioSource
import com.audmist.core.Growth
import com.audmist.core.Outcome
import java.io.File
import java.io.FileInputStream

/**
 * Hands out a file for playing while it is still being decoded into it, once
 * the first second is there.
 */
internal class Playable(private val onPlayable: (AudioSource) -> Unit) {
    var source: AudioSource? = null
        private set
    private var growth: Growth? = null

    /** Call after each block written. [estimate] is the expected length. */
    fun written(file: File, writer: PcmWavWriter, sampleRate: Int, estimate: Long) {
        growth?.let {
            it.reached(writer.readableFrames)
            return
        }
        // Without a length there is no timeline to show yet
        if (estimate <= 0 || writer.readableFrames < sampleRate) return
        val started = Growth(estimate)
        started.reached(writer.readableFrames)
        val opened = WavSource.open(FileInputStream(file).channel, started)
        if (opened is Outcome.Success) {
            growth = started
            source = opened.value
            onPlayable(opened.value)
        }
    }

    fun finish(frames: Long) {
        growth?.finish(frames)
    }

    /** Safe after [finish] too. */
    fun stop() {
        growth?.takeUnless { it.isDone }?.stop()
    }
}
