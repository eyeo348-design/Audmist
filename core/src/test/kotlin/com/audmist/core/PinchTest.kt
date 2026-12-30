package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PinchTest {
    private val total = 48_000L * 600
    private val width = 1000f

    @Test
    fun theAudioStaysUnderTheFingers() {
        val view = Viewport(100_000.0, 100.0)
        val held = view.frameAt(400f)

        val zoomed = view.pinched(400f, 400f, 2f, total, width)
        assertEquals(50.0, zoomed.framesPerPixel, 0.0)
        assertEquals(400f, zoomed.xOf(held), 0.1f)

        val moved = view.pinched(400f, 550f, 2f, total, width)
        assertEquals(550f, moved.xOf(held), 0.1f)
    }

    @Test
    fun itStopsAtTheLimits() {
        val whole = wholeSound(total, width)
        assertEquals(whole, whole.pinched(500f, 900f, 0.1f, total, width))
        val closest = Viewport(0.0, MIN_FRAMES_PER_PIXEL).pinched(0f, 0f, 10f, total, width)
        assertEquals(MIN_FRAMES_PER_PIXEL, closest.framesPerPixel, 0.0)
    }

    @Test
    fun touchingFingersDoNotZoomWildly() {
        assertEquals(2f, spreadFactor(100f, 200f, 50f), 0f)
        assertEquals(1f, spreadFactor(2f, 20f, 50f), 0f)
    }
}
