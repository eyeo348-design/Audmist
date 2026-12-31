package com.audmist.core

import kotlin.math.abs

/**
 * What the next edit or effect applies to: a stretch of time, empty when only a
 * place is marked, on some tracks. No tracks named means all of them.
 */
data class Selection(val range: FrameRange = FrameRange(0), val trackIds: Set<Long> = emptySet()) {
    val isEmpty get() = range.isEmpty

    /*
     * Marking by the edges, as the [ and ] keys of Audacity do while listening.
     * An edge that would cross the other one starts a new selection.
     */

    fun startingAt(position: Long, totalFrames: Long): Selection {
        val start = position.coerceIn(0, totalFrames)
        val end = range.end.takeIf { !isEmpty && it > start } ?: totalFrames
        return copy(range = FrameRange(start, end))
    }

    fun endingAt(position: Long, totalFrames: Long): Selection {
        val end = position.coerceIn(0, totalFrames)
        val start = range.start.takeIf { !isEmpty && it < end } ?: 0L
        return copy(range = FrameRange(start, end))
    }

    fun all(totalFrames: Long): Selection = copy(range = FrameRange(0, totalFrames))

    fun clampedTo(totalFrames: Long): Selection = copy(range = range.clampedTo(totalFrames))

    /** The tracks of [project] an edit works on. */
    fun tracksIn(project: Project): Set<Long> {
        val existing = project.tracks.map { it.id }.toSet()
        return if (trackIds.isEmpty()) existing else trackIds intersect existing
    }
}

/**
 * Holds the selection of the open sound and the one before it, to go back after
 * a slip, as "Select Previous" in Audacity. Use from one thread.
 */
class SelectionModel(private val onChange: (Selection) -> Unit = {}) {
    var current = Selection()
        private set
    private var previous: Selection? = null

    fun set(next: Selection) {
        if (next == current) return
        if (!current.isEmpty) previous = current
        current = next
        onChange(current)
    }

    /** Drops the selection; [restore] brings it back. */
    fun clear() = set(current.copy(range = FrameRange(current.range.start)))

    /** Swaps with the one before. False when there was none. */
    fun restore(): Boolean {
        val back = previous ?: return false
        if (back == current) return false
        set(back)
        return true
    }

    /** For another sound: nothing of the old one may come back. */
    fun reset() {
        previous = null
        current = Selection()
        onChange(current)
    }
}

/**
 * Both ends of [range] moved to where the wave crosses zero, at most [reach]
 * away. [range] as it is when that would leave nothing of it.
 */
fun AudioSource.cleanRange(range: FrameRange, reach: Int): FrameRange {
    val start = nearestZeroCrossing(range.start, reach)
    val end = nearestZeroCrossing(range.end, reach)
    return if (end > start) FrameRange(start, end) else range
}

/**
 * The place nearest to [frame], at most [reach] away, where the wave passes
 * through zero, so that a cut or a loop made there does not click (the Z key of
 * Audacity). [frame] itself when there is none, and at the two ends.
 */
fun AudioSource.nearestZeroCrossing(frame: Long, reach: Int): Long {
    if (frame <= 0 || frame >= totalFrames) return frame
    val first = (frame - reach - 1).coerceAtLeast(0)
    val buffer = AudioBuffer(format, 2 * reach + 2)
    if (read(first, buffer) !is Outcome.Success) return frame

    fun level(i: Int): Float {
        var sum = 0f
        for (c in 0 until format.channels) sum += buffer.channel(c)[i]
        return sum
    }

    var best = frame
    var distance = Long.MAX_VALUE
    for (i in 1 until buffer.frames) {
        val before = level(i - 1)
        val here = level(i)
        val crosses = here == 0f || before < 0f && here > 0f || before > 0f && here < 0f
        if (!crosses) continue
        // The quieter of the two samples around the crossing
        val at = first + if (abs(here) <= abs(before)) i else i - 1
        if (abs(at - frame) < distance && abs(at - frame) <= reach) {
            best = at
            distance = abs(at - frame)
        }
    }
    return best
}
