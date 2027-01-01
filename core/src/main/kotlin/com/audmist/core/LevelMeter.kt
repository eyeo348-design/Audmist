package com.audmist.core

/*
 * How loud it is now, as the meter of Audacity moves: it jumps up at once, falls
 * slowly enough to be read, keeps the highest for a moment, and remembers that
 * the top was reached until it is told to forget.
 */

/** The left end of the meter. Quieter than this shows as nothing. */
const val METER_LEAST_DB = -48f
private const val FALL_DB_PER_SECOND = 30f
private const val HOLD_NANOS = 1_500_000_000L

/** One channel. Times are on one clock, in nanoseconds. */
class LevelMeter {
    private var top = METER_LEAST_DB
    private var topAt = 0L
    private var held = METER_LEAST_DB
    private var heldAt = 0L

    var clipped = false
        private set

    private fun fallen(from: Float, nanos: Long): Float =
        maxOf(METER_LEAST_DB, from - FALL_DB_PER_SECOND * (maxOf(nanos, 0L) / 1e9f))

    fun level(now: Long): Float = fallen(top, now - topAt)

    /** The highest of late: stays for a while, then falls too. */
    fun peak(now: Long): Float = fallen(held, now - heldAt - HOLD_NANOS)

    /** [amplitude] is the loudest sample of what is heard now, 1 being the most. */
    fun feed(amplitude: Float, now: Long) {
        val decibels = if (amplitude > 0f) Samples.toDecibels(amplitude).coerceIn(METER_LEAST_DB, 0f) else METER_LEAST_DB
        if (decibels >= level(now)) {
            top = decibels
            topAt = now
        }
        if (decibels >= peak(now)) {
            held = decibels
            heldAt = now
        }
        if (amplitude >= 1f) clipped = true
    }

    /** Nothing left moving: no need to draw again. */
    fun isResting(now: Long): Boolean = level(now) <= METER_LEAST_DB && peak(now) <= METER_LEAST_DB

    fun forgetClipping() {
        clipped = false
    }

    fun reset() {
        top = METER_LEAST_DB
        held = METER_LEAST_DB
        clipped = false
    }
}
