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
}
