package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GesturesTest {
    @Test
    fun noGestureHasTwoMeanings() {
        val ways = AppGesture.entries.map { it.place to it.how }
        assertEquals(ways.size, ways.distinct().size)
    }

    @Test
    fun theSmallTargetsWinOverTheLargeOnes() {
        assertEquals(TouchStart.DIVIDER, touchStart(true, true, true, false))
        assertEquals(TouchStart.EDGE, touchStart(false, true, true, false))
        // An edge under a finger on the wave waits to see whether it moves
        assertEquals(TouchStart.TAP, touchStart(false, true, false, false))
        assertEquals(TouchStart.SCRUB, touchStart(false, false, true, false))
        assertEquals(TouchStart.TAP, touchStart(false, false, true, true))
    }

    @Test
    fun aRollingWaveIsStoppedBeforeAnythingElse() {
        assertEquals(TouchStart.CATCH, touchStart(true, true, true, false, rolling = true))
    }

    @Test
    fun holdingAnEndOfTheSelectionKeepsTheSelection() {
        assertEquals(HeldTouch.EDGE, heldTouch(onSelectionEdge = true))
        assertEquals(HeldTouch.SELECT, heldTouch(onSelectionEdge = false))
    }

    @Test
    fun aSecondTapMustBeSoonAndNear() {
        assertTrue(isDoubleTap(since = 100, window = 300, moved = 20f, slop = 10))
        assertFalse(isDoubleTap(since = 400, window = 300, moved = 0f, slop = 10))
        assertFalse(isDoubleTap(since = 100, window = 300, moved = 40f, slop = 10))
    }
}
