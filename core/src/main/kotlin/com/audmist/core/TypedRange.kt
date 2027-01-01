package com.audmist.core

/**
 * The selection after its numbers were typed, as in Audacity's selection boxes.
 * Null for a number means that box was left alone, so the end keeps its exact
 * frame. A typed [length] is counted from the start and wins over [end].
 * Null when what is left is shorter than [shortest].
 */
fun typedRange(old: FrameRange, start: Long?, end: Long?, length: Long?, total: Long, shortest: Long): FrameRange? {
    val from = (start ?: old.start).coerceIn(0, total)
    val to = (if (length != null) from + length else end ?: old.end).coerceAtMost(total)
    return if (to - from >= shortest) FrameRange(from, to) else null
}
