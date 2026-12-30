package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private val total = 48_000L * 600
    private val width = 1000f

    @Test
    fun theSameAudioIsSoughtAtEveryZoom() {
        val frame = 1_234_567L
        var view = wholeSound(total, width)
        repeat(30) {
            val x = view.xOf(frame)
            // Never further off than what one pixel covers
            val off = kotlin.math.abs(view.seekTarget(x, total) - frame)
            assertTrue("$off at ${view.framesPerPixel}", off <= view.framesPerPixel / 50 + 1)
            view = view.zoomedAt(x, 2f, zoomLimits(total, width))
        }
        // Closest in, a touch picks the exact sample
        assertEquals(MIN_FRAMES_PER_PIXEL, view.framesPerPixel, 0.0)
        assertEquals(frame, view.seekTarget(view.xOf(frame), total))
        assertEquals(frame + 1, view.seekTarget(view.xOf(frame) + 32, total))
    }

    @Test
    fun theScreenStaysOverTheSound() {
        val far = Viewport(start = total.toDouble(), framesPerPixel = 100.0).within(total, width)
        assertEquals(total - 100_000.0, far.start, 0.0)

        val tooWide = Viewport(0.0, 1e9).within(total, width)
        assertEquals(total / 1000.0, tooWide.framesPerPixel, 0.0)
        assertEquals(total, tooWide.seekTarget(5000f, total))
    }

    @Test
    fun aVeryShortSoundStillHasAZoom() {
        assertEquals(MIN_FRAMES_PER_PIXEL, wholeSound(1, width).framesPerPixel, 0.0)
        assertEquals(MIN_FRAMES_PER_PIXEL, wholeSound(0, 0f).framesPerPixel, 0.0)
    }

    @Test
    fun rulerMarksAreRoundNumbers() {
        assertEquals(5L, rulerStep(MIN_FRAMES_PER_PIXEL, 48_000, 100f))
        assertEquals(480L, rulerStep(1.0, 48_000, 100f))
        assertEquals(48_000L, rulerStep(300.0, 48_000, 100f))
        assertEquals(48_000L * 3600, rulerStep(1e9, 48_000, 100f))
    }
}
