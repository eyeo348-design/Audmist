package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RulerTest {
    private val rate = 48_000

    @Test
    fun labelsShowOnlyWhatTheStepNeeds() {
        assertEquals("1:05", rulerLabel(65L * rate, 5L * rate, rate))
        assertEquals("1:02:03", rulerLabel(3723L * rate, 60L * rate, rate))
        assertEquals("0:01.5", rulerLabel(72_000, 24_000, rate))
        assertEquals("0:00.25", rulerLabel(12_000, 2_400, rate))
        assertEquals("0:00.005", rulerLabel(240, 240, rate))
        assertEquals("1234", rulerLabel(1234, 2, rate))
    }

    @Test
    fun clockStepsCutIntoClockParts() {
        assertEquals(5, minorTicks(rate.toLong(), rate))
        assertEquals(4, minorTicks(2L * rate, rate))
        assertEquals(3, minorTicks(30L * rate, rate))
        assertEquals(6, minorTicks(60L * rate, rate))
        assertEquals(5, minorTicks(480, rate))
        assertEquals(1, minorTicks(1, rate))
        assertEquals(2, minorTicks(2, rate))
    }

    @Test
    fun theNearerEdgeIsTaken() {
        val view = Viewport(0.0, 10.0)
        val range = FrameRange(1000, 1100) // 100 px until 110 px

        assertEquals(Edge.START, view.edgeAt(range, 98f, 20f))
        assertEquals(Edge.END, view.edgeAt(range, 108f, 20f))
        assertNull(view.edgeAt(range, 300f, 20f))
    }

    @Test
    fun draggedEdgesDoNotCross() {
        val range = FrameRange(1000, 2000)

        assertEquals(FrameRange(1500, 2000), range.dragged(Edge.START, 1500, 5000, 100))
        assertEquals(FrameRange(1900, 2000), range.dragged(Edge.START, 4000, 5000, 100))
        assertEquals(FrameRange(1000, 1100), range.dragged(Edge.END, 0, 5000, 100))
        assertEquals(FrameRange(1000, 5000), range.dragged(Edge.END, 9000, 5000, 100))
    }
}
