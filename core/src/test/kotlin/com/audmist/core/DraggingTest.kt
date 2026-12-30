package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DraggingTest {
    @Test
    fun aDragCatchesOnTheNearestMark() {
        val view = Viewport(0.0, 10.0)
        val marks = listOf(1000L, 1100L) // 100 px and 110 px

        assertEquals(1000L, view.snapped(97f, marks, 8f, 5000))
        assertEquals(1100L, view.snapped(108f, marks, 8f, 5000))
        assertEquals(3000L, view.snapped(300f, marks, 8f, 5000))
        assertEquals(5000L, view.snapped(900f, marks, 8f, 5000))
    }

    @Test
    fun theEdgesOfTheScreenScroll() {
        assertEquals(0f, edgeScroll(500f, 1000f, 100f, 20f), 0f)
        assertEquals(-10f, edgeScroll(50f, 1000f, 100f, 20f), 0f)
        assertEquals(20f, edgeScroll(1200f, 1000f, 100f, 20f), 0f)
    }
}
