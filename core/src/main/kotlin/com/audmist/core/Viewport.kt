package com.audmist.core

import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * Which part of the timeline is on screen. [start] keeps a fraction so that
 * slow scrolling at high zoom is not lost to rounding.
 */
data class Viewport(val start: Double, val framesPerPixel: Double) {
    init {
        require(start >= 0 && framesPerPixel > 0) { "Bad viewport" }
    }

    /** The position under a finger. */
    fun frameAt(x: Float): Long = (start + x * framesPerPixel).roundToLong().coerceAtLeast(0)

    /** Where a position is drawn. May be off screen. */
    fun xOf(frame: Long): Float = floor((frame - start) / framesPerPixel * 100).toFloat() / 100

    /** Positive [pixels] move towards the end. */
    fun scrolledBy(pixels: Float): Viewport =
        copy(start = (start + pixels * framesPerPixel).coerceAtLeast(0.0))

    /** Pinch zoom: the audio under [x] stays under it. A [factor] above 1 zooms in. */
    fun zoomedAt(x: Float, factor: Float, limits: ClosedFloatingPointRange<Double>): Viewport {
        require(factor > 0) { "factor must be positive" }
        val zoom = (framesPerPixel / factor).coerceIn(limits)
        return Viewport((start + x * (framesPerPixel - zoom)).coerceAtLeast(0.0), zoom)
    }
}
