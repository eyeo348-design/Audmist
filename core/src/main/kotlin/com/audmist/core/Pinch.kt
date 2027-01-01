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

/** How far fingers must go on pushing at a limit they started on to be told. */
private const val PUSHED_ON = 1.1f

/**
 * When a pinch should be felt: as it reaches a limit, or goes on pushing at the
 * one it started on. Once for each end in one pinch, so that fingers trembling
 * there do not buzz. A limit is 1 (no closer, no higher), -1 (no further out,
 * no lower) or 0.
 */
class LimitFeel(private var last: Int = 0) {
    private val told = HashSet<Int>()
    private var push = 1f

    /** After one move that spread by [factor] and left the zoom at [limit]. */
    fun moved(limit: Int, factor: Float): Boolean {
        val arrived = limit != last
        last = limit
        if (limit == 0 || arrived) push = 1f
        if (limit == 0) return false
        // Only the way into the limit counts; coming back starts over
        push = if (limit > 0) maxOf(push * factor, 1f) else minOf(push * factor, 1f)
        val pushed = if (limit > 0) push >= PUSHED_ON else push <= 1 / PUSHED_ON
        return (arrived || pushed) && told.add(limit)
    }
}

/** Whether a zoom by a button or a double tap ran into the end it was going to. */
fun stoppedBy(factor: Float, limit: Int): Boolean = factor > 1 && limit > 0 || factor < 1 && limit < 0

/**
 * How much the distance between two fingers grew. Distances under [least] count
 * as that: between nearly touching fingers a small slip would be a huge zoom.
 */
fun spreadFactor(before: Float, after: Float, least: Float): Float =
    maxOf(after, least) / maxOf(before, least)
