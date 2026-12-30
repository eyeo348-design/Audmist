package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionTest {
    private val none: FrameRange? = null

    @Test
    fun oneEdgeAloneReachesTheEndOfTheSound() {
        assertEquals(FrameRange(300, 1000), none.startingAt(300, 1000))
        assertEquals(FrameRange(0, 300), none.endingAt(300, 1000))
    }

    @Test
    fun movingAnEdgeKeepsTheOther() {
        val range = FrameRange(200, 800)
        assertEquals(FrameRange(300, 800), range.startingAt(300, 1000))
        assertEquals(FrameRange(200, 500), range.endingAt(500, 1000))
    }

    @Test
    fun anEdgePastTheOtherStartsAgain() {
        val range = FrameRange(200, 400)
        assertEquals(FrameRange(600, 1000), range.startingAt(600, 1000))
        assertEquals(FrameRange(0, 100), range.endingAt(100, 1000))
    }
}
