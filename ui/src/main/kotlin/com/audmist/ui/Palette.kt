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

    /**
     * The colours of the spectrogram, from silence to the loudest: violet,
     * magenta, pink, near white, as Audacity's range but without its blue. Blue
     * is the selection's, yellow the line's and green the markers', so none of
     * them is here: the test holds that.
     */
    val HEAT = intArrayOf(
        SPECTRUM, 0xFF2A1052.toInt(), 0xFF5A1878.toInt(), 0xFF8E2581.toInt(),
        0xFFC13A72.toInt(), 0xFFE45A6C.toInt(), 0xFFF58C8C.toInt(), 0xFFFFE8EC.toInt(),
    )

    /** The colour of a [level] of loudness, 0 for silence to 1. */
    fun heat(level: Float): Int {
        val at = level.coerceIn(0f, 1f) * (HEAT.size - 1)
        val low = at.toInt().coerceAtMost(HEAT.size - 2)
        val part = at - low
        fun mix(shift: Int): Int {
            val from = HEAT[low] shr shift and 0xFF
            val to = HEAT[low + 1] shr shift and 0xFF
            return (from + (to - from) * part + 0.5f).toInt() shl shift
        }
        return (0xFF shl 24) or mix(16) or mix(8) or mix(0)
    }

    /** Lines and labels over the wave, thinner or stronger. */
    fun white(alpha: Int): Int = (alpha shl 24) or 0x00FFFFFF

    /** A dark plate behind words that float over the wave. */
    fun shade(alpha: Int): Int = alpha shl 24
}
