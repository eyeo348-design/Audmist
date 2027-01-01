package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetsTest {
    private val rate = PROJECT_SAMPLE_RATE
    private val total = 60L * rate
    private val project = Project("test")
        .addSource("media/1.wav", "a", rate, 1, total)
        .addTrack("one")
        .addClip(2, 1, 0)
    private val all = setOf(2L)

    @Test
    fun aLevelOrAFadeWorksOnTheSelectionOrAllOfIt() {
        val chosen = FrameRange(100, 5000)
        assertEquals(chosen, presetRange(Preset.SMOOTH, chosen, 0, total, rate))
        assertEquals(FrameRange(0, total), presetRange(Preset.LOUDEST, null, 900, total, rate))
    }

    @Test
    fun aPieceStartsAtTheSelectionOrTheLineAndStaysInsideTheSound() {
        assertEquals(FrameRange(10L * rate, 40L * rate), presetRange(Preset.RINGTONE, null, 10L * rate, total, rate))
        assertEquals(FrameRange(30L * rate, total), presetRange(Preset.RINGTONE, null, 50L * rate, total, rate))
        val chosen = FrameRange(2L * rate, 3L * rate)
        assertEquals(FrameRange(2L * rate, 7L * rate), presetRange(Preset.ALERT, chosen, 0, total, rate))
        assertEquals(FrameRange(0, 100), presetRange(Preset.RINGTONE, null, 50, 100, rate))
    }

    @Test
    fun raisingNeverGoesOverTheTop() {
        assertEquals(5f, presetGain(Preset.LOUDEST, -6f), 0.001f)
        assertEquals(-1f, presetGain(Preset.LOUDEST, 0f), 0.001f)
        assertEquals(3f, presetGain(Preset.LOUDER, -20f), 0.001f)
        assertEquals(0f, presetGain(Preset.LOUDER, -0.5f), 0.001f)
        assertTrue(-7.47f + presetGain(Preset.LOUDEST, -7.47f) <= -1f)
    }

    @Test
    fun aRingtoneIsThePieceAloneWithSoftEnds() {
        val range = presetRange(Preset.RINGTONE, null, 10L * rate, total, rate)

        val result = project.applyPreset(Preset.RINGTONE, range, all, null, rate)

        assertEquals(30L * rate, result.length)
        assertTrue(result.tracks.single().clips.first().ramps.any { it.isIn })
        assertTrue(result.tracks.single().clips.last().ramps.any { !it.isIn })
    }

    @Test
    fun silenceHasNoLevelToChange() {
        assertSame(project, project.applyPreset(Preset.LOUDEST, FrameRange(0, total), all, null, rate))
    }
}
