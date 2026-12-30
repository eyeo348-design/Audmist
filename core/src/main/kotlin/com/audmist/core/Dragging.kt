package com.audmist.core

import kotlin.math.abs

/*
 * Help for a finger, which is wide and hides what it points at.
 */

/**
 * The one of [targets] drawn nearest to [x] and within [reach] pixels, so that
 * a drag catches on it (the snapping of BandLab). Else the frame under [x].
 */
fun Viewport.snapped(x: Float, targets: List<Long>, reach: Float, totalFrames: Long): Long =
    targets.filter { abs(xOf(it) - x) <= reach }.minByOrNull { abs(xOf(it) - x) }
        ?: seekTarget(x, totalFrames)

/**
 * How far to scroll each frame while a drag rests near an edge of the screen:
 * negative to the left, faster the closer to the edge, zero away from both.
 */
fun edgeScroll(x: Float, width: Float, zone: Float, fastest: Float): Float = when {
    x < zone -> -fastest * ((zone - x) / zone).coerceAtMost(1f)
    x > width - zone -> fastest * ((x - (width - zone)) / zone).coerceAtMost(1f)
    else -> 0f
}
