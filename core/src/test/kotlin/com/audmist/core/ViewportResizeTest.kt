package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportResizeTest {
    @Test
    fun turningKeepsTheStretchOfTimeAndThePlaceOfTheHead() {
        val upright = Viewport(1_000.0, 10.0)
        val turned = upright.resized(oldWidth = 400f, newWidth = 800f, head = 2_000)
        assertEquals(400 * 10.0, 800 * turned.framesPerPixel, 0.001)
        // A quarter of the way across, before and after
        assertEquals(100f, upright.xOf(2_000), 0.01f)
        assertEquals(200f, turned.xOf(2_000), 0.01f)
    }

    @Test
    fun turningBackAndForthLosesNothing() {
        val first = Viewport(1_000.0, 10.0)
        val back = first.resized(400f, 800f, 2_000).resized(800f, 400f, 2_000)
        assertEquals(first, back)
    }

    @Test
    fun aHeadOutOfSightLeavesTheMiddleInTheMiddle() {
        val turned = Viewport(1_000.0, 10.0).resized(400f, 800f, head = 90_000)
        assertEquals(3_000, turned.frameAt(400f))
    }
}
