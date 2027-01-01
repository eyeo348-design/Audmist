package com.audmist.app

import com.audmist.ui.Palette
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/** The colours can be read, on a cheap screen in daylight too. */
class PaletteTest {
    private fun light(color: Int): Double {
        fun part(shift: Int): Double {
            val v = (color shr shift and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    }

    /** The contrast ratio of the web's accessibility rules. */
    private fun contrast(a: Int, b: Int): Double {
        val (low, high) = listOf(light(a), light(b)).sorted()
        return (high + 0.05) / (low + 0.05)
    }

    private val surfaces = listOf(Palette.DEEP, Palette.BACKGROUND, Palette.SURFACE, Palette.RAISED, Palette.SELECTING)

    @Test
    fun wordsAreReadOnEverySurface() {
        val words = listOf(Palette.TEXT, Palette.ACCENT, Palette.SELECTION_TEXT, Palette.REMOVES)
        for (back in surfaces) for (word in words + Palette.TEXT_DIM) {
            val ratio = contrast(word, back)
            assertTrue("${Integer.toHexString(word)} on ${Integer.toHexString(back)}: $ratio", ratio >= 4.5)
        }
        assertTrue(contrast(Palette.ON_ACCENT, Palette.ACCENT) >= 4.5)
        assertTrue(contrast(Palette.ON_MARKER, Palette.MARKER) >= 4.5)
    }

    @Test
    fun theSoundStandsOutOfItsTrack() {
        for (color in listOf(Palette.WAVE_PLAYED, Palette.WAVE_AHEAD, Palette.MARKER, Palette.ACCENT, Palette.CLIPPED)) {
            assertTrue(Integer.toHexString(color), contrast(color, Palette.TRACK) >= 3)
        }
    }
}
