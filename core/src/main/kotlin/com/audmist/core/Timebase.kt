package com.audmist.core

import kotlin.math.roundToLong

/*
 * Positions are whole frames, so nothing drifts however many edits are made.
 * Seconds appear only when showing a position to the user.
 *
 * A position is the boundary before a frame: 0 is the very start, and the
 * length of a sound is the position after its last frame.
 */

/** From [start] up to, but not including, [end]. An empty range is a cursor. */
data class FrameRange(val start: Long, val end: Long = start) {
    init {
        require(start >= 0 && end >= start) { "Bad range: $start..$end" }
    }

    val length: Long get() = end - start
    val isEmpty: Boolean get() = start == end

    operator fun contains(frame: Long): Boolean = frame >= start && frame < end

    fun clampedTo(totalFrames: Long): FrameRange =
        FrameRange(start.coerceAtMost(totalFrames), end.coerceAtMost(totalFrames))

    companion object {
        /** For a selection dragged in either direction. */
        fun between(first: Long, second: Long): FrameRange =
            FrameRange(minOf(first, second).coerceAtLeast(0), maxOf(first, second).coerceAtLeast(0))
    }
}

class Timebase(val sampleRate: Int = PROJECT_SAMPLE_RATE) {
    init {
        require(sampleRate in 1..384_000) { "Unsupported sample rate: $sampleRate" }
    }

    fun framesAt(seconds: Double): Long = (seconds * sampleRate).roundToLong()
    fun secondsAt(frames: Long): Double = frames.toDouble() / sampleRate

    /** The nearest position to [frames] of this timebase, counted at [other]'s rate. */
    fun positionIn(other: Timebase, frames: Long): Long =
        (frames * other.sampleRate + sampleRate / 2) / sampleRate

    /** The frames a sound of [frames] takes at [other]'s rate, matching the resampler. */
    fun lengthIn(other: Timebase, frames: Long): Long =
        (frames * other.sampleRate + sampleRate - 1) / sampleRate

    /** "02:03.456", or "1:02:03.456" from one hour. Always Latin digits. */
    fun format(frames: Long): String {
        require(frames >= 0) { "Negative position: $frames" }
        val millis = frames / sampleRate * 1000 + frames % sampleRate * 1000 / sampleRate
        val hours = millis / 3_600_000
        val minutes = (millis / 60_000 % 60).toString().padStart(2, '0')
        val seconds = (millis / 1000 % 60).toString().padStart(2, '0')
        val rest = (millis % 1000).toString().padStart(3, '0')
        val time = "$minutes:$seconds.$rest"
        return if (hours > 0) "$hours:$time" else time
    }

    /**
     * Reads "12", "12.5", "02:03.456" or "1:02:03.456". Gives the first frame at
     * or after that time, so that it is shown back as typed. Null if unreadable.
     */
    fun parse(text: String): Long? {
        val match = TIME.matchEntire(text.trim()) ?: return null
        val (hours, minutes, seconds, fraction) = match.destructured
        val whole = (hours.toLongOrNull() ?: 0) * 3600 + (minutes.toLongOrNull() ?: 0) * 60 + seconds.toLong()
        val millis = whole * 1000 + fraction.padEnd(3, '0').toLong()
        return (millis * sampleRate + 999) / 1000
    }

    private companion object {
        val TIME = Regex("""(?:(?:(\d{1,3}):)?(\d{1,3}):)?(\d{1,7})(?:\.(\d{1,3}))?""")
    }
}
