package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TypedRangeTest {
    private val old = FrameRange(100, 500)

    private fun typed(start: Long? = null, end: Long? = null, length: Long? = null) =
        typedRange(old, start, end, length, total = 1_000, shortest = 10)

    @Test
    fun boxesLeftAloneKeepTheirFrames() {
        assertEquals(old, typed())
        assertEquals(FrameRange(200, 500), typed(start = 200))
        assertEquals(FrameRange(100, 800), typed(end = 800))
    }

    @Test
    fun aTypedLengthCountsFromTheStartAndStopsAtTheEndOfTheSound() {
        assertEquals(FrameRange(100, 150), typed(end = 900, length = 50))
        assertEquals(FrameRange(900, 1_000), typed(start = 900, length = 5_000))
    }

    @Test
    fun aBackwardsOrTinyRangeIsRefused() {
        assertNull(typed(start = 600))
        assertNull(typed(length = 5))
    }
}
