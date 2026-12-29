package com.audmist.core

import kotlin.math.abs
import kotlin.math.max

/** The rate everything is brought to when tracks play or mix together. */
const val PROJECT_SAMPLE_RATE = 48_000

data class AudioFormat(val sampleRate: Int, val channels: Int) {
    init {
        require(sampleRate in 1..384_000) { "Unsupported sample rate: $sampleRate" }
        require(channels in 1..2) { "Only mono and stereo are supported: $channels" }
    }

    /** Whole seconds are not precise enough for editing, so positions are counted in frames. */
    fun framesToMillis(frames: Long): Long = frames * 1000 / sampleRate
    fun millisToFrames(millis: Long): Long = millis * sampleRate / 1000
}

/**
 * A block of audio. A frame is one sample for every channel.
 *
 * Channels are stored separately (planar), which keeps effects simple. Android's
 * player and recorder use interleaved arrays, so convert only at that edge.
 * Buffers are meant to be reused to avoid allocations while playing.
 */
class AudioBuffer(val format: AudioFormat, val capacity: Int) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val data = Array(format.channels) { FloatArray(capacity) }

    /** How many frames currently hold audio. */
    var frames: Int = 0
        set(value) {
            require(value in 0..capacity) { "frames must be within 0..$capacity" }
            field = value
        }

    /** The samples of one channel. Only the first [frames] values are valid. */
    fun channel(index: Int): FloatArray = data[index]

    /** Loudest absolute sample of a channel, for level meters. */
    fun peak(channel: Int): Float {
        var peak = 0f
        val samples = data[channel]
        for (i in 0 until frames) peak = max(peak, abs(samples[i]))
        return peak
    }

    /** Fills the buffer from [source] ordered as L R L R ... */
    fun readInterleaved(source: FloatArray, frameCount: Int = source.size / format.channels) {
        require(frameCount * format.channels <= source.size) { "source is too small" }
        frames = frameCount
        for (c in data.indices) {
            for (i in 0 until frameCount) data[c][i] = source[i * format.channels + c]
        }
    }

    fun writeInterleaved(target: FloatArray) {
        require(frames * format.channels <= target.size) { "target is too small" }
        for (c in data.indices) {
            for (i in 0 until frames) target[i * format.channels + c] = data[c][i]
        }
    }
}
