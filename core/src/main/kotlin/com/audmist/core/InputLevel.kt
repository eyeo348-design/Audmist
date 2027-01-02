package com.audmist.core

/** What to tell whoever is about to record about how loud the input is. */
enum class InputLevel { TOO_LOW, LOW, GOOD, HOT, CLIPPING }

/** The top of [InputLevel.GOOD] and its bottom, in dB: where a voice is best recorded. */
const val GOOD_INPUT_TOP_DB = -3f
const val GOOD_INPUT_BOTTOM_DB = -18f
private const val TOO_LOW_DB = -36f
private const val WINDOW_MILLIS = 3_000L

/**
 * Judges by the loudest of the last few seconds, not of this instant: the quiet
 * between two words is not a low level.
 */
class InputAdvisor {
    private val recent = ArrayDeque<Pair<Long, Float>>()

    fun feed(peak: Float, nowMillis: Long): InputLevel {
        recent.addLast(nowMillis to peak)
        while (nowMillis - recent.first().first > WINDOW_MILLIS) recent.removeFirst()
        val loudest = recent.maxOf { it.second }
        if (loudest >= CLIP_LEVEL) return InputLevel.CLIPPING
        val decibels = Samples.toDecibels(loudest)
        return when {
            decibels < TOO_LOW_DB -> InputLevel.TOO_LOW
            decibels < GOOD_INPUT_BOTTOM_DB -> InputLevel.LOW
            decibels <= GOOD_INPUT_TOP_DB -> InputLevel.GOOD
            else -> InputLevel.HOT
        }
    }

    fun reset() = recent.clear()
}
