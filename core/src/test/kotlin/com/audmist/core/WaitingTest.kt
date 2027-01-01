package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaitingTest {
    @Test
    fun theTimeLeftFollowsTheSpeedSoFar() {
        assertEquals(30, remainingSeconds(25, 10_000))
        assertEquals(1, remainingSeconds(99, 10_000))
    }

    @Test
    fun nothingIsGuessedTooEarlyOrWhenDone() {
        assertNull(remainingSeconds(4, 10_000))
        assertNull(remainingSeconds(50, 1_000))
        assertNull(remainingSeconds(100, 10_000))
    }

    @Test
    fun stagesFillOneBarThatNeverGoesBack() {
        val progress = StagedProgress(3f, 1f)
        assertEquals(37, progress.percent(0, 0.5f))
        assertEquals(37, progress.percent(0, 0.4f))
        assertEquals(75, progress.percent(1, 0f))
        assertEquals(100, progress.percent(1, 2f))
    }

    @Test
    fun theLineSaysWhatHowFarAndHowLong() {
        assertEquals("فك 40%", progressLine("فك", 40, null))
        assertEquals("فك 40% · باقي حوالي 6 ث", progressLine("فك", 40, 6))
    }
}
