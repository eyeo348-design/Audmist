package com.audmist.core

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplesTest {
    @Test
    fun everyInt16ValueSurvivesARoundTrip() {
        for (value in Short.MIN_VALUE..Short.MAX_VALUE) {
            val original = value.toShort()
            assertEquals(original, Samples.toInt16(Samples.fromInt16(original)))
        }
    }

    @Test
    fun otherDepthsKeepTheirExtremes() {
        for (value in listOf(0, 1, 128, 255)) {
            assertEquals(value, Samples.toUnsigned8(Samples.fromUnsigned8(value)))
        }
        for (value in listOf(-8_388_608, -1, 0, 1, 8_388_607)) {
            assertEquals(value, Samples.toInt24(Samples.fromInt24(value)))
        }
        assertEquals(Int.MIN_VALUE, Samples.toInt32(Samples.fromInt32(Int.MIN_VALUE)))
    }

    @Test
    fun loudValuesAreClippedOnlyOnConversion() {
        assertEquals(Short.MAX_VALUE, Samples.toInt16(2.5f))
        assertEquals(Short.MIN_VALUE, Samples.toInt16(-2.5f))
        assertTrue(Samples.isClipping(2.5f))
        assertEquals(0.toShort(), Samples.toInt16(Float.NaN))
    }

    @Test
    fun ditherStaysWithinOneStep() {
        val random = Random(1)
        repeat(1000) {
            val value = Samples.toInt16(0.25f, random)
            assertTrue(abs(value - 8192) <= 1)
        }
    }

    @Test
    fun decibelsMatchAmplitude() {
        assertEquals(0f, Samples.toDecibels(1f), 0.001f)
        assertEquals(-6.02f, Samples.toDecibels(0.5f), 0.01f)
        assertEquals(0.5f, Samples.fromDecibels(-6.0206f), 0.001f)
    }
}
