package com.audmist.core

import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Test signals with known answers, and ways to measure what came out. */
object Signals {
    fun sine(rate: Int, hertz: Double, frames: Int, level: Double = 0.5) =
        FloatArray(frames) { (level * sin(2 * PI * hertz * it / rate)).toFloat() }

    /** Silence with a single click, to see where audio lands in time. */
    fun click(frames: Int, at: Int) = FloatArray(frames) { if (it == at) 1f else 0f }

    fun mono(rate: Int, samples: FloatArray) = MemoryAudioSource(AudioFormat(rate, 1), samples)

    fun AudioSource.readChannel(channel: Int = 0, blockSize: Int = 4096): FloatArray {
        val buffer = AudioBuffer(format, blockSize)
        val all = FloatArray(totalFrames.toInt())
        var position = 0
        while (position < all.size) {
            val read = (read(position.toLong(), buffer) as Outcome.Success).value
            check(read > 0) { "Source ended early at $position" }
            buffer.channel(channel).copyInto(all, position, 0, read)
            position += read
        }
        return all
    }

    /** Loudness, ignoring [edge] frames at both ends. */
    fun rms(samples: FloatArray, edge: Int = 0): Float {
        var sum = 0.0
        for (i in edge until samples.size - edge) sum += (samples[i] * samples[i]).toDouble()
        return sqrt(sum / (samples.size - edge * 2)).toFloat()
    }
}
