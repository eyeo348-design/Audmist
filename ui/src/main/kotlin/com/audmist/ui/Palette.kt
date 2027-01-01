package com.audmist.ui

/**
 * Every colour of the app, named by what it means, and nowhere else: the
 * architecture check holds that. One dark scheme on the navy of the icon, as
 * BandLab keeps one dark studio, and one meaning for each strong colour:
 *
 * - yellow: where you are, and what is switched on
 * - blue: the sound, and what is selected of it
 * - green: markers and the loop
 * - red: what takes sound away, and clipping
 *
 * res/values/colors.xml repeats some of these for the system's widgets.
 */
object Palette {
    /* Surfaces, from the deepest up */
    const val DEEP = 0xFF0A101C.toInt() // the transport bar
    const val BACKGROUND = 0xFF0E1525.toInt() // screens, and behind the wave
    const val SURFACE = 0xFF151D2F.toInt() // bars
    const val RAISED = 0xFF222D45.toInt() // dialogs and buttons
    const val TRACK = 0xFF1E2A42.toInt() // under the sound
    const val SELECTING = 0xFF17355F.toInt() // the toolbar while there is a selection
    const val SPECTRUM = 0xFF140E22.toInt()

    const val TEXT = 0xFFE8EAF0.toInt()
    const val TEXT_DIM = 0xFF9AA3B5.toInt()

    const val ACCENT = 0xFFFFC400.toInt()
    const val ACCENT_TINT = 0x40FFC400
    const val ON_ACCENT = 0xFF000000.toInt()

    const val SELECTION = 0xFF50A0FF.toInt()
    const val SELECTION_FILL = 0x6E50A0FF
    const val SELECTION_PILL = 0xDC285AAA.toInt()
    const val SELECTION_TEXT = 0xFF96C8FF.toInt()

    const val WAVE_PLAYED = 0xFF408CDC.toInt()
    const val WAVE_AHEAD = 0xFF60B4FF.toInt()
    const val WAVE_LOUDNESS = 0xFFB4DEFF.toInt() // the average, as in Audacity

    const val MARKER = 0xFF50DC8C.toInt()
    const val MARKER_FILL = 0x2D50DC8C
    const val ON_MARKER = 0xFF0A1E14.toInt()

    const val REMOVES = 0xFFFF8A80.toInt()
    const val CLIPPED = 0xFFFF5050.toInt()

    /** Lines and labels over the wave, thinner or stronger. */
    fun white(alpha: Int): Int = (alpha shl 24) or 0x00FFFFFF

    /** A dark plate behind words that float over the wave. */
    fun shade(alpha: Int): Int = alpha shl 24
}
