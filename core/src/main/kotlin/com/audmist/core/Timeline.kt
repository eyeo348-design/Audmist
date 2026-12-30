package com.audmist.core

/*
 * How the timeline maps to the screen. A tap turns into a sample position here,
 * so the player never knows the zoom: the same frame is the same place however
 * closely it was looked at.
 */

/** The closest zoom: one sample spread over 32 pixels. */
const val MIN_FRAMES_PER_PIXEL = 1.0 / 32

/** From the closest zoom out to the whole sound on [width] pixels. */
fun zoomLimits(totalFrames: Long, width: Float): ClosedFloatingPointRange<Double> =
    MIN_FRAMES_PER_PIXEL..maxOf(totalFrames / maxOf(width, 1f).toDouble(), MIN_FRAMES_PER_PIXEL)

fun wholeSound(totalFrames: Long, width: Float): Viewport =
    Viewport(0.0, zoomLimits(totalFrames, width).endInclusive)

/** Keeps the zoom in its limits and the screen over the sound. */
fun Viewport.within(totalFrames: Long, width: Float): Viewport {
    val limits = zoomLimits(totalFrames, width)
    val zoom = framesPerPixel.coerceIn(limits)
    val last = (totalFrames - width * zoom).coerceAtLeast(0.0)
    return Viewport(start.coerceAtMost(last), zoom)
}

/**
 * [range] filling the screen with a little room each side, as "zoom to
 * selection" does in Audacity.
 */
fun showing(range: FrameRange, totalFrames: Long, width: Float): Viewport {
    val wide = maxOf(width, 1f)
    val zoom = (range.length * 1.1 / wide).coerceIn(zoomLimits(totalFrames, width))
    val middle = range.start + range.length / 2.0
    return Viewport((middle - wide / 2 * zoom).coerceAtLeast(0.0), zoom).within(totalFrames, width)
}

/** The sample to go to for a touch at [x]. */
fun Viewport.seekTarget(x: Float, totalFrames: Long): Long = frameAt(x).coerceAtMost(totalFrames)

fun Viewport.shows(frame: Long, width: Float): Boolean = xOf(frame) in 0f..width

/**
 * The distance between two marks of the ruler: a round number of samples or of
 * time, at least [minPixels] wide.
 */
fun rulerStep(framesPerPixel: Double, sampleRate: Int, minPixels: Float): Long {
    val wanted = framesPerPixel * minPixels
    val samples = longArrayOf(1, 2, 5, 10, 20).filter { it < sampleRate / 100 }
    val times = longArrayOf(
        10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10_000, 15_000, 30_000,
        60_000, 120_000, 300_000, 600_000, 900_000, 1_800_000, 3_600_000,
    ).map { it * sampleRate / 1000 }
    return (samples + times).firstOrNull { it >= wanted } ?: times.last()
}
