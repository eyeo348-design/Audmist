package com.audmist.core

/*
 * Marking a stretch by its edges, as the [ and ] keys of Audacity do while
 * listening. An edge that would cross the other one starts a new selection.
 */

/** The selection with its start moved to [position]. */
fun FrameRange?.startingAt(position: Long, totalFrames: Long): FrameRange {
    val start = position.coerceIn(0, totalFrames)
    val end = this?.end?.takeIf { it > start } ?: totalFrames
    return FrameRange(start, end)
}

/** The selection with its end moved to [position]. */
fun FrameRange?.endingAt(position: Long, totalFrames: Long): FrameRange {
    val end = position.coerceIn(0, totalFrames)
    val start = this?.start?.takeIf { it < end } ?: 0L
    return FrameRange(start, end)
}
