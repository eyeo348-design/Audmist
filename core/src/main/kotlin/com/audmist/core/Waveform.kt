package com.audmist.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.sqrt

/*
 * What to draw, one column per pixel, apart from how it is painted.
 */

/** Below this many frames a pixel, the summary is too coarse: draw the samples. */
const val SAMPLES_BELOW = 256.0

private const val FLOOR_DB = 60f

/**
 * Where a sample of [value] is drawn, from -1 at the bottom to 1 at the top.
 * In decibels quiet sound keeps a visible height (the dB view of Audacity);
 * below -60 dB is flat.
 */
fun drawnHeight(value: Float, magnification: Float, decibels: Boolean): Float {
    val shown = if (!decibels) {
        value
    } else {
        val loudness = abs(value)
        val height = if (loudness <= 0f) 0f else (1 + 20 * log10(loudness) / FLOOR_DB).coerceAtLeast(0f)
        if (value < 0) -height else height
    }
    return (shown * magnification).coerceIn(-1f, 1f)
}

/**
 * The stretch the columns of a screen [width] pixels wide cover. It starts on a
 * whole number of columns, so that the picture does not shimmer while scrolling.
 */
class ColumnGrid(view: Viewport, width: Int) {
    val count = width + 2
    private val first = floor(view.start / view.framesPerPixel)
    val startFrame = (first * view.framesPerPixel).toLong()
    val endFrame = ((first + count) * view.framesPerPixel).toLong()

    override fun equals(other: Any?) =
        other is ColumnGrid && other.startFrame == startFrame && other.endFrame == endFrame && other.count == count

    override fun hashCode() = startFrame.hashCode() * 31 + endFrame.hashCode()
}

/** A piece of a sound held in memory, for drawing it sample by sample. */
class SampleWindow(val start: Long, private val samples: AudioBuffer) {
    val end = start + samples.frames
    val channels = samples.format.channels

    fun covers(from: Long, to: Long): Boolean = from >= start && to <= end

    fun at(channel: Int, frame: Long): Float = samples.channel(channel)[(frame - start).toInt()]

    /** Like [PeakData.columns], but exact. Columns outside the window are silent. */
    fun columns(channel: Int, grid: ColumnGrid): WaveColumns {
        val result = WaveColumns(FloatArray(grid.count), FloatArray(grid.count), FloatArray(grid.count))
        val length = grid.endFrame - grid.startFrame
        for (column in 0 until grid.count) {
            val from = maxOf(grid.startFrame + length * column / grid.count, start)
            val to = minOf(maxOf(grid.startFrame + length * (column + 1) / grid.count, from + 1), end)
            if (from >= to) continue
            var low = at(channel, from)
            var high = low
            var power = 0.0
            for (frame in from until to) {
                val sample = at(channel, frame)
                if (sample < low) low = sample
                if (sample > high) high = sample
                power += (sample * sample).toDouble()
            }
            result.min[column] = low
            result.max[column] = high
            result.rms[column] = sqrt(power / (to - from)).toFloat()
        }
        return result
    }
}
