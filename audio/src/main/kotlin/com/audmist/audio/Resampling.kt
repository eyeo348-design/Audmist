package com.audmist.audio

import com.audmist.core.AppError
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioFormat
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * This source heard at [sampleRate]. Nothing is converted or stored up front:
 * each block is resampled as it is read, so the original stays untouched.
 * At the source's own rate this returns the source itself, bit for bit.
 *
 * Closing the result closes this source.
 */
fun AudioSource.resampledTo(sampleRate: Int): AudioSource =
    if (sampleRate == format.sampleRate) this else ResampledSource(this, sampleRate)

private const val HALF_TAPS = 32 // on each side, when not downsampling
private const val PHASES = 512
private const val CUTOFF = 0.92 // of the lower of the two Nyquist frequencies
private const val KAISER_BETA = 9.0

/** Band-limited (windowed sinc) interpolation. */
private class ResampledSource(private val source: AudioSource, sampleRate: Int) : AudioSource {
    override val format = AudioFormat(sampleRate, source.format.channels)

    // Output frame n sits at input position n * step / scale, kept as whole numbers
    // so that positions never drift, however long the file is
    private val divisor = gcd(source.format.sampleRate, sampleRate)
    private val step = (source.format.sampleRate / divisor).toLong()
    private val scale = (sampleRate / divisor).toLong()

    override val totalFrames: Long = (source.totalFrames * scale + step - 1) / step

    // Downsampling needs a lower cutoff, and a longer filter to keep it sharp
    private val half = ((HALF_TAPS * maxOf(step, scale) + scale - 1) / scale).toInt()
    private val taps = half * 2
    private val table = buildTable(CUTOFF * minOf(1.0, scale.toDouble() / step))

    private var input: AudioBuffer? = null
    private var window = Array(format.channels) { FloatArray(0) }

    override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
        buffer.frames = 0
        if (startFrame < 0 || buffer.format != format) {
            // Same errors as any other source
            return Outcome.Failure(
                AppError.Unexpected(IllegalArgumentException("Bad read request")),
            )
        }
        val count = (totalFrames - startFrame).coerceIn(0L, buffer.capacity.toLong()).toInt()
        if (count == 0) return Outcome.Success(0)

        val first = startFrame * step / scale - half + 1
        val last = (startFrame + count - 1) * step / scale + half
        val failure = fill(first, (last - first + 1).toInt())
        if (failure != null) return failure

        for (n in 0 until count) {
            val position = (startFrame + n) * step
            val offset = (position / scale - half + 1 - first).toInt()
            val phase = (position % scale).toDouble() * PHASES / scale
            val row = phase.toInt()
            val blend = (phase - row).toFloat()
            val low = row * taps
            val high = low + taps
            for (c in 0 until format.channels) {
                val samples = window[c]
                var sum = 0f
                for (k in 0 until taps) {
                    val weight = table[low + k] + blend * (table[high + k] - table[low + k])
                    sum += samples[offset + k] * weight
                }
                buffer.channel(c)[n] = sum
            }
        }
        buffer.frames = count
        return Outcome.Success(count)
    }

    /** Loads input frames into [window]. Whatever lies outside the file is silence. */
    private fun fill(first: Long, size: Int): Outcome.Failure? {
        if (window[0].size < size) window = Array(format.channels) { FloatArray(size) }
        window.forEach { it.fill(0f) }

        val from = maxOf(first, 0L)
        val wanted = (minOf(first + size, source.totalFrames) - from).toInt()
        if (wanted <= 0) return null

        val block = input?.takeIf { it.capacity >= wanted }
            ?: AudioBuffer(source.format, wanted).also { input = it }
        val result = source.read(from, block)
        if (result is Outcome.Failure) return result

        val offset = (from - first).toInt()
        val length = minOf(block.frames, size - offset)
        for (c in 0 until format.channels) block.channel(c).copyInto(window[c], offset, 0, length)
        return null
    }

    override fun close() = source.close()

    /** One filter per fraction of an input sample, each with a gain of exactly 1. */
    private fun buildTable(cutoff: Double): FloatArray {
        val table = FloatArray((PHASES + 1) * taps)
        val row = DoubleArray(taps)
        for (p in 0..PHASES) {
            var total = 0.0
            for (k in 0 until taps) {
                val x = k - half + 1 - p.toDouble() / PHASES
                val edge = x / half
                val window = if (abs(edge) >= 1.0) 0.0 else bessel(KAISER_BETA * sqrt(1 - edge * edge))
                row[k] = sinc(cutoff * x) * window
                total += row[k]
            }
            for (k in 0 until taps) table[p * taps + k] = (row[k] / total).toFloat()
        }
        return table
    }

    private fun sinc(x: Double): Double = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)

    /** Modified Bessel function of order zero, for the Kaiser window. */
    private fun bessel(x: Double): Double {
        var term = 1.0
        var sum = 1.0
        var i = 1
        while (term > sum * 1e-12) {
            term *= (x / (2 * i)) * (x / (2 * i))
            sum += term
            i++
        }
        return sum
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}
