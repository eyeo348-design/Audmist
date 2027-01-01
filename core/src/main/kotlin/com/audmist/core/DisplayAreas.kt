package com.audmist.core

/** What the timeline shows under its ruler, over one shared axis of time. */
enum class TimelineDisplay { WAVE, SPECTRUM, BOTH }

/** From [top] down to [bottom], in pixels. */
data class Band(val top: Float, val bottom: Float) {
    val height: Float get() = bottom - top
}

/** Where each picture of the sound is drawn; null for one that is not shown. */
data class DisplayAreas(val wave: Band?, val spectrum: Band?)

/** The part the wave keeps when both are shown, until the user drags the divider. */
const val DEFAULT_WAVE_SHARE = 0.55f

/** Neither picture can be dragged to nothing: the menu is there for one alone. */
val WAVE_SHARES = 0.3f..0.75f

/** The part of the space the wave has when [display] is shown. */
fun waveShare(display: TimelineDisplay, both: Float = DEFAULT_WAVE_SHARE): Float = when (display) {
    TimelineDisplay.WAVE -> 1f
    TimelineDisplay.SPECTRUM -> 0f
    TimelineDisplay.BOTH -> both.coerceIn(WAVE_SHARES)
}

/**
 * Divides the space from [top], the foot of the ruler, down to [bottom]: the
 * wave takes [share] of it. Between the displays it passes through every share,
 * so that a change slides instead of jumping.
 */
fun displayAreas(share: Float, top: Float, bottom: Float): DisplayAreas {
    val all = Band(top, maxOf(top, bottom))
    if (share >= 1f) return DisplayAreas(all, null)
    if (share <= 0f) return DisplayAreas(null, all)
    val split = all.top + all.height * share
    return DisplayAreas(Band(all.top, split), Band(split, all.bottom))
}
