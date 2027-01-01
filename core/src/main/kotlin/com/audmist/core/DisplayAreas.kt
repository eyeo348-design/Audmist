package com.audmist.core

/** What the timeline shows under its ruler, over one shared axis of time. */
enum class TimelineDisplay { WAVE, SPECTRUM, BOTH }

/** From [top] down to [bottom], in pixels. */
data class Band(val top: Float, val bottom: Float) {
    val height: Float get() = bottom - top
}

/** Where each picture of the sound is drawn; null for one that is not shown. */
data class DisplayAreas(val wave: Band?, val spectrum: Band?)

/** The part the wave keeps when the spectrogram is under it. */
private const val WAVE_SHARE = 0.55f

/** Divides the space from [top], the foot of the ruler, down to [bottom]. */
fun displayAreas(display: TimelineDisplay, top: Float, bottom: Float): DisplayAreas {
    val all = Band(top, maxOf(top, bottom))
    return when (display) {
        TimelineDisplay.WAVE -> DisplayAreas(all, null)
        TimelineDisplay.SPECTRUM -> DisplayAreas(null, all)
        TimelineDisplay.BOTH -> {
            val split = all.top + all.height * WAVE_SHARE
            DisplayAreas(Band(all.top, split), Band(split, all.bottom))
        }
    }
}
