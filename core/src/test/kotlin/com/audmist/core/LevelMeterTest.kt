package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelMeterTest {
    private val second = 1_000_000_000L

    @Test
    fun itRisesAtOnceAndFallsSlowly() {
        val meter = LevelMeter()
        meter.feed(0.5f, 10 * second)
        assertEquals(-6.02f, meter.level(10 * second), 0.01f)

        meter.feed(0.01f, 10 * second + second / 10)
        assertEquals(-9.02f, meter.level(10 * second + second / 10), 0.01f)
        assertTrue(meter.isResting(20 * second))
    }

    @Test
    fun theHighestStaysForAWhile() {
        val meter = LevelMeter()
        meter.feed(0.5f, 10 * second)

        assertEquals(-6.02f, meter.peak(11 * second), 0.01f)
        assertTrue(meter.peak(13 * second) < -6.02f)
    }

    @Test
    fun reachingTheTopIsRememberedUntilForgotten() {
        val meter = LevelMeter()
        meter.feed(0.99f, second)
        assertFalse(meter.clipped)
        meter.feed(1.2f, second)
        meter.feed(0.1f, 9 * second)
        assertTrue(meter.clipped)
        assertEquals(METER_LEAST_DB, LevelMeter().level(second), 0f)
        meter.forgetClipping()
        assertFalse(meter.clipped)
    }
}
