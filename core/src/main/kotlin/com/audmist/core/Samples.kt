package com.audmist.core

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * The one sample format used inside the app: 32-bit float, full scale at -1.0..1.0.
 *
 * Values may go beyond full scale while processing. They are clipped only when
 * converted to an integer format, so lowering the gain later brings them back.
 * Other formats exist only at the edges (files, microphone, speaker).
 */
object Samples {
    const val FULL_SCALE = 1.0f

    fun fromUnsigned8(value: Int): Float = (value - 128) / 128f
    fun fromInt16(value: Short): Float = value / 32768f
    fun fromInt24(value: Int): Float = value / 8_388_608f
    fun fromInt32(value: Int): Float = (value / 2_147_483_648.0).toFloat()

    fun toUnsigned8(sample: Float, dither: Random? = null): Int =
        quantize(sample, 128.0, dither).toInt() + 128

    fun toInt16(sample: Float, dither: Random? = null): Short =
        quantize(sample, 32768.0, dither).toInt().toShort()

    fun toInt24(sample: Float, dither: Random? = null): Int =
        quantize(sample, 8_388_608.0, dither).toInt()

    fun toInt32(sample: Float): Int = quantize(sample, 2_147_483_648.0, null).toInt()

    /**
     * [dither] adds tiny triangular noise (1 step peak) that hides rounding
     * distortion. Use it when exporting to a lower bit depth.
     */
    private fun quantize(sample: Float, scale: Double, dither: Random?): Long {
        if (sample.isNaN()) return 0
        var scaled = sample * scale
        if (dither != null) scaled += dither.nextDouble() - dither.nextDouble()
        return scaled.coerceIn(-scale, scale - 1).roundToLong()
    }

    /** Level in dBFS: 0 is full scale, silence is negative infinity. */
    fun toDecibels(amplitude: Float): Float = 20f * log10(kotlin.math.abs(amplitude))

    fun fromDecibels(decibels: Float): Float = 10f.pow(decibels / 20f)

    fun isClipping(sample: Float): Boolean = sample > FULL_SCALE || sample < -FULL_SCALE
}
