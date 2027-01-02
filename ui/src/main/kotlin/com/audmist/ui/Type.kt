package com.audmist.ui

import android.graphics.Typeface

/**
 * Every size and weight of the app's words, as Palette is for colours: the
 * architecture check holds that. The words are mostly Arabic, whose letters
 * look smaller than Latin ones at the same size, so nothing is under 12.
 *
 * The font is the phone's own (Noto on most Androids): it adds nothing to the
 * APK, follows the user's settings and has every letter and mark. A font of our
 * own would be set here and in res/values/themes.xml.
 *
 * In sp on the widgets, which grow with the size of text the user chose; in dp
 * on the wave, whose ruler and flags have fixed places for them.
 */
object Type {
    /** The smallest: tools, flags, the ruler. */
    const val CAPTION = 12f
    /** Sentences, lists, the selection's numbers. */
    const val BODY = 14f
    /** The name at the top of a screen. */
    const val TITLE = 16f
    /** A number read while a finger works. */
    const val READOUT = 18f
    const val HEADLINE = 24f
    /** The running time of a recording, read from an arm's length. */
    const val CLOCK = 48f
    /** Numbers may shrink to this to stay whole on one line. */
    const val SMALLEST = 10

    /** For titles and what must be seen first; Arabic has no use for capitals. */
    val STRONG: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
}
