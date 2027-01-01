package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayAreasTest {
    @Test
    fun oneDisplayHasAllTheSpace() {
        val wave = displayAreas(waveShare(TimelineDisplay.WAVE), 40f, 400f)
        assertEquals(Band(40f, 400f), wave.wave)
        assertNull(wave.spectrum)
        val spectrum = displayAreas(waveShare(TimelineDisplay.SPECTRUM), 40f, 400f)
        assertEquals(Band(40f, 400f), spectrum.spectrum)
        assertNull(spectrum.wave)
    }

    @Test
    fun bothShareItWithoutGapOrOverlapTheWaveOnTop() {
        val areas = displayAreas(waveShare(TimelineDisplay.BOTH), 0f, 100f)
        assertEquals(areas.wave!!.bottom, areas.spectrum!!.top, 0f)
        assertEquals(55f, areas.wave!!.height, 0.001f)
        assertEquals(100f, areas.spectrum!!.bottom, 0f)
    }

    @Test
    fun theDraggedDividerStopsBeforeEitherIsGone() {
        assertEquals(0.3f, waveShare(TimelineDisplay.BOTH, 0f), 0f)
        assertEquals(0.75f, waveShare(TimelineDisplay.BOTH, 1f), 0f)
    }
}
