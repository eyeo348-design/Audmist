package com.audmist.core

import kotlin.math.abs

/*
 * Two fingers on the timeline.
 */

/**
 * The view after two fingers moved: the audio that was under their middle at
 * [fromX] is now at [toX], magnified by [factor]. So they zoom and scroll at
 * once, as in BandLab.
 */
fun Viewport.pinched(fromX: Float, toX: Float, factor: Float, totalFrames: Long, width: Float): Viewport {
    if (factor <= 0) return this
    val zoom = (framesPerPixel / factor).coerceIn(zoomLimits(totalFrames, width))
    val held = start + fromX * framesPerPixel
    return Viewport((held - toX * zoom).coerceAtLeast(0.0), zoom).within(totalFrames, width)
}

/** How much taller than wide two fingers must be put down to zoom the height. */
const val UPRIGHT_PINCH = 1.5f

/**
 * Whether two fingers [dx] apart across and [dy] apart down zoom the height.
 * A slanted pair means the time, which is zoomed far more often.
 */
fun pinchesHeight(dx: Float, dy: Float): Boolean = abs(dy) > abs(dx) * UPRIGHT_PINCH

/**
 * How much the distance between two fingers grew. Distances under [least] count
 * as that: between nearly touching fingers a small slip would be a huge zoom.
 */
fun spreadFactor(before: Float, after: Float, least: Float): Float =
    maxOf(after, least) / maxOf(before, least)
