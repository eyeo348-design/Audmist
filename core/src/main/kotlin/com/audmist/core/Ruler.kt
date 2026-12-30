package com.audmist.core

import kotlin.math.abs

/*
 * The marks of the time ruler and the edges dragged along it.
 */

/** The parts the distance [step] between two numbered marks is cut into. */
fun minorTicks(step: Long, sampleRate: Int): Int {
    val seconds = step / sampleRate
    val parts = if (step % sampleRate == 0L && seconds >= 10) {
        // Clock steps cut into clock parts: a minute into tens of seconds
        when (seconds) {
            15L, 30L, 900L, 1800L -> 3
            60L, 3600L -> 6
            120L -> 4
            else -> 5
        }
    } else {
        var lead = if (step < sampleRate / 1000) step else step * 1000 / sampleRate
        while (lead >= 10 && lead % 10 == 0L) lead /= 10
        if (lead == 2L) 4 else 5
    }
    return minOf(parts.toLong(), step).toInt()
}

/**
 * A short name for the mark at [frame], with only the digits that [step] tells
 * apart. Closer than a millisecond, the sample number says more than the time.
 */
fun rulerLabel(frame: Long, step: Long, sampleRate: Int): String {
    if (step < sampleRate / 1000) return "$frame"
    val millis = (frame * 1000 + sampleRate / 2) / sampleRate
    val seconds = millis / 1000
    val tail = "${seconds % 60}".padStart(2, '0')
    val clock = if (seconds >= 3600) {
        "${seconds / 3600}:" + "${seconds / 60 % 60}".padStart(2, '0') + ":$tail"
    } else {
        "${seconds / 60}:$tail"
    }
    val digits = when {
        step >= sampleRate -> return clock
        step >= sampleRate / 10 -> 1
        step >= sampleRate / 100 -> 2
        else -> 3
    }
    return "$clock." + "${millis % 1000}".padStart(3, '0').take(digits)
}

enum class Edge { START, END }

/** The edge of [range] that a touch at [x] takes hold of, if one is within [reach] pixels. */
fun Viewport.edgeAt(range: FrameRange, x: Float, reach: Float): Edge? {
    val start = abs(xOf(range.start) - x)
    val end = abs(xOf(range.end) - x)
    return when {
        minOf(start, end) > reach -> null
        start < end -> Edge.START
        else -> Edge.END
    }
}

/**
 * The range with [edge] dragged to [to]. The edges stop [shortest] frames
 * apart rather than cross.
 */
fun FrameRange.dragged(edge: Edge, to: Long, totalFrames: Long, shortest: Long): FrameRange = when (edge) {
    Edge.START -> FrameRange(to.coerceIn(0, (end - shortest).coerceAtLeast(0)), end)
    Edge.END -> FrameRange(start, to.coerceIn((start + shortest).coerceAtMost(totalFrames), totalFrames))
}
