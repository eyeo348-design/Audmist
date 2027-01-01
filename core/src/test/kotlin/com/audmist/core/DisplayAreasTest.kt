package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayAreasTest {
    @Test
    fun oneDisplayHasAllTheSpace() {
        assertEquals(Band(40f, 400f), displayAreas(TimelineDisplay.WAVE, 40f, 400f).wave)
        assertNull(displayAreas(TimelineDisplay.WAVE, 40f, 400f).spectrum)
        assertEquals(Band(40f, 400f), displayAreas(TimelineDisplay.SPECTRUM, 40f, 400f).spectrum)
        assertNull(displayAreas(TimelineDisplay.SPECTRUM, 40f, 400f).wave)
    }

    @Test
    fun bothShareItWithoutGapOrOverlapTheWaveOnTop() {
        val areas = displayAreas(TimelineDisplay.BOTH, 0f, 100f)
        assertEquals(areas.wave!!.bottom, areas.spectrum!!.top, 0f)
        assertEquals(55f, areas.wave!!.height, 0.001f)
        assertEquals(100f, areas.spectrum!!.bottom, 0f)
    }
}
