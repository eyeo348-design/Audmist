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

    /**
     * For a width that changed, as when the phone turns: the same stretch of time
     * stays on screen. [head] keeps its place across it when it was in sight,
     * else the middle keeps the middle.
     */
    fun resized(oldWidth: Float, newWidth: Float, head: Long): Viewport {
        require(oldWidth > 0 && newWidth > 0) { "widths must be positive" }
        val span = oldWidth * framesPerPixel
        val inSight = head >= start && head <= start + span
        val frame = if (inSight) head.toDouble() else start + span / 2
        val across = (frame - start) / span
        return Viewport((frame - across * span).coerceAtLeast(0.0), span / newWidth)
    }

    /** Pinch zoom: the audio under [x] stays under it. A [factor] above 1 zooms in. */
    fun zoomedAt(x: Float, factor: Float, limits: ClosedFloatingPointRange<Double>): Viewport {
        require(factor > 0) { "factor must be positive" }
        val zoom = (framesPerPixel / factor).coerceIn(limits)
        return Viewport((start + x * (framesPerPixel - zoom)).coerceAtLeast(0.0), zoom)
    }
}
